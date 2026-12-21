package com.genericdoc.app.ui.scan

/**
 * Pure classification of ImageCapture errors relevant to lifecycle recovery.
 */
enum class CameraCaptureErrorKind {
    INVALID_CAMERA,
    CAMERA_CLOSED,
    OTHER
}

sealed interface CaptureAttemptResult {
    data object Started : CaptureAttemptResult
    data object Busy : CaptureAttemptResult
    data object NotBoundRebind : CaptureAttemptResult
}

sealed interface CaptureErrorAction {
    data object RebindAndNotify : CaptureErrorAction
    data object LogOnly : CaptureErrorAction
}

/**
 * Thin camera abstraction so capture-state logic can be unit-tested on the JVM without CameraX.
 */
interface CameraCaptureGateway {
    fun isUseCaseBound(): Boolean
    fun takePicture(
        onSuccess: () -> Unit,
        onError: (CameraCaptureErrorKind) -> Unit
    )
}

/**
 * Tracks explicit camera readiness, prevents double-taps/concurrent captures, rejects stale
 * unbound capture references, and requests recovery rebinds after closed/invalid camera errors.
 */
class CameraCaptureController {
    var isCameraBound: Boolean = false
        private set

    var isCapturing: Boolean = false
        private set

    var rebindRequests: Int = 0
        private set

    fun onBindSucceeded() {
        isCameraBound = true
    }

    fun onUnboundOrStopped() {
        isCameraBound = false
        isCapturing = false
    }

    fun tryCapture(
        gateway: CameraCaptureGateway,
        onSuccess: (() -> Unit)? = null,
        onErrorAction: ((CaptureErrorAction) -> Unit)? = null
    ): CaptureAttemptResult {
        if (isCapturing) return CaptureAttemptResult.Busy
        if (!isCameraBound || !gateway.isUseCaseBound()) {
            isCameraBound = false
            isCapturing = false
            rebindRequests++
            return CaptureAttemptResult.NotBoundRebind
        }
        isCapturing = true
        return try {
            gateway.takePicture(
                onSuccess = {
                    onCaptureSuccess()
                    onSuccess?.invoke()
                },
                onError = { kind ->
                    val action = onCaptureError(kind)
                    onErrorAction?.invoke(action)
                }
            )
            CaptureAttemptResult.Started
        } catch (_: Throwable) {
            onCaptureError(CameraCaptureErrorKind.INVALID_CAMERA)
            CaptureAttemptResult.NotBoundRebind
        }
    }

    fun onCaptureSuccess() {
        isCapturing = false
    }

    fun onCaptureError(kind: CameraCaptureErrorKind): CaptureErrorAction {
        isCapturing = false
        return when (kind) {
            CameraCaptureErrorKind.INVALID_CAMERA,
            CameraCaptureErrorKind.CAMERA_CLOSED -> {
                isCameraBound = false
                rebindRequests++
                CaptureErrorAction.RebindAndNotify
            }
            CameraCaptureErrorKind.OTHER -> CaptureErrorAction.LogOnly
        }
    }
}
