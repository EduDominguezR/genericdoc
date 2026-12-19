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
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.genericdoc.app.R
import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.CaptureQuality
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
            photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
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
        .setResolutionStrategy(ResolutionStrategy(Size(1000, 750), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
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
        modifier = Modifier.fillMaxSize().semantics { contentDescription = previewDescription },
        factory = { ctx ->
            PreviewView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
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
                    val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                        .setAutoCancelDuration(3, TimeUnit.SECONDS).build()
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
                ResolutionStrategy(Size(quality.targetWidth, quality.targetHeight), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
            )
        }
    }
    return builder.build()
}

private fun ImageProxy.toRotatedBitmap(): Bitmap? {
    val raw = runCatching { toBitmap() }.getOrNull() ?: return null
    val degrees = imageInfo.rotationDegrees
    if (degrees == 0) return raw
    val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
    val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
    BitmapLifecycle.recycleIfNotIn(raw, rotated)
    return rotated
}
