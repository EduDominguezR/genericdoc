package com.genericdoc.app

import com.genericdoc.app.ui.scan.CameraCaptureController
import com.genericdoc.app.ui.scan.CameraCaptureErrorKind
import com.genericdoc.app.ui.scan.CameraCaptureGateway
import com.genericdoc.app.ui.scan.CaptureAttemptResult
import com.genericdoc.app.ui.scan.CaptureErrorAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraCaptureControllerTest {

    private class FakeCameraGateway(
        var bound: Boolean = true,
        var throwOnTakePicture: Throwable? = null
    ) : CameraCaptureGateway {
        var takePictureCalls: Int = 0
        var lastOnSuccess: (() -> Unit)? = null
        var lastOnError: ((CameraCaptureErrorKind) -> Unit)? = null

        override fun isUseCaseBound(): Boolean = bound

        override fun takePicture(
            onSuccess: () -> Unit,
            onError: (CameraCaptureErrorKind) -> Unit
        ) {
            takePictureCalls++
            throwOnTakePicture?.let { throw it }
            lastOnSuccess = onSuccess
            lastOnError = onError
        }
    }

    @Test
    fun initiallyNotBound_rejectsCaptureAndRequestsRebind() {
        val controller = CameraCaptureController()
        val gateway = FakeCameraGateway(bound = true)

        assertFalse(controller.isCameraBound)
        val result = controller.tryCapture(gateway)

        assertEquals(CaptureAttemptResult.NotBoundRebind, result)
        assertEquals(0, gateway.takePictureCalls)
        assertEquals(1, controller.rebindRequests)
        assertFalse(controller.isCapturing)
    }

    @Test
    fun boundFlagTrueButUseCaseUnbound_rejectsCaptureAndClearsReadyState() {
        val controller = CameraCaptureController()
        val gateway = FakeCameraGateway(bound = false)
        controller.onBindSucceeded()

        val result = controller.tryCapture(gateway)

        assertEquals(CaptureAttemptResult.NotBoundRebind, result)
        assertEquals(0, gateway.takePictureCalls)
        assertFalse(controller.isCameraBound)
        assertEquals(1, controller.rebindRequests)
    }

    @Test
    fun preventsDoubleTapWhileCaptureInFlight_andAllowsNextAfterSuccess() {
        val controller = CameraCaptureController()
        val gateway = FakeCameraGateway(bound = true)
        controller.onBindSucceeded()

        val first = controller.tryCapture(gateway)
        val second = controller.tryCapture(gateway)

        assertEquals(CaptureAttemptResult.Started, first)
        assertEquals(CaptureAttemptResult.Busy, second)
        assertTrue(controller.isCapturing)
        assertEquals(1, gateway.takePictureCalls)

        gateway.lastOnSuccess?.invoke()
        assertFalse(controller.isCapturing)

        val third = controller.tryCapture(gateway)
        assertEquals(CaptureAttemptResult.Started, third)
        assertEquals(2, gateway.takePictureCalls)
    }

    @Test
    fun cameraClosedAndInvalidCameraErrors_requestRebindAndRecoverAfterRebind() {
        val controller = CameraCaptureController()
        val gateway = FakeCameraGateway(bound = true)
        val actions = mutableListOf<CaptureErrorAction>()

        controller.onBindSucceeded()
        assertEquals(CaptureAttemptResult.Started, controller.tryCapture(gateway, onErrorAction = actions::add))
        gateway.lastOnError?.invoke(CameraCaptureErrorKind.CAMERA_CLOSED)

        assertFalse(controller.isCapturing)
        assertFalse(controller.isCameraBound)
        assertEquals(1, controller.rebindRequests)
        assertEquals(listOf(CaptureErrorAction.RebindAndNotify), actions)

        // Retry after successful rebind works cleanly.
        controller.onBindSucceeded()
        assertEquals(CaptureAttemptResult.Started, controller.tryCapture(gateway, onErrorAction = actions::add))
        gateway.lastOnError?.invoke(CameraCaptureErrorKind.INVALID_CAMERA)

        assertFalse(controller.isCapturing)
        assertFalse(controller.isCameraBound)
        assertEquals(2, controller.rebindRequests)
        assertEquals(
            listOf(CaptureErrorAction.RebindAndNotify, CaptureErrorAction.RebindAndNotify),
            actions
        )

        controller.onBindSucceeded()
        assertEquals(CaptureAttemptResult.Started, controller.tryCapture(gateway))
        gateway.lastOnSuccess?.invoke()
        assertTrue(controller.isCameraBound)
        assertFalse(controller.isCapturing)
    }

    @Test
    fun otherCaptureError_keepsCameraBoundAndOnlyLogs() {
        val controller = CameraCaptureController()
        val gateway = FakeCameraGateway(bound = true)
        val actions = mutableListOf<CaptureErrorAction>()

        controller.onBindSucceeded()
        controller.tryCapture(gateway, onErrorAction = actions::add)
        gateway.lastOnError?.invoke(CameraCaptureErrorKind.OTHER)

        assertFalse(controller.isCapturing)
        assertTrue(controller.isCameraBound)
        assertEquals(0, controller.rebindRequests)
        assertEquals(listOf(CaptureErrorAction.LogOnly), actions)
    }

    @Test
    fun synchronousThrowDuringTakePicture_recoversWithoutGettingStuck() {
        val controller = CameraCaptureController()
        val gateway = FakeCameraGateway(
            bound = true,
            throwOnTakePicture = IllegalStateException("Not bound to a valid Camera")
        )
        val actions = mutableListOf<CaptureErrorAction>()
        controller.onBindSucceeded()

        val result = controller.tryCapture(gateway, onErrorAction = actions::add)

        assertEquals(CaptureAttemptResult.NotBoundRebind, result)
        assertFalse(controller.isCapturing)
        assertFalse(controller.isCameraBound)
        assertEquals(1, controller.rebindRequests)
        assertTrue(actions.isEmpty())
    }

    @Test
    fun onUnboundOrStopped_clearsBothBoundAndCapturingFlags() {
        val controller = CameraCaptureController()
        val gateway = FakeCameraGateway(bound = true)
        controller.onBindSucceeded()
        controller.tryCapture(gateway)
        assertTrue(controller.isCameraBound)
        assertTrue(controller.isCapturing)

        controller.onUnboundOrStopped()
        assertFalse(controller.isCameraBound)
        assertFalse(controller.isCapturing)
    }
}
