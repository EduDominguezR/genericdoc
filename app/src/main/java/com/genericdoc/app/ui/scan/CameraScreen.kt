package com.genericdoc.app.ui.scan

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import android.util.Size
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AutoAwesome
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.genericdoc.app.R
import com.genericdoc.app.ui.components.CenteredRow
import com.genericdoc.app.ui.components.ContextualTipBanner
import com.genericdoc.app.ui.components.PrimaryGradientButton
import com.genericdoc.app.ui.components.QualityWarningBanner
import com.genericdoc.app.ui.components.SurfaceCard
import com.genericdoc.app.ui.theme.AmberWarning
import com.genericdoc.app.ui.theme.CyanAccent
import com.genericdoc.app.ui.theme.VioletAccent
import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.CaptureQuality
import com.genericdoc.app.vision.DocumentQuad
import com.genericdoc.app.vision.FrameAnalysisResult
import com.genericdoc.app.vision.QualityWarning
import com.genericdoc.app.vision.VisionEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@Stable
private class CameraScreenState(initialPermission: Boolean) {
    var hasCameraPermission by mutableStateOf(initialPermission)
    var isCapturing by mutableStateOf(false)
    var imageCapture by mutableStateOf<ImageCapture?>(null)
    var cameraRef by mutableStateOf<Camera?>(null)
    var previewViewRef by mutableStateOf<PreviewView?>(null)
    var hasFlashUnit by mutableStateOf(false)
    var torchEnabled by mutableStateOf(false)
    var focusTapOffset by mutableStateOf<Offset?>(null)
    var focusVisible by mutableStateOf(false)
    var autoCaptureProgress by mutableFloatStateOf(0f)

    fun setTorch(enable: Boolean) {
        val cam = cameraRef ?: return
        if (cam.cameraInfo.hasFlashUnit()) {
            runCatching { cam.cameraControl.enableTorch(enable) }
            torchEnabled = enable
        }
    }
}

@Composable
fun CameraScreen(
    state: ScanUiState,
    liveStateFlow: StateFlow<CameraLiveState>,
    onLiveAnalysisResult: (FrameAnalysisResult) -> Unit,
    onCaptureBitmap: (Bitmap) -> Unit,
    onCaptureUri: (Uri) -> Unit,
    onActualResolutionMeasured: (Int, Int) -> Unit,
    onContinueToEdit: () -> Unit,
    onOpenHelp: () -> Unit,
    onDismissTip: () -> Unit,
    onCycleTheme: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val liveState by liveStateFlow.collectAsStateWithLifecycle()
    val camState = remember {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        CameraScreenState(granted)
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { camState.hasCameraPermission = it }
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) onCaptureUri(uri) }

    val performCapture: () -> Unit = {
        triggerCameraCapture(
            context = context,
            haptics = haptics,
            camState = camState,
            onActualResolutionMeasured = onActualResolutionMeasured,
            onCaptureBitmap = onCaptureBitmap
        )
    }

    val autoCaptureEligible = state.settings.autoCaptureEnabled &&
        camState.hasCameraPermission &&
        !camState.isCapturing &&
        liveState.quad != null &&
        liveState.warning == QualityWarning.NONE

    CameraScreenEffects(
        context = context,
        camState = camState,
        captureQuality = state.settings.captureQuality,
        autoCaptureEligible = autoCaptureEligible,
        onLiveAnalysisResult = onLiveAnalysisResult,
        onActualResolutionMeasured = onActualResolutionMeasured,
        onAutoCapture = performCapture
    )

    CameraScreenContent(
        state = state,
        liveState = liveState,
        camState = camState,
        autoCaptureEligible = autoCaptureEligible,
        onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
        onCapture = performCapture,
        onPickFromGallery = {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        },
        onContinueToEdit = onContinueToEdit,
        onOpenHelp = onOpenHelp,
        onDismissTip = onDismissTip,
        onCycleTheme = onCycleTheme
    )
}

@Composable
private fun CameraScreenEffects(
    context: Context,
    camState: CameraScreenState,
    captureQuality: CaptureQuality,
    autoCaptureEligible: Boolean,
    onLiveAnalysisResult: (FrameAnalysisResult) -> Unit,
    onActualResolutionMeasured: (Int, Int) -> Unit,
    onAutoCapture: () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val liveAnalyzer = remember { VisionEngine.LiveFrameAnalyzer() }

    CameraLifecycleEffects(
        cameraRef = camState.cameraRef,
        analysisExecutor = analysisExecutor,
        liveAnalyzer = liveAnalyzer,
        focusTapOffset = camState.focusTapOffset,
        onTorchReset = { camState.torchEnabled = false },
        onFocusVisibleChanged = { camState.focusVisible = it }
    )
    CameraAutoCaptureEffect(
        autoCaptureEligible = autoCaptureEligible,
        onProgressChanged = { camState.autoCaptureProgress = it },
        onAutoCapture = onAutoCapture
    )
    CameraBindEffect(
        context = context,
        lifecycleOwner = lifecycleOwner,
        hasCameraPermission = camState.hasCameraPermission,
        previewViewRef = camState.previewViewRef,
        captureQuality = captureQuality,
        torchEnabled = camState.torchEnabled,
        analysisExecutor = analysisExecutor,
        liveAnalyzer = liveAnalyzer,
        onLiveAnalysisResult = onLiveAnalysisResult,
        onImageCaptureReady = { camState.imageCapture = it },
        onCameraBound = { bound, flashAvailable, nextTorch ->
            camState.cameraRef = bound
            camState.hasFlashUnit = flashAvailable
            camState.torchEnabled = nextTorch
        },
        onActualResolutionMeasured = onActualResolutionMeasured
    )
}

@Composable
private fun CameraScreenContent(
    state: ScanUiState,
    liveState: CameraLiveState,
    camState: CameraScreenState,
    autoCaptureEligible: Boolean,
    onRequestPermission: () -> Unit,
    onCapture: () -> Unit,
    onPickFromGallery: () -> Unit,
    onContinueToEdit: () -> Unit,
    onOpenHelp: () -> Unit,
    onDismissTip: () -> Unit,
    onCycleTheme: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (camState.hasCameraPermission) {
            CameraPreviewLayer(
                cameraRef = camState.cameraRef,
                previewViewRef = camState.previewViewRef,
                liveState = liveState,
                focusPoint = if (camState.focusVisible) camState.focusTapOffset else null,
                onPreviewCreated = { camState.previewViewRef = it },
                onTapFocus = { camState.focusTapOffset = it }
            )
        } else {
            CameraPermissionPlaceholder(
                onRequestPermission = onRequestPermission,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        CameraTopOverlay(
            state = state,
            liveState = liveState,
            hasCameraPermission = camState.hasCameraPermission,
            hasFlashUnit = camState.hasFlashUnit,
            torchEnabled = camState.torchEnabled,
            autoCaptureEligible = autoCaptureEligible,
            autoCaptureProgress = camState.autoCaptureProgress,
            onToggleTorch = { camState.setTorch(!camState.torchEnabled) },
            onTurnOnTorch = { camState.setTorch(true) },
            onOpenHelp = onOpenHelp,
            onCycleTheme = onCycleTheme,
            onDismissTip = onDismissTip,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        CameraBottomControls(
            pageCount = state.pages.size,
            isCapturing = camState.isCapturing,
            hasCameraPermission = camState.hasCameraPermission,
            onContinueToEdit = onContinueToEdit,
            onCapture = onCapture,
            onPickFromGallery = onPickFromGallery,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Composable
private fun CameraAutoCaptureEffect(
    autoCaptureEligible: Boolean,
    onProgressChanged: (Float) -> Unit,
    onAutoCapture: () -> Unit
) {
    LaunchedEffect(autoCaptureEligible) {
        if (!autoCaptureEligible) {
            onProgressChanged(0f)
            return@LaunchedEffect
        }
        val steps = 15
        for (step in 1..steps) {
            delay(100L)
            onProgressChanged(step.toFloat() / steps.toFloat())
        }
        onAutoCapture()
    }
}

private fun triggerCameraCapture(
    context: Context,
    haptics: HapticFeedback,
    camState: CameraScreenState,
    onActualResolutionMeasured: (Int, Int) -> Unit,
    onCaptureBitmap: (Bitmap) -> Unit
) {
    val capture = camState.imageCapture ?: return
    if (camState.isCapturing || !camState.hasCameraPermission) return
    camState.isCapturing = true
    camState.autoCaptureProgress = 0f
    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    capture.takePicture(
        ContextCompat.getMainExecutor(context),
        object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val bmp = try {
                    image.toRotatedBitmap()
                } catch (t: Throwable) {
                    Log.e("GenericDocCamera", "Error procesando captura", t)
                    null
                } finally {
                    runCatching { image.close() }
                }
                camState.isCapturing = false
                if (bmp != null) {
                    onActualResolutionMeasured(bmp.width, bmp.height)
                    onCaptureBitmap(bmp)
                }
            }

            override fun onError(exception: ImageCaptureException) {
                Log.e("GenericDocCamera", "Error de ImageCapture", exception)
                camState.isCapturing = false
            }
        }
    )
}

@Composable
private fun CameraLifecycleEffects(
    cameraRef: Camera?,
    analysisExecutor: ExecutorService,
    liveAnalyzer: VisionEngine.LiveFrameAnalyzer,
    focusTapOffset: Offset?,
    onTorchReset: () -> Unit,
    onFocusVisibleChanged: (Boolean) -> Unit
) {
    DisposableEffect(Unit) {
        onDispose {
            runCatching { cameraRef?.cameraControl?.enableTorch(false) }
            onTorchReset()
            analysisExecutor.shutdown()
            runCatching { analysisExecutor.awaitTermination(250, TimeUnit.MILLISECONDS) }
            liveAnalyzer.close()
        }
    }

    LaunchedEffect(focusTapOffset) {
        if (focusTapOffset != null) {
            onFocusVisibleChanged(true)
            delay(950L)
            onFocusVisibleChanged(false)
        }
    }
}

@Composable
private fun CameraBindEffect(
    context: Context,
    lifecycleOwner: LifecycleOwner,
    hasCameraPermission: Boolean,
    previewViewRef: PreviewView?,
    captureQuality: CaptureQuality,
    torchEnabled: Boolean,
    analysisExecutor: ExecutorService,
    liveAnalyzer: VisionEngine.LiveFrameAnalyzer,
    onLiveAnalysisResult: (FrameAnalysisResult) -> Unit,
    onImageCaptureReady: (ImageCapture) -> Unit,
    onCameraBound: (Camera, Boolean, Boolean) -> Unit,
    onActualResolutionMeasured: (Int, Int) -> Unit
) {
    var lastAnalysisMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(hasCameraPermission, previewViewRef, captureQuality) {
        val pv = previewViewRef ?: return@LaunchedEffect
        if (!hasCameraPermission) return@LaunchedEffect

        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = pv.surfaceProvider }
            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setResolutionSelector(buildResolutionSelector(captureQuality))
                .build()
            onImageCaptureReady(capture)

            val analysis = buildImageAnalysisUseCase(analysisExecutor, liveAnalyzer, { lastAnalysisMs }, { lastAnalysisMs = it }, onLiveAnalysisResult)
            runCatching {
                cameraProvider.unbindAll()
                val boundCamera = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    capture,
                    analysis
                )
                val flashAvailable = boundCamera.cameraInfo.hasFlashUnit()
                val nextTorch = if (!flashAvailable) false else torchEnabled
                if (nextTorch) boundCamera.cameraControl.enableTorch(true)
                onCameraBound(boundCamera, flashAvailable, nextTorch)
                capture.resolutionInfo?.resolution?.let { actual ->
                    onActualResolutionMeasured(actual.width, actual.height)
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }
}

private fun buildImageAnalysisUseCase(
    analysisExecutor: ExecutorService,
    liveAnalyzer: VisionEngine.LiveFrameAnalyzer,
    getLastAnalysisMs: () -> Long,
    setLastAnalysisMs: (Long) -> Unit,
    onLiveAnalysisResult: (FrameAnalysisResult) -> Unit
): ImageAnalysis {
    val analysisSelector = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .setResolutionStrategy(
            ResolutionStrategy(Size(1000, 750), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
        )
        .build()

    return ImageAnalysis.Builder()
        .setResolutionSelector(analysisSelector)
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .build()
        .apply {
            setAnalyzer(analysisExecutor) { proxy ->
                val now = System.currentTimeMillis()
                try {
                    if (now - getLastAnalysisMs() >= 260L) {
                        setLastAnalysisMs(now)
                        onLiveAnalysisResult(liveAnalyzer.analyzeImageProxy(proxy))
                    }
                } finally {
                    proxy.close()
                }
            }
        }
}

@Composable
private fun CameraPreviewLayer(
    cameraRef: Camera?,
    previewViewRef: PreviewView?,
    liveState: CameraLiveState,
    focusPoint: Offset?,
    onPreviewCreated: (PreviewView) -> Unit,
    onTapFocus: (Offset) -> Unit
) {
    val previewDescription = stringResource(R.string.cd_camera_preview)
    AndroidView(
        modifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = previewDescription },
        factory = { ctx ->
            PreviewView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }.also(onPreviewCreated)
        }
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(cameraRef, previewViewRef) {
                detectTapGestures { offset ->
                    onTapFocus(offset)
                    val pv = previewViewRef ?: return@detectTapGestures
                    val cam = cameraRef ?: return@detectTapGestures
                    val point = pv.meteringPointFactory.createPoint(offset.x, offset.y)
                    val action = FocusMeteringAction.Builder(
                        point,
                        FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                    ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                    runCatching { cam.cameraControl.startFocusAndMetering(action) }
                }
            }
    ) {
        DocumentOverlayCanvas(
            quad = liveState.quad,
            warning = liveState.warning,
            focusPoint = focusPoint,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun CameraTopOverlay(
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
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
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
private fun CameraBottomControls(
    pageCount: Int,
    isCapturing: Boolean,
    hasCameraPermission: Boolean,
    onContinueToEdit: () -> Unit,
    onCapture: () -> Unit,
    onPickFromGallery: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.widthIn(max = 600.dp).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
                enabled = hasCameraPermission,
                onClick = onCapture,
                modifier = Modifier.heightIn(min = 64.dp).testTag("capture_button")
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

private fun buildResolutionSelector(quality: CaptureQuality): ResolutionSelector {
    val builder = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)

    when (quality) {
        CaptureQuality.MAX -> {
            builder.setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
            builder.setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
        }
        CaptureQuality.MP_12, CaptureQuality.MP_8 -> {
            builder.setAllowedResolutionMode(ResolutionSelector.PREFER_CAPTURE_RATE_OVER_HIGHER_RESOLUTION)
            builder.setResolutionStrategy(
                ResolutionStrategy(
                    Size(quality.targetWidth, quality.targetHeight),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                )
            )
        }
    }
    return builder.build()
}

@Composable
private fun DocumentOverlayCanvas(
    quad: DocumentQuad?,
    warning: QualityWarning,
    focusPoint: Offset?,
    modifier: Modifier = Modifier
) {
    val focusScale by animateFloatAsState(
        targetValue = if (focusPoint != null) 1f else 1.4f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "focus_reticle"
    )

    Canvas(modifier = modifier) {
        val strokeColor = if (warning != QualityWarning.NONE || quad == null) AmberWarning else CyanAccent
        if (quad != null) {
            drawDetectedQuad(quad, strokeColor)
        } else {
            drawGuideCornerBrackets()
        }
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
private fun CameraPermissionPlaceholder(
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    SurfaceCard(
        modifier = modifier.padding(horizontal = 24.dp).widthIn(max = 420.dp),
        cornerRadius = 24.dp
    ) {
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

/**
 * Nota: devuelve el mismo bitmap decodificado si `rotationDegrees == 0`; el llamador debe usar
 * [BitmapLifecycle.recycleIfNotIn] al liberar la entrada.
 */
private fun ImageProxy.toRotatedBitmap(): Bitmap? {
    val raw = runCatching { toBitmap() }.getOrNull() ?: return null
    val degrees = imageInfo.rotationDegrees
    if (degrees == 0) return raw
    val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
    val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
    BitmapLifecycle.recycleIfNotIn(raw, rotated)
    return rotated
}
