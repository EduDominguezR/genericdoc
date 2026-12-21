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
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AssistChip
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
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
    SHARPNESS,
    SIGNATURE,
    WATERMARK
}

@Composable
fun EditScreen(
    state: ScanUiState,
    onSelectPage: (Int) -> Unit,
    onDragCorner: (Int, NormalizedPoint) -> Unit,
    onAutoCrop: () -> Unit,
    onAutoAdjust: () -> Unit = {},
    onRestoreOriginal: () -> Unit = {},
    onRotate: () -> Unit,
    onRotateLeft: () -> Unit = {},
    onFlipHorizontal: () -> Unit = {},
    onBrightnessChange: (Float) -> Unit,
    onContrastChange: (Float) -> Unit,
    onSharpnessChange: (Float) -> Unit = {},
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
            EditTransformBadgesRow(page = page)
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
                onAutoAdjust = onAutoAdjust,
                onRestoreOriginal = onRestoreOriginal,
                onRotate = onRotate,
                onRotateLeft = onRotateLeft,
                onFlipHorizontal = onFlipHorizontal,
                onBrightnessChange = onBrightnessChange,
                onContrastChange = onContrastChange,
                onSharpnessChange = onSharpnessChange,
                onApplySignature = onApplySignature,
                onApplyWatermark = onApplyWatermark,
                onDone = onDone,
                onDismissError = onDismissError
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditTransformBadgesRow(page: ScannedPage) {
    if (page.rotationDegrees == 0 && !page.flipHorizontal) return
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (page.rotationDegrees != 0) {
            AssistChip(
                onClick = {},
                enabled = false,
                label = { Text(stringResource(R.string.edit_rotated_badge, page.rotationDegrees)) }
            )
        }
        if (page.flipHorizontal) {
            AssistChip(
                onClick = {},
                enabled = false,
                label = { Text(stringResource(R.string.edit_flipped_badge)) }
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
        val imageBitmap = remember(displayBmp) { displayBmp?.asImageBitmap() }
        val colorFilter = remember(page.brightnessOffset, page.contrastScale) {
            if (page.brightnessOffset == 0f && page.contrastScale == 1f) {
                null
            } else {
                val c = page.contrastScale.coerceIn(0.6f, 2.0f)
                val b = (page.brightnessOffset * 100f).coerceIn(-80f, 80f)
                ColorFilter.colorMatrix(
                    ColorMatrix(
                        floatArrayOf(
                            c, 0f, 0f, 0f, b,
                            0f, c, 0f, 0f, b,
                            0f, 0f, c, 0f, b,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
        }
        var activeCorner by remember { mutableIntStateOf(-1) }
        val loupeRadiusPx = with(LocalDensity.current) { 54.dp.toPx() }
        val loupeOffsetPx = with(LocalDensity.current) { 88.dp.toPx() }

        if (imageBitmap != null && displayBmp != null && !displayBmp.isRecycled) {
            Image(
                bitmap = imageBitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = colorFilter,
                modifier = Modifier.fillMaxSize()
            )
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
                                val nx = ((change.position.x - leftPad) / drawW).coerceIn(0f, 1f)
                                val ny = ((change.position.y - topPad) / drawH).coerceIn(0f, 1f)
                                onDragCorner(activeCorner, NormalizedPoint(nx, ny))
                            }
                        }
                    )
                }
        ) {
            drawQuadOverlay(page.quad, activeCorner, leftPad, topPad, drawW, drawH)
            if (activeCorner in 0..3 && imageBitmap != null && displayBmp != null && !displayBmp.isRecycled) {
                val pt = page.quad.asList()[activeCorner]
                drawCornerMagnifier(
                    imageBitmap = imageBitmap,
                    normPoint = pt,
                    leftPad = leftPad,
                    topPad = topPad,
                    drawW = drawW,
                    drawH = drawH,
                    loupeRadius = loupeRadiusPx,
                    verticalOffset = loupeOffsetPx
                )
            }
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
        if (d < bestDist && d <= 144f) {
            bestDist = d
            nearest = idx
        }
    }
    return nearest
}

private fun DrawScope.drawQuadOverlay(
    quad: DocumentQuad,
    activeCorner: Int,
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
    corners.forEachIndexed { idx, corner ->
        if (idx == activeCorner) {
            drawCircle(color = CyanAccent.copy(alpha = 0.35f), radius = 32f, center = corner)
        }
        drawCircle(color = Color.White, radius = 22f, center = corner)
        drawCircle(color = IndigoPrimary, radius = 15f, center = corner)
    }
}

private fun DrawScope.drawCornerMagnifier(
    imageBitmap: ImageBitmap,
    normPoint: NormalizedPoint,
    leftPad: Float,
    topPad: Float,
    drawW: Float,
    drawH: Float,
    loupeRadius: Float,
    verticalOffset: Float
) {
    val cornerScreen = Offset(leftPad + normPoint.x * drawW, topPad + normPoint.y * drawH)
    val preferredY = if (cornerScreen.y - verticalOffset - loupeRadius > 8f) {
        cornerScreen.y - verticalOffset
    } else {
        cornerScreen.y + verticalOffset
    }
    val cx = cornerScreen.x.coerceIn(loupeRadius + 10f, size.width - loupeRadius - 10f)
    val cy = preferredY.coerceIn(loupeRadius + 10f, size.height - loupeRadius - 10f)
    val center = Offset(cx, cy)

    val zoom = 2.4f
    val srcHalfW = ((imageBitmap.width / zoom) * (loupeRadius / drawW.coerceAtLeast(1f))).toInt().coerceAtLeast(24)
    val srcHalfH = ((imageBitmap.height / zoom) * (loupeRadius / drawH.coerceAtLeast(1f))).toInt().coerceAtLeast(24)
    val srcCenterX = (normPoint.x * imageBitmap.width).toInt()
    val srcCenterY = (normPoint.y * imageBitmap.height).toInt()
    val srcLeft = (srcCenterX - srcHalfW).coerceIn(0, (imageBitmap.width - 1).coerceAtLeast(0))
    val srcTop = (srcCenterY - srcHalfH).coerceIn(0, (imageBitmap.height - 1).coerceAtLeast(0))
    val srcW = (srcHalfW * 2).coerceAtMost((imageBitmap.width - srcLeft).coerceAtLeast(1))
    val srcH = (srcHalfH * 2).coerceAtMost((imageBitmap.height - srcTop).coerceAtLeast(1))

    val clipCircle = Path().apply {
        addOval(Rect(center.x - loupeRadius, center.y - loupeRadius, center.x + loupeRadius, center.y + loupeRadius))
    }
    drawCircle(color = Color.Black.copy(alpha = 0.65f), radius = loupeRadius + 6f, center = center)
    clipPath(clipCircle) {
        drawRect(color = Color.Black, topLeft = Offset(center.x - loupeRadius, center.y - loupeRadius), size = androidx.compose.ui.geometry.Size(loupeRadius * 2f, loupeRadius * 2f))
        drawImage(
            image = imageBitmap,
            srcOffset = IntOffset(srcLeft, srcTop),
            srcSize = IntSize(srcW, srcH),
            dstOffset = IntOffset((center.x - loupeRadius).toInt(), (center.y - loupeRadius).toInt()),
            dstSize = IntSize((loupeRadius * 2f).toInt(), (loupeRadius * 2f).toInt())
        )
        drawLine(color = CyanAccent, start = Offset(center.x - 18f, center.y), end = Offset(center.x + 18f, center.y), strokeWidth = 3f)
        drawLine(color = CyanAccent, start = Offset(center.x, center.y - 18f), end = Offset(center.x, center.y + 18f), strokeWidth = 3f)
    }
    drawCircle(color = Color.White, radius = loupeRadius, center = center, style = Stroke(width = 4f))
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
    onAutoAdjust: () -> Unit,
    onRestoreOriginal: () -> Unit,
    onRotate: () -> Unit,
    onRotateLeft: () -> Unit,
    onFlipHorizontal: () -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onContrastChange: (Float) -> Unit,
    onSharpnessChange: (Float) -> Unit,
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                EditExpandableToolPanels(
                    page = page,
                    activePanel = activePanel,
                    watermarkDraft = watermarkDraft,
                    signatureStrokesDraft = signatureStrokesDraft,
                    onWatermarkDraftChange = onWatermarkDraftChange,
                    onBrightnessChange = onBrightnessChange,
                    onContrastChange = onContrastChange,
                    onSharpnessChange = onSharpnessChange,
                    onApplySignature = onApplySignature,
                    onApplyWatermark = onApplyWatermark,
                    onClosePanel = { onSelectPanel(EditToolPanel.NONE) }
                )
                EditToolChipsRow(
                    page = page,
                    activePanel = activePanel,
                    onAutoCrop = onAutoCrop,
                    onAutoAdjust = onAutoAdjust,
                    onRestoreOriginal = onRestoreOriginal,
                    onRotate = onRotate,
                    onRotateLeft = onRotateLeft,
                    onFlipHorizontal = onFlipHorizontal,
                    onTogglePanel = { target -> onSelectPanel(if (activePanel == target) EditToolPanel.NONE else target) }
                )
            }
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
