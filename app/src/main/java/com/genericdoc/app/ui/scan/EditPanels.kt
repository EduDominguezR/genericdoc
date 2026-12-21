package com.genericdoc.app.ui.scan

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BrandingWatermark
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.genericdoc.app.R
import com.genericdoc.app.ui.components.CenteredRow
import com.genericdoc.app.ui.components.SurfaceCard
import com.genericdoc.app.vision.NormalizedPoint
import com.genericdoc.app.vision.SignatureStroke

@Composable
internal fun EditExpandableToolPanels(
    page: ScannedPage,
    activePanel: EditToolPanel,
    watermarkDraft: String,
    signatureStrokesDraft: MutableList<SignatureStroke>,
    onWatermarkDraftChange: (String) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onContrastChange: (Float) -> Unit,
    onSharpnessChange: (Float) -> Unit = {},
    onApplySignature: (List<SignatureStroke>) -> Unit,
    onApplyWatermark: (String) -> Unit,
    onClosePanel: () -> Unit
) {
    val enterAnim = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
        expandVertically(spring(dampingRatio = Spring.DampingRatioMediumBouncy))
    val exitAnim = fadeOut() + shrinkVertically()

    AnimatedVisibility(visible = activePanel == EditToolPanel.BRIGHTNESS, enter = enterAnim, exit = exitAnim) {
        Column {
            Text(stringResource(R.string.edit_brightness_value, (page.brightnessOffset * 100).toInt()), style = MaterialTheme.typography.labelLarge)
            Slider(value = page.brightnessOffset, onValueChange = onBrightnessChange, valueRange = -0.5f..0.5f)
        }
    }
    AnimatedVisibility(visible = activePanel == EditToolPanel.CONTRAST, enter = enterAnim, exit = exitAnim) {
        Column {
            Text(stringResource(R.string.edit_contrast_value, (page.contrastScale * 100).toInt()), style = MaterialTheme.typography.labelLarge)
            Slider(value = page.contrastScale, onValueChange = onContrastChange, valueRange = 0.6f..1.8f)
        }
    }
    AnimatedVisibility(visible = activePanel == EditToolPanel.SHARPNESS, enter = enterAnim, exit = exitAnim) {
        Column {
            Text(stringResource(R.string.edit_sharpness_value, (page.sharpness * 100).toInt()), style = MaterialTheme.typography.labelLarge)
            Slider(
                value = page.sharpness,
                onValueChange = onSharpnessChange,
                valueRange = 0f..1f,
                modifier = Modifier.testTag("edit_sharpness_slider")
            )
        }
    }
    AnimatedVisibility(visible = activePanel == EditToolPanel.SIGNATURE, enter = enterAnim, exit = exitAnim) {
        SignaturePadPanel(
            strokes = signatureStrokesDraft,
            onAddStroke = { signatureStrokesDraft.add(it) },
            onClear = { signatureStrokesDraft.clear(); onApplySignature(emptyList()) },
            onApply = { onApplySignature(signatureStrokesDraft.toList()); onClosePanel() }
        )
    }
    AnimatedVisibility(visible = activePanel == EditToolPanel.WATERMARK, enter = enterAnim, exit = exitAnim) {
        WatermarkEditorPanel(
            watermarkDraft = watermarkDraft,
            onWatermarkDraftChange = onWatermarkDraftChange,
            onRemove = { onWatermarkDraftChange(""); onApplyWatermark(""); onClosePanel() },
            onApply = { onApplyWatermark(watermarkDraft); onClosePanel() }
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
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onRemove, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(stringResource(R.string.edit_watermark_remove))
            }
            OutlinedButton(onClick = onApply, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(stringResource(R.string.edit_watermark_apply))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditToolChipsRow(
    page: ScannedPage,
    activePanel: EditToolPanel,
    onAutoCrop: () -> Unit,
    onAutoAdjust: () -> Unit = {},
    onRestoreOriginal: () -> Unit = {},
    onRotate: () -> Unit,
    onRotateLeft: () -> Unit = {},
    onFlipHorizontal: () -> Unit = {},
    onTogglePanel: (EditToolPanel) -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        OutlinedButton(
            onClick = onAutoAdjust,
            modifier = Modifier.heightIn(min = 48.dp).testTag("edit_auto_adjust_button")
        ) {
            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text(stringResource(R.string.edit_auto_adjust))
        }
        OutlinedButton(
            onClick = onRestoreOriginal,
            modifier = Modifier.heightIn(min = 48.dp).testTag("edit_restore_original_button")
        ) {
            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text(stringResource(R.string.edit_restore_original))
        }
        OutlinedButton(
            onClick = onAutoCrop,
            modifier = Modifier.heightIn(min = 48.dp).testTag("edit_detect_again_button")
        ) {
            Icon(Icons.Rounded.CropFree, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text(stringResource(R.string.edit_detect_again))
        }
        OutlinedButton(
            onClick = onRotateLeft,
            modifier = Modifier.heightIn(min = 48.dp).testTag("edit_rotate_left_button")
        ) {
            Icon(Icons.AutoMirrored.Rounded.RotateLeft, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text(stringResource(R.string.edit_rotate_left))
        }
        OutlinedButton(
            onClick = onRotate,
            modifier = Modifier.heightIn(min = 48.dp).testTag("edit_rotate_right_button")
        ) {
            Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text(stringResource(R.string.edit_rotate_right))
        }
        FilterChip(
            selected = page.flipHorizontal,
            onClick = onFlipHorizontal,
            label = { Text(stringResource(R.string.edit_flip_horizontal)) },
            leadingIcon = { Icon(Icons.Rounded.Flip, contentDescription = null) },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("edit_flip_button")
        )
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
            selected = activePanel == EditToolPanel.SHARPNESS || page.sharpness > 0.01f,
            onClick = { onTogglePanel(EditToolPanel.SHARPNESS) },
            label = { Text(stringResource(R.string.edit_sharpness)) },
            leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = null) },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("edit_sharpness_chip")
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
internal fun EditErrorBannerCard(
    errorMessage: String,
    isProcessingPage: Boolean,
    onDismiss: () -> Unit,
    onRetry: () -> Unit
) {
    SurfaceCard(modifier = Modifier.fillMaxWidth().testTag("edit_error_banner"), cornerRadius = 14.dp, containerColor = MaterialTheme.colorScheme.errorContainer) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CenteredRow {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                Text(errorMessage, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Text(stringResource(R.string.action_dismiss))
                }
                TextButton(onClick = onRetry, enabled = !isProcessingPage, modifier = Modifier.minimumInteractiveComponentSize().testTag("edit_retry_button")) {
                    Text(stringResource(R.string.action_retry))
                }
            }
        }
    }
}

@Composable
internal fun EditProcessingBar() {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().testTag("edit_processing_indicator"))
        Text(stringResource(R.string.edit_processing_page), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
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
            OutlinedButton(onClick = onClear, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(stringResource(R.string.edit_signature_clear))
            }
            OutlinedButton(onClick = onApply, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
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
        val sigPadCd = stringResource(R.string.edit_signature_prompt)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .semantics { contentDescription = sigPadCd }
                .testTag("signature_canvas")
                .pointerInput(wPx, hPx) {
                    detectDragGestures(
                        onDragStart = { start -> activePoints = listOf(NormalizedPoint((start.x / wPx).coerceIn(0f, 1f), (start.y / hPx).coerceIn(0f, 1f))) },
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
                    drawPath(path = path, color = Color(0xFF141852), style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}
