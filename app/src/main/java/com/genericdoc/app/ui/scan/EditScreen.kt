package com.genericdoc.app.ui.scan

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BrandingWatermark
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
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
import com.genericdoc.app.ui.components.CenteredRow
import com.genericdoc.app.ui.components.ContextualTipBanner
import com.genericdoc.app.ui.components.GenericDocTopBar
import com.genericdoc.app.ui.components.PageChipsRow
import com.genericdoc.app.ui.components.PrimaryGradientButton
import com.genericdoc.app.ui.components.SurfaceCard
import com.genericdoc.app.ui.theme.CyanAccent
import com.genericdoc.app.ui.theme.IndigoPrimary
import com.genericdoc.app.vision.DocumentQuad
import com.genericdoc.app.vision.NormalizedPoint
import com.genericdoc.app.vision.SignatureStroke
import kotlin.math.hypot
import kotlin.math.min

private enum class EditToolPanel {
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
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .statusBarsPadding()
                .navigationBarsPadding(),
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
                PageChipsRow(
                    pageCount = state.pages.size,
                    activePageIndex = state.activePageIndex,
                    onSelectPage = onSelectPage
                )
            }

            if (page == null) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.edit_no_pages), style = MaterialTheme.typography.bodyLarge)
                }
                return@Column
            }

            EditQuadCanvasStage(
                page = page,
                onDragCorner = onDragCorner,
                modifier = Modifier.weight(1f)
            )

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
            Image(
                bitmap = displayBmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(page.id, drawW, drawH) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            activeCorner = findNearestCornerIndex(offset, page.quad, leftPad, topPad, drawW, drawH)
                        },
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
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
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
                onApplySignature = onApplySignature,
                onApplyWatermark = onApplyWatermark,
                onClosePanel = { onSelectPanel(EditToolPanel.NONE) }
            )

            EditToolChipsRow(
                page = page,
                activePanel = activePanel,
                onAutoCrop = onAutoCrop,
                onRotate = onRotate,
                onTogglePanel = { target ->
                    onSelectPanel(if (activePanel == target) EditToolPanel.NONE else target)
                }
            )

            uiErrorMessage?.let { errorMsg ->
                EditErrorBannerCard(
                    errorMessage = errorMsg,
                    isProcessingPage = isProcessingPage,
                    onDismiss = onDismissError,
                    onRetry = onDone
                )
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

@Composable
private fun EditExpandableToolPanels(
    page: ScannedPage,
    activePanel: EditToolPanel,
    watermarkDraft: String,
    signatureStrokesDraft: MutableList<SignatureStroke>,
    onWatermarkDraftChange: (String) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onContrastChange: (Float) -> Unit,
    onApplySignature: (List<SignatureStroke>) -> Unit,
    onApplyWatermark: (String) -> Unit,
    onClosePanel: () -> Unit
) {
    val enterAnim = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
        expandVertically(spring(dampingRatio = Spring.DampingRatioMediumBouncy))
    val exitAnim = fadeOut() + shrinkVertically()

    AnimatedVisibility(visible = activePanel == EditToolPanel.BRIGHTNESS, enter = enterAnim, exit = exitAnim) {
        Column {
            Text(
                text = stringResource(R.string.edit_brightness_value, (page.brightnessOffset * 100).toInt()),
                style = MaterialTheme.typography.labelLarge
            )
            Slider(value = page.brightnessOffset, onValueChange = onBrightnessChange, valueRange = -0.5f..0.5f)
        }
    }

    AnimatedVisibility(visible = activePanel == EditToolPanel.CONTRAST, enter = enterAnim, exit = exitAnim) {
        Column {
            Text(
                text = stringResource(R.string.edit_contrast_value, (page.contrastScale * 100).toInt()),
                style = MaterialTheme.typography.labelLarge
            )
            Slider(value = page.contrastScale, onValueChange = onContrastChange, valueRange = 0.6f..1.8f)
        }
    }

    AnimatedVisibility(visible = activePanel == EditToolPanel.SIGNATURE, enter = enterAnim, exit = exitAnim) {
        SignaturePadPanel(
            strokes = signatureStrokesDraft,
            onAddStroke = { signatureStrokesDraft.add(it) },
            onClear = {
                signatureStrokesDraft.clear()
                onApplySignature(emptyList())
            },
            onApply = {
                onApplySignature(signatureStrokesDraft.toList())
                onClosePanel()
            }
        )
    }

    AnimatedVisibility(visible = activePanel == EditToolPanel.WATERMARK, enter = enterAnim, exit = exitAnim) {
        WatermarkEditorPanel(
            watermarkDraft = watermarkDraft,
            onWatermarkDraftChange = onWatermarkDraftChange,
            onRemove = {
                onWatermarkDraftChange("")
                onApplyWatermark("")
                onClosePanel()
            },
            onApply = {
                onApplyWatermark(watermarkDraft)
                onClosePanel()
            }
        )
    }
}

@Composable
private fun WatermarkEditorPanel(
    watermarkDraft: String,
    onWatermarkDraftChange: (String) -> Unit,
    onRemove: () -> Unit,
    onApply: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = watermarkDraft,
            onValueChange = onWatermarkDraftChange,
            label = { Text(stringResource(R.string.edit_watermark_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onRemove,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.edit_watermark_remove))
            }
            OutlinedButton(
                onClick = onApply,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.edit_watermark_apply))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditToolChipsRow(
    page: ScannedPage,
    activePanel: EditToolPanel,
    onAutoCrop: () -> Unit,
    onRotate: () -> Unit,
    onTogglePanel: (EditToolPanel) -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        OutlinedButton(onClick = onAutoCrop, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Rounded.CropFree, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text(stringResource(R.string.action_auto_crop))
        }
        OutlinedButton(onClick = onRotate, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text(stringResource(R.string.action_rotate))
        }
        FilterChip(
            selected = activePanel == EditToolPanel.BRIGHTNESS,
            onClick = { onTogglePanel(EditToolPanel.BRIGHTNESS) },
            label = { Text(stringResource(R.string.edit_brightness)) },
            leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = null) },
            modifier = Modifier.minimumInteractiveComponentSize()
        )
        FilterChip(
            selected = activePanel == EditToolPanel.CONTRAST,
            onClick = { onTogglePanel(EditToolPanel.CONTRAST) },
            label = { Text(stringResource(R.string.edit_contrast)) },
            leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = null) },
            modifier = Modifier.minimumInteractiveComponentSize()
        )
        FilterChip(
            selected = activePanel == EditToolPanel.SIGNATURE || page.signatureStrokes.isNotEmpty(),
            onClick = { onTogglePanel(EditToolPanel.SIGNATURE) },
            label = { Text(stringResource(R.string.edit_sign)) },
            leadingIcon = { Icon(Icons.Rounded.Draw, contentDescription = null) },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("edit_signature_chip")
        )
        FilterChip(
            selected = activePanel == EditToolPanel.WATERMARK || page.watermarkText.isNotBlank(),
            onClick = { onTogglePanel(EditToolPanel.WATERMARK) },
            label = { Text(stringResource(R.string.edit_watermark)) },
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.BrandingWatermark, contentDescription = null) },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("edit_watermark_chip")
        )
    }
}

@Composable
private fun EditErrorBannerCard(
    errorMessage: String,
    isProcessingPage: Boolean,
    onDismiss: () -> Unit,
    onRetry: () -> Unit
) {
    SurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("edit_error_banner"),
        cornerRadius = 14.dp,
        containerColor = MaterialTheme.colorScheme.errorContainer
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CenteredRow {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Text(stringResource(R.string.action_dismiss))
                }
                TextButton(
                    onClick = onRetry,
                    enabled = !isProcessingPage,
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("edit_retry_button")
                ) {
                    Text(stringResource(R.string.action_retry))
                }
            }
        }
    }
}

@Composable
private fun EditProcessingBar() {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("edit_processing_indicator")
        )
        Text(
            text = stringResource(R.string.edit_processing_page),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun SignaturePadPanel(
    strokes: List<SignatureStroke>,
    onAddStroke: (SignatureStroke) -> Unit,
    onClear: () -> Unit,
    onApply: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.edit_signature_prompt), style = MaterialTheme.typography.labelLarge)
        SignaturePadCanvas(strokes = strokes, onAddStroke = onAddStroke)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onClear,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.edit_signature_clear))
            }
            OutlinedButton(
                onClick = onApply,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.edit_signature_apply))
            }
        }
    }
}

@Composable
private fun SignaturePadCanvas(
    strokes: List<SignatureStroke>,
    onAddStroke: (SignatureStroke) -> Unit
) {
    var activePoints by remember { mutableStateOf<List<NormalizedPoint>>(emptyList()) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
    ) {
        val wPx = with(LocalDensity.current) { maxWidth.toPx() }.coerceAtLeast(1f)
        val hPx = with(LocalDensity.current) { maxHeight.toPx() }.coerceAtLeast(1f)

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("signature_canvas")
                .pointerInput(wPx, hPx) {
                    detectDragGestures(
                        onDragStart = { start ->
                            activePoints = listOf(NormalizedPoint((start.x / wPx).coerceIn(0f, 1f), (start.y / hPx).coerceIn(0f, 1f)))
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            activePoints = activePoints + NormalizedPoint((change.position.x / wPx).coerceIn(0f, 1f), (change.position.y / hPx).coerceIn(0f, 1f))
                        },
                        onDragEnd = {
                            if (activePoints.size >= 2) onAddStroke(SignatureStroke(activePoints))
                            activePoints = emptyList()
                        },
                        onDragCancel = { activePoints = emptyList() }
                    )
                }
        ) {
            val all = if (activePoints.isNotEmpty()) strokes + SignatureStroke(activePoints) else strokes
            all.forEach { stroke ->
                if (stroke.points.size >= 2) {
                    val path = Path().apply {
                        moveTo(stroke.points.first().x * size.width, stroke.points.first().y * size.height)
                        for (i in 1 until stroke.points.size) {
                            lineTo(stroke.points[i].x * size.width, stroke.points[i].y * size.height)
                        }
                    }
                    drawPath(
                        path = path,
                        color = Color(0xFF141852),
                        style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }
        }
    }
}
