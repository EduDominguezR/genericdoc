package com.genericdoc.app.ui.scan

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.genericdoc.app.R
import com.genericdoc.app.ui.components.CenteredRow
import com.genericdoc.app.ui.components.ContextualTipBanner
import com.genericdoc.app.ui.components.PrimaryGradientButton
import com.genericdoc.app.ui.components.QualityWarningBanner
import com.genericdoc.app.ui.components.SurfaceCard
import com.genericdoc.app.ui.theme.AmberWarning
import com.genericdoc.app.ui.theme.CyanAccent
import com.genericdoc.app.ui.theme.VioletAccent
import com.genericdoc.app.vision.DocumentQuad
import com.genericdoc.app.vision.QualityWarning

@Composable
internal fun CameraTopOverlay(
    state: ScanUiState,
    liveState: CameraLiveState,
    hasCameraPermission: Boolean,
    hasFlashUnit: Boolean,
    torchEnabled: Boolean,
    autoCaptureEligible: Boolean,
    autoCaptureProgress: Float,
    onToggleTorch: () -> Unit,
    onTurnOnTorch: () -> Unit,
    onOpenHelp: () -> Unit,
    onCycleTheme: () -> Unit,
    onDismissTip: () -> Unit,
    onToggleAutoAdjust: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CameraHeaderBadge(state)
            CameraTopActionButtons(
                state = state,
                showTorch = hasCameraPermission && hasFlashUnit,
                torchEnabled = torchEnabled,
                onToggleTorch = onToggleTorch,
                onOpenHelp = onOpenHelp,
                onCycleTheme = onCycleTheme
            )
        }
        AutoAdjustQuickToggle(
            enabled = state.settings.autoAdjustEnabled,
            onToggle = onToggleAutoAdjust
        )
        Surface(shape = RoundedCornerShape(16.dp), color = Color.Black.copy(alpha = 0.72f)) {
            Text(
                text = stringResource(R.string.camera_fixed_tip),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
        if (state.settings.autoCaptureEnabled && hasCameraPermission) {
            AutoCaptureBanner(eligible = autoCaptureEligible, progress = autoCaptureProgress)
        }
        if (!state.settings.seenTipCamera) {
            ContextualTipBanner(text = stringResource(R.string.tip_camera_once), onDismiss = onDismissTip)
        }
        AnimatedVisibility(
            visible = liveState.warning != QualityWarning.NONE && hasCameraPermission,
            enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                expandVertically(spring(dampingRatio = Spring.DampingRatioMediumBouncy)),
            exit = fadeOut(spring(stiffness = Spring.StiffnessMediumLow)) + shrinkVertically()
        ) {
            val showTorchAction = liveState.warning == QualityWarning.LOW_LIGHT && hasFlashUnit && !torchEnabled
            QualityWarningBanner(
                warning = liveState.warning,
                actionLabel = if (showTorchAction) stringResource(R.string.camera_turn_on_light) else null,
                actionIcon = if (showTorchAction) Icons.Rounded.FlashlightOn else null,
                onAction = if (showTorchAction) onTurnOnTorch else null
            )
        }
    }
}

@Composable
private fun CameraHeaderBadge(state: ScanUiState) {
    Surface(shape = RoundedCornerShape(16.dp), color = Color.Black.copy(alpha = 0.72f)) {
        val captureQualityLabel = stringResource(state.settings.captureQuality.labelRes)
        val resInfo = state.settings.lastActualResolution.ifEmpty { captureQualityLabel }
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(text = stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text(text = "$captureQualityLabel · $resInfo", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
        }
    }
}

@Composable
private fun CameraTopActionButtons(
    state: ScanUiState,
    showTorch: Boolean,
    torchEnabled: Boolean,
    onToggleTorch: () -> Unit,
    onOpenHelp: () -> Unit,
    onCycleTheme: () -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showTorch) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (torchEnabled) AmberWarning else Color.Black.copy(alpha = 0.68f)
            ) {
                IconButton(
                    onClick = onToggleTorch,
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("camera_torch_button")
                ) {
                    Icon(
                        imageVector = if (torchEnabled) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                        contentDescription = stringResource(if (torchEnabled) R.string.camera_torch_on_cd else R.string.camera_torch_off_cd),
                        tint = if (torchEnabled) Color(0xFF1A1200) else Color.White
                    )
                }
            }
        }
        Surface(shape = RoundedCornerShape(16.dp), color = Color.Black.copy(alpha = 0.68f)) {
            TextButton(
                onClick = onOpenHelp,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("camera_help_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text(stringResource(R.string.action_help), color = Color.White)
            }
        }
        Surface(shape = RoundedCornerShape(16.dp), color = Color.Black.copy(alpha = 0.68f)) {
            IconButton(onClick = onCycleTheme, modifier = Modifier.minimumInteractiveComponentSize()) {
                val themeLabel = stringResource(state.themeMode.labelRes)
                Icon(
                    imageVector = Icons.Rounded.DarkMode,
                    contentDescription = stringResource(R.string.camera_cycle_theme_cd, themeLabel),
                    tint = Color.White
                )
            }
        }
    }
}

@Composable
private fun AutoAdjustQuickToggle(
    enabled: Boolean,
    onToggle: () -> Unit
) {
    val label = stringResource(if (enabled) R.string.camera_auto_adjust_on else R.string.camera_auto_adjust_off)
    val toggleCd = stringResource(R.string.camera_auto_adjust_cd, label)
    val bgColor = if (enabled) CyanAccent.copy(alpha = 0.92f) else Color.Black.copy(alpha = 0.68f)
    val fgColor = if (enabled) Color(0xFF001A21) else Color.White
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(role = Role.Switch, onClick = onToggle)
            .semantics {
                contentDescription = toggleCd
                selected = enabled
            }
            .testTag("camera_auto_adjust_toggle")
    ) {
        CenteredRow(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            spacing = 8.dp
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoFixHigh,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = fgColor
            )
        }
    }
}

@Composable
private fun AutoCaptureBanner(eligible: Boolean, progress: Float) {
    Surface(shape = RoundedCornerShape(14.dp), color = Color.Black.copy(alpha = 0.72f)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CenteredRow {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(18.dp))
                Text(
                    text = stringResource(if (eligible) R.string.camera_auto_capture_steady else R.string.camera_auto_capture_on),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White
                )
            }
            if (eligible) {
                LinearProgressIndicator(
                    progress = { progress },
                    color = CyanAccent,
                    trackColor = Color.White.copy(alpha = 0.25f),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
internal fun CameraBottomControls(
    pageCount: Int,
    isCapturing: Boolean,
    hasCameraPermission: Boolean,
    isCameraReady: Boolean = hasCameraPermission,
    captureNoticeText: String? = null,
    onContinueToEdit: () -> Unit,
    onCapture: () -> Unit,
    onPickFromGallery: () -> Unit,
    modifier: Modifier = Modifier
) {
    val unavailableState = stringResource(R.string.camera_capture_unavailable_cd)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.widthIn(max = 600.dp).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AnimatedVisibility(
                visible = !captureNoticeText.isNullOrBlank(),
                enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) + expandVertically(),
                exit = fadeOut(spring(stiffness = Spring.StiffnessMediumLow)) + shrinkVertically()
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth().testTag("camera_restart_notice")
                ) {
                    Text(
                        text = captureNoticeText.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.camera_batch_pages, pageCount),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (pageCount > 0) {
                    OutlinedButton(
                        onClick = onContinueToEdit,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("continue_batch_button")
                    ) {
                        Icon(imageVector = Icons.Rounded.CheckCircle, contentDescription = null)
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(stringResource(R.string.action_continue_batch, pageCount))
                    }
                }
            }
            PrimaryGradientButton(
                text = stringResource(R.string.action_capture),
                icon = Icons.Rounded.CameraAlt,
                isLoading = isCapturing,
                enabled = hasCameraPermission && isCameraReady,
                onClick = onCapture,
                modifier = Modifier
                    .heightIn(min = 64.dp)
                    .semantics {
                        if (!isCameraReady) {
                            stateDescription = unavailableState
                        }
                    }
                    .testTag("capture_button")
            )
            OutlinedButton(
                onClick = onPickFromGallery,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pick_photo_button")
            ) {
                Icon(imageVector = Icons.Rounded.PhotoLibrary, contentDescription = null)
                Spacer(modifier = Modifier.size(8.dp))
                Text(stringResource(R.string.camera_pick_gallery))
            }
        }
    }
}

@Composable
internal fun DocumentOverlayCanvas(
    quad: DocumentQuad?,
    warning: QualityWarning,
    focusPoint: Offset?,
    modifier: Modifier = Modifier
) {
    val focusScale by animateFloatAsState(
        targetValue = if (focusPoint != null) 1f else 1.4f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "focus_reticle"
    )
    Canvas(modifier = modifier) {
        val strokeColor = if (warning != QualityWarning.NONE || quad == null) AmberWarning else CyanAccent
        if (quad != null) drawDetectedQuad(quad, strokeColor) else drawGuideCornerBrackets()
        if (focusPoint != null) {
            drawCircle(color = CyanAccent, radius = 42f * focusScale, center = focusPoint, style = Stroke(width = 4f))
            drawCircle(color = Color.White.copy(alpha = 0.85f), radius = 5f, center = focusPoint)
        }
    }
}

private fun DrawScope.drawDetectedQuad(quad: DocumentQuad, strokeColor: Color) {
    val tl = Offset(quad.topLeft.x * size.width, quad.topLeft.y * size.height)
    val tr = Offset(quad.topRight.x * size.width, quad.topRight.y * size.height)
    val br = Offset(quad.bottomRight.x * size.width, quad.bottomRight.y * size.height)
    val bl = Offset(quad.bottomLeft.x * size.width, quad.bottomLeft.y * size.height)
    val path = Path().apply {
        moveTo(tl.x, tl.y); lineTo(tr.x, tr.y); lineTo(br.x, br.y); lineTo(bl.x, bl.y); close()
    }
    drawPath(path = path, color = strokeColor.copy(alpha = 0.14f))
    drawPath(path = path, color = strokeColor, style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    listOf(tl, tr, br, bl).forEach { corner ->
        drawCircle(color = VioletAccent, radius = 10f, center = corner)
        drawCircle(color = Color.White, radius = 5f, center = corner)
    }
}

private fun DrawScope.drawGuideCornerBrackets() {
    val padX = size.width * 0.1f
    val padY = size.height * 0.2f
    val left = padX
    val top = padY
    val right = size.width - padX
    val bottom = size.height - padY * 1.2f
    val bLen = 44f
    val cornerPath = Path().apply {
        moveTo(left, top + bLen); lineTo(left, top); lineTo(left + bLen, top)
        moveTo(right - bLen, top); lineTo(right, top); lineTo(right, top + bLen)
        moveTo(right, bottom - bLen); lineTo(right, bottom); lineTo(right - bLen, bottom)
        moveTo(left + bLen, bottom); lineTo(left, bottom); lineTo(left, bottom - bLen)
    }
    drawPath(
        path = cornerPath,
        color = AmberWarning.copy(alpha = 0.9f),
        style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

@Composable
internal fun CameraPermissionPlaceholder(
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    SurfaceCard(modifier = modifier.padding(horizontal = 24.dp).widthIn(max = 420.dp), cornerRadius = 24.dp) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Rounded.CameraAlt, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp))
            Text(stringResource(R.string.camera_permission_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(stringResource(R.string.camera_permission_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(4.dp))
            OutlinedButton(
                onClick = onRequestPermission,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("grant_camera_button")
            ) {
                Text(stringResource(R.string.action_grant_camera), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
