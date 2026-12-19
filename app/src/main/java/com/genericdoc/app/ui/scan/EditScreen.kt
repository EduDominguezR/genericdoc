package com.genericdoc.app.ui.scan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.genericdoc.app.R
import com.genericdoc.app.ui.components.ContextualTipBanner
import com.genericdoc.app.ui.components.GenericDocTopBar
import com.genericdoc.app.ui.components.PageChipsRow
import com.genericdoc.app.ui.components.PrimaryGradientButton
import com.genericdoc.app.ui.theme.CyanAccent
import com.genericdoc.app.ui.theme.IndigoPrimary
import com.genericdoc.app.vision.DocumentQuad
import com.genericdoc.app.vision.NormalizedPoint
import com.genericdoc.app.vision.SignatureStroke
import kotlin.math.hypot
import kotlin.math.min

internal enum class EditToolPanel {
    NONE,
    BRIGHTNESS,
    CONTRAST,
    SIGNATURE,
    WATERMARK
}

@Composable
fun EditScreen(
    state: ScanUiState,
    onSelectPage: (Int) -> Unit,
    onDragCorner: (Int, NormalizedPoint) -> Unit,
    onAutoCrop: () -> Unit,
    onRotate: () -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onContrastChange: (Float) -> Unit,
    onApplySignature: (List<SignatureStroke>) -> Unit,
    onApplyWatermark: (String) -> Unit,
    onEnsureOriginalDisplay: () -> Unit,
    onDone: () -> Unit,
    onDismissTip: () -> Unit,
    onDismissError: () -> Unit = {},
    onBack: () -> Unit
) {
    val page = state.activePage
    LaunchedEffect(page?.id, page?.displayIsFiltered) {
        if (page != null && (page.displayIsFiltered || page.displayBitmap == null || page.displayBitmap.isRecycled)) {
            onEnsureOriginalDisplay()
        }
    }

    var activePanel by remember { mutableStateOf(EditToolPanel.NONE) }
    var watermarkDraft by remember(page?.id) { mutableStateOf(page?.watermarkText.orEmpty()) }
    val signatureStrokesDraft = remember(page?.id) {
        mutableStateListOf<SignatureStroke>().apply { page?.signatureStrokes?.let { addAll(it) } }
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).statusBarsPadding().navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            GenericDocTopBar(
                title = stringResource(R.string.edit_title_page, state.activePageIndex + 1, state.pages.size.coerceAtLeast(1)),
                onBack = onBack
            )
            if (!state.settings.seenTipEdit) {
                ContextualTipBanner(
                    text = stringResource(R.string.tip_edit_once),
                    onDismiss = onDismissTip,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            if (state.pages.size > 1) {
                PageChipsRow(pageCount = state.pages.size, activePageIndex = state.activePageIndex, onSelectPage = onSelectPage)
            }
            if (page == null) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.edit_no_pages), style = MaterialTheme.typography.bodyLarge)
                }
                return@Column
            }
            EditQuadCanvasStage(page = page, onDragCorner = onDragCorner, modifier = Modifier.weight(1f))
            EditBottomToolsSheet(
                page = page,
                activePanel = activePanel,
                watermarkDraft = watermarkDraft,
                signatureStrokesDraft = signatureStrokesDraft,
                isProcessingPage = state.isProcessingPage,
                uiErrorMessage = state.uiErrorMessage,
                onSelectPanel = { activePanel = it },
                onWatermarkDraftChange = { watermarkDraft = it },
                onAutoCrop = onAutoCrop,
                onRotate = onRotate,
                onBrightnessChange = onBrightnessChange,
                onContrastChange = onContrastChange,
                onApplySignature = onApplySignature,
                onApplyWatermark = onApplyWatermark,
                onDone = onDone,
                onDismissError = onDismissError
            )
        }
    }
}

@Composable
private fun EditQuadCanvasStage(
    page: ScannedPage,
    onDragCorner: (Int, NormalizedPoint) -> Unit,
    modifier: Modifier = Modifier
) {
    val canvasDesc = stringResource(R.string.cd_edit_canvas)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black)
            .semantics { contentDescription = canvasDesc },
        contentAlignment = Alignment.Center
    ) {
        val boxW = with(LocalDensity.current) { maxWidth.toPx() }
        val boxH = with(LocalDensity.current) { maxHeight.toPx() }
        val displayBmp = page.displayBitmap?.takeIf { !it.isRecycled }
        val bmpW = (displayBmp?.width ?: 1000).toFloat().coerceAtLeast(1f)
        val bmpH = (displayBmp?.height ?: 1400).toFloat().coerceAtLeast(1f)
        val scale = min(boxW / bmpW, boxH / bmpH)
        val drawW = bmpW * scale
        val drawH = bmpH * scale
        val leftPad = (boxW - drawW) / 2f
        val topPad = (boxH - drawH) / 2f
        var activeCorner by remember { mutableIntStateOf(-1) }

        if (displayBmp != null && !displayBmp.isRecycled) {
            Image(bitmap = displayBmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(page.id, drawW, drawH) {
                    detectDragGestures(
                        onDragStart = { offset -> activeCorner = findNearestCornerIndex(offset, page.quad, leftPad, topPad, drawW, drawH) },
                        onDragEnd = { activeCorner = -1 },
                        onDragCancel = { activeCorner = -1 },
                        onDrag = { change, _ ->
                            change.consume()
                            if (activeCorner in 0..3 && drawW > 0f && drawH > 0f) {
                                val nx = ((change.position.x - leftPad) / drawW).coerceIn(0.02f, 0.98f)
                                val ny = ((change.position.y - topPad) / drawH).coerceIn(0.02f, 0.98f)
                                onDragCorner(activeCorner, NormalizedPoint(nx, ny))
                            }
                        }
                    )
                }
        ) {
            drawQuadOverlay(page.quad, leftPad, topPad, drawW, drawH)
        }
    }
}

private fun findNearestCornerIndex(
    offset: Offset,
    quad: DocumentQuad,
    leftPad: Float,
    topPad: Float,
    drawW: Float,
    drawH: Float
): Int {
    val corners = quad.asList().map { pt -> Offset(leftPad + pt.x * drawW, topPad + pt.y * drawH) }
    var nearest = -1
    var bestDist = Float.MAX_VALUE
    corners.forEachIndexed { idx, c ->
        val d = hypot(offset.x - c.x, offset.y - c.y)
        if (d < bestDist && d <= 120f) {
            bestDist = d
            nearest = idx
        }
    }
    return nearest
}

private fun DrawScope.drawQuadOverlay(
    quad: DocumentQuad,
    leftPad: Float,
    topPad: Float,
    drawW: Float,
    drawH: Float
) {
    val corners = quad.asList().map { pt -> Offset(leftPad + pt.x * drawW, topPad + pt.y * drawH) }
    val path = Path().apply {
        moveTo(corners[0].x, corners[0].y)
        lineTo(corners[1].x, corners[1].y)
        lineTo(corners[2].x, corners[2].y)
        lineTo(corners[3].x, corners[3].y)
        close()
    }
    drawPath(path = path, color = CyanAccent.copy(alpha = 0.16f))
    drawPath(path = path, color = CyanAccent, style = Stroke(width = 5f))
    corners.forEach { corner ->
        drawCircle(color = Color.White, radius = 20f, center = corner)
        drawCircle(color = IndigoPrimary, radius = 14f, center = corner)
    }
}

@Composable
private fun EditBottomToolsSheet(
    page: ScannedPage,
    activePanel: EditToolPanel,
    watermarkDraft: String,
    signatureStrokesDraft: MutableList<SignatureStroke>,
    isProcessingPage: Boolean,
    uiErrorMessage: String?,
    onSelectPanel: (EditToolPanel) -> Unit,
    onWatermarkDraftChange: (String) -> Unit,
    onAutoCrop: () -> Unit,
    onRotate: () -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onContrastChange: (Float) -> Unit,
    onApplySignature: (List<SignatureStroke>) -> Unit,
    onApplyWatermark: (String) -> Unit,
    onDone: () -> Unit,
    onDismissError: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            EditExpandableToolPanels(
                page = page,
                activePanel = activePanel,
                watermarkDraft = watermarkDraft,
                signatureStrokesDraft = signatureStrokesDraft,
                onWatermarkDraftChange = onWatermarkDraftChange,
                onBrightnessChange = onBrightnessChange,
                onContrastChange = onContrastChange,
                onApplySignature = onApplySignature,
                onApplyWatermark = onApplyWatermark,
                onClosePanel = { onSelectPanel(EditToolPanel.NONE) }
            )
            EditToolChipsRow(
                page = page,
                activePanel = activePanel,
                onAutoCrop = onAutoCrop,
                onRotate = onRotate,
                onTogglePanel = { target -> onSelectPanel(if (activePanel == target) EditToolPanel.NONE else target) }
            )
            uiErrorMessage?.let { errorMsg ->
                EditErrorBannerCard(errorMessage = errorMsg, isProcessingPage = isProcessingPage, onDismiss = onDismissError, onRetry = onDone)
            }
            if (isProcessingPage) {
                EditProcessingBar()
            }
            PrimaryGradientButton(
                text = stringResource(R.string.action_done),
                icon = Icons.Rounded.Check,
                isLoading = isProcessingPage,
                onClick = onDone,
                modifier = Modifier.testTag("edit_done_button")
            )
        }
    }
}
