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
import androidx.camera.core.UseCase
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.genericdoc.app.R
import com.genericdoc.app.logging.AppLog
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
    val captureController = CameraCaptureController()

    var hasCameraPermission by mutableStateOf(initialPermission)
    var isCameraBound by mutableStateOf(false)
    var isCapturing by mutableStateOf(false)
    var rebindSignal by mutableIntStateOf(0)
    var captureNoticeResId by mutableStateOf<Int?>(null)
    var imageCapture by mutableStateOf<ImageCapture?>(null)
    var cameraRef by mutableStateOf<Camera?>(null)
    var cameraProviderRef: ProcessCameraProvider? = null
    var previewViewRef by mutableStateOf<PreviewView?>(null)
    var hasFlashUnit by mutableStateOf(false)
    var torchEnabled by mutableStateOf(false)
    var focusTapOffset by mutableStateOf<Offset?>(null)
    var focusVisible by mutableStateOf(false)
    var autoCaptureProgress by mutableFloatStateOf(0f)

    fun syncFromController() {
        isCameraBound = captureController.isCameraBound
        isCapturing = captureController.isCapturing
    }

    fun markUnbound() {
        captureController.onUnboundOrStopped()
        syncFromController()
        imageCapture = null
        cameraRef = null
        hasFlashUnit = false
        torchEnabled = false
    }

    fun requestRebindAndNotify() {
        markUnbound()
        captureNoticeResId = R.string.camera_restarting_notice
        rebindSignal++
    }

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
    onCycleTheme: () -> Unit,
    onToggleAutoAdjust: () -> Unit = {}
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
    val isCameraReady = camState.isCameraBound &&
        camState.imageCapture != null &&
        camState.cameraRef != null
    val autoCaptureEligible = state.settings.autoCaptureEnabled &&
        camState.hasCameraPermission &&
        isCameraReady &&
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
        isCameraReady = isCameraReady,
        autoCaptureEligible = autoCaptureEligible,
        onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
        onCapture = performCapture,
        onPickFromGallery = {
            photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
        onContinueToEdit = onContinueToEdit,
        onOpenHelp = onOpenHelp,
        onDismissTip = onDismissTip,
        onCycleTheme = onCycleTheme,
        onToggleAutoAdjust = onToggleAutoAdjust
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

    LaunchedEffect(camState.captureNoticeResId) {
        if (camState.captureNoticeResId != null) {
            delay(3200L)
            camState.captureNoticeResId = null
        }
    }

    CameraLifecycleEffects(
        lifecycleOwner = lifecycleOwner,
        camState = camState,
        analysisExecutor = analysisExecutor,
        liveAnalyzer = liveAnalyzer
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
        rebindSignal = camState.rebindSignal,
        readTorchEnabled = { camState.torchEnabled },
        analysisExecutor = analysisExecutor,
        liveAnalyzer = liveAnalyzer,
        onLiveAnalysisResult = onLiveAnalysisResult,
        onCameraBound = { provider, bound, capture, flashAvailable, nextTorch ->
            camState.cameraProviderRef = provider
            camState.imageCapture = capture
            camState.cameraRef = bound
            camState.hasFlashUnit = flashAvailable
            camState.torchEnabled = nextTorch
            camState.captureController.onBindSucceeded()
            camState.syncFromController()
        },
        onCameraUnbound = {
            camState.cameraProviderRef = null
            camState.markUnbound()
        },
        onActualResolutionMeasured = onActualResolutionMeasured
    )
}

@Composable
private fun CameraScreenContent(
    state: ScanUiState,
    liveState: CameraLiveState,
    camState: CameraScreenState,
    isCameraReady: Boolean,
    autoCaptureEligible: Boolean,
    onRequestPermission: () -> Unit,
    onCapture: () -> Unit,
    onPickFromGallery: () -> Unit,
    onContinueToEdit: () -> Unit,
    onOpenHelp: () -> Unit,
    onDismissTip: () -> Unit,
    onCycleTheme: () -> Unit,
    onToggleAutoAdjust: () -> Unit
) {
    val captureNoticeText = camState.captureNoticeResId?.let { stringResource(it) }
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
            onToggleAutoAdjust = onToggleAutoAdjust,
            modifier = Modifier.align(Alignment.TopCenter)
        )
        CameraBottomControls(
            pageCount = state.pages.size,
            isCapturing = camState.isCapturing,
            hasCameraPermission = camState.hasCameraPermission,
            isCameraReady = isCameraReady,
            captureNoticeText = captureNoticeText,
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
    if (!camState.hasCameraPermission) return
    val capture = camState.imageCapture
    val provider = camState.cameraProviderRef
    if (capture == null || provider == null) {
        camState.requestRebindAndNotify()
        return
    }
    val appContext = context.applicationContext
    val gateway = object : CameraCaptureGateway {
        override fun isUseCaseBound(): Boolean = runCatching {
            provider.isBound(capture)
        }.getOrDefault(false)

        override fun takePicture(
            onSuccess: () -> Unit,
            onError: (CameraCaptureErrorKind) -> Unit
        ) {
            camState.autoCaptureProgress = 0f
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            capture.takePicture(
                ContextCompat.getMainExecutor(appContext),
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val bmp = try {
                            image.toRotatedBitmap()
                        } catch (t: Throwable) {
                            AppLog.error("camera", "Error procesando captura", t)
                            Log.e("GenericDocCamera", "Error procesando captura", t)
                            null
                        } finally {
                            runCatching { image.close() }
                        }
                        onSuccess()
                        if (bmp != null) {
                            onActualResolutionMeasured(bmp.width, bmp.height)
                            onCaptureBitmap(bmp)
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        AppLog.error(
                            "camera",
                            "Error de ImageCapture (code=${exception.imageCaptureError})",
                            exception
                        )
                        Log.e("GenericDocCamera", "Error de ImageCapture", exception)
                        onError(mapCaptureErrorKind(exception.imageCaptureError))
                    }
                }
            )
        }
    }

    val result = camState.captureController.tryCapture(
        gateway = gateway,
        onSuccess = {
            camState.syncFromController()
        },
        onErrorAction = { action ->
            camState.syncFromController()
            if (action == CaptureErrorAction.RebindAndNotify) {
                camState.requestRebindAndNotify()
            }
        }
    )
    camState.syncFromController()
    when (result) {
        CaptureAttemptResult.Started -> Unit
        CaptureAttemptResult.Busy -> Unit
        CaptureAttemptResult.NotBoundRebind -> {
            AppLog.error("camera", "Intento de captura con ImageCapture desvinculado; solicitando rebind")
            camState.requestRebindAndNotify()
        }
    }
}

private fun mapCaptureErrorKind(errorCode: Int): CameraCaptureErrorKind = when (errorCode) {
    ImageCapture.ERROR_INVALID_CAMERA -> CameraCaptureErrorKind.INVALID_CAMERA
    ImageCapture.ERROR_CAMERA_CLOSED -> CameraCaptureErrorKind.CAMERA_CLOSED
    else -> CameraCaptureErrorKind.OTHER
}

@Composable
private fun CameraLifecycleEffects(
    lifecycleOwner: LifecycleOwner,
    camState: CameraScreenState,
    analysisExecutor: ExecutorService,
    liveAnalyzer: VisionEngine.LiveFrameAnalyzer
) {
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP,
                Lifecycle.Event.ON_DESTROY -> {
                    runCatching { camState.cameraRef?.cameraControl?.enableTorch(false) }
                    camState.markUnbound()
                }
                Lifecycle.Event.ON_START -> {
                    if (!camState.isCameraBound &&
                        camState.hasCameraPermission &&
                        camState.previewViewRef != null
                    ) {
                        camState.rebindSignal++
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { camState.cameraRef?.cameraControl?.enableTorch(false) }
            camState.cameraProviderRef = null
            camState.markUnbound()
            camState.previewViewRef = null
            analysisExecutor.shutdown()
            runCatching { analysisExecutor.awaitTermination(250, TimeUnit.MILLISECONDS) }
            liveAnalyzer.close()
        }
    }
    LaunchedEffect(camState.focusTapOffset) {
        if (camState.focusTapOffset != null) {
            camState.focusVisible = true
            delay(950L)
            camState.focusVisible = false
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
    rebindSignal: Int,
    readTorchEnabled: () -> Boolean,
    analysisExecutor: ExecutorService,
    liveAnalyzer: VisionEngine.LiveFrameAnalyzer,
    onLiveAnalysisResult: (FrameAnalysisResult) -> Unit,
    onCameraBound: (ProcessCameraProvider, Camera, ImageCapture, Boolean, Boolean) -> Unit,
    onCameraUnbound: () -> Unit,
    onActualResolutionMeasured: (Int, Int) -> Unit
) {
    var lastAnalysisMs by remember { mutableLongStateOf(0L) }
    val appContext = remember(context) { context.applicationContext }

    DisposableEffect(hasCameraPermission, previewViewRef, captureQuality, lifecycleOwner, rebindSignal) {
        var disposed = false
        var activeProvider: ProcessCameraProvider? = null
        var activePreview: Preview? = null
        var activeAnalysis: ImageAnalysis? = null
        var activeUseCases: Array<UseCase> = emptyArray()

        fun releaseBoundUseCases() {
            runCatching { activeAnalysis?.clearAnalyzer() }
            runCatching { activePreview?.surfaceProvider = null }
            val provider = activeProvider
            val toUnbind = activeUseCases
            if (provider != null && toUnbind.isNotEmpty()) {
                runCatching { provider.unbind(*toUnbind) }
            }
            activeAnalysis = null
            activePreview = null
            activeUseCases = emptyArray()
            activeProvider = null
        }

        val pv = previewViewRef
        if (!hasCameraPermission || pv == null) {
            onCameraUnbound()
            return@DisposableEffect onDispose {}
        }
        onCameraUnbound()
        val cameraProviderFuture = ProcessCameraProvider.getInstance(appContext)
        cameraProviderFuture.addListener({
            if (disposed || lifecycleOwner.lifecycle.currentState == Lifecycle.State.DESTROYED) {
                return@addListener
            }
            val cameraProvider = try {
                cameraProviderFuture.get()
            } catch (t: Throwable) {
                AppLog.error("camera", "No se pudo obtener ProcessCameraProvider", t)
                Log.e("GenericDocCamera", "No se pudo obtener ProcessCameraProvider", t)
                onCameraUnbound()
                return@addListener
            }
            val selector = try {
                when {
                    cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                    cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> null
                }
            } catch (t: Throwable) {
                AppLog.error("camera", "Error consultando cámaras disponibles", t)
                Log.e("GenericDocCamera", "Error consultando cámaras disponibles", t)
                null
            }
            if (selector == null) {
                AppLog.error("camera", "No hay cámaras disponibles en el dispositivo")
                Log.e("GenericDocCamera", "No hay cámaras disponibles en el dispositivo")
                onCameraUnbound()
                return@addListener
            }

            val preview = Preview.Builder().build().also { it.surfaceProvider = pv.surfaceProvider }
            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setResolutionSelector(buildResolutionSelector(captureQuality))
                .build()
            val analysis = buildImageAnalysisUseCase(
                analysisExecutor = analysisExecutor,
                liveAnalyzer = liveAnalyzer,
                getLastAnalysisMs = { lastAnalysisMs },
                setLastAnalysisMs = { lastAnalysisMs = it },
                onLiveAnalysisResult = onLiveAnalysisResult
            )

            var boundWithAnalysis = true
            val boundCamera = try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, capture, analysis)
            } catch (primaryError: Throwable) {
                boundWithAnalysis = false
                runCatching { analysis.clearAnalyzer() }
                Log.w("GenericDocCamera", "Fallo al vincular preview+capture+analysis; reintentando sin analysis", primaryError)
                try {
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                } catch (fallbackError: Throwable) {
                    AppLog.error("camera", "No se pudo vincular la cámara", fallbackError)
                    Log.e("GenericDocCamera", "No se pudo vincular la cámara", fallbackError)
                    null
                }
            }

            activeProvider = cameraProvider
            activePreview = preview
            activeAnalysis = if (boundWithAnalysis) analysis else null
            activeUseCases = if (boundWithAnalysis) {
                arrayOf(preview, capture, analysis)
            } else {
                arrayOf(preview, capture)
            }

            if (disposed || boundCamera == null || lifecycleOwner.lifecycle.currentState == Lifecycle.State.DESTROYED) {
                releaseBoundUseCases()
                onCameraUnbound()
                return@addListener
            }

            val flashAvailable = boundCamera.cameraInfo.hasFlashUnit()
            val nextTorch = if (!flashAvailable) false else readTorchEnabled()
            if (nextTorch) runCatching { boundCamera.cameraControl.enableTorch(true) }
            onCameraBound(cameraProvider, boundCamera, capture, flashAvailable, nextTorch)
            capture.resolutionInfo?.resolution?.let { actual ->
                onActualResolutionMeasured(actual.width, actual.height)
            }
        }, ContextCompat.getMainExecutor(appContext))

        onDispose {
            disposed = true
            releaseBoundUseCases()
            onCameraUnbound()
        }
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
    return try {
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        BitmapLifecycle.recycleIfNotIn(raw, rotated)
        rotated
    } catch (t: Throwable) {
        BitmapLifecycle.recycleIfNotIn(raw)
        throw t
    }
}
