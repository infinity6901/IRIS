package io.github.infinity6901.iris.core

import io.github.infinity6901.iris.core.TrackingEvent as E
import io.github.infinity6901.iris.core.TrackingState as S
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackingSessionControllerTest {
    private class FakeCamera : CameraHost {
        val started = mutableListOf<Long>()
        val stopped = mutableListOf<Long>()
        var refuse = false
        override fun start(session: Long) {
            check(!refuse) { "refused" }
            started += session
        }
        override fun stop(session: Long) {
            stopped += session
        }
    }

    private val camera = FakeCamera()
    private val controller = TrackingSessionController(camera)
    private val state get() = controller.snapshot.value.state
    private val start = E.UserStart(ActionTarget.IN_APP, permissionGranted = true, calibrated = false)

    private fun open(): Long {
        controller.submit(start)
        val session = camera.started.last()
        controller.onCameraEvent(session, E.CameraAvailable)
        return session
    }

    @Test
    fun startThenStopWaitsForTheCameraToClose() {
        val session = open()
        assertEquals(S.CALIBRATING, state)
        controller.submit(E.UserStop)
        assertEquals(S.STOPPING, state)
        assertEquals(listOf(session), camera.stopped)
        controller.onCameraClosed(session)
        assertEquals(S.STOPPED, state)
    }

    @Test
    fun missingPermissionNeverStartsTheCamera() {
        controller.submit(E.UserStart(ActionTarget.IN_APP, permissionGranted = false, calibrated = false))
        assertEquals(S.STOPPED, state)
        assertEquals(emptyList<Long>(), camera.started)
    }

    @Test
    fun refusedStartEndsStopped() {
        camera.refuse = true
        controller.submit(start)
        assertEquals(S.STOPPED, state)
    }

    @Test
    fun lockClosesTheCameraAndStopDoesNotHang() {
        val session = open()
        controller.submit(E.ScreenLocked)
        assertEquals(listOf(session), camera.stopped)
        controller.onCameraClosed(session)
        assertEquals(S.PAUSED_LOCKED, state)
        controller.submit(E.UserStop)
        assertEquals(S.STOPPED, state)
    }

    @Test
    fun stopRightAfterLockStillWaitsForTheCamera() {
        val session = open()
        controller.submit(E.ScreenLocked)
        controller.submit(E.UserStop)
        assertEquals(S.STOPPING, state)
        controller.onCameraClosed(session)
        assertEquals(S.STOPPED, state)
    }

    @Test
    fun reportsFromAnOldSessionAreIgnored() {
        val old = open()
        controller.submit(E.ScreenLocked)
        controller.submit(E.Unlocked)
        controller.submit(E.UserResume(fromVisibleActivity = true))
        val new = camera.started.last()
        assertEquals(S.STARTING, state)
        controller.onCameraEvent(old, E.CameraFailure)
        controller.onCameraClosed(old)
        assertEquals(S.STARTING, state)
        controller.onCameraEvent(new, E.CameraAvailable)
        assertEquals(S.CALIBRATING, state)
    }

    @Test
    fun cameraDyingByItselfRequiresResume() {
        val session = open()
        controller.onCameraClosed(session)
        assertEquals(S.RESUME_REQUIRED, state)
        assertEquals(false, controller.snapshot.value.cameraValid)
    }

    @Test
    fun cameraFailureStopsTheSession() {
        val session = open()
        controller.onCameraEvent(session, E.CameraFailure)
        assertEquals(S.STOPPING, state)
        controller.onCameraClosed(session)
        assertEquals(S.STOPPED, state)
    }

    @Test
    fun cameraSignalsIgnoreStartupAndReportChangesOnce() {
        val signals = CameraSignals()
        assertEquals(null, signals.onState(false, CameraFault.NONE))
        assertEquals(E.CameraAvailable, signals.onState(true, CameraFault.NONE))
        assertEquals(E.CameraPreempted(true), signals.onState(false, CameraFault.RECOVERABLE))
        assertEquals(null, signals.onState(false, CameraFault.NONE))
        assertEquals(E.CameraAvailable, signals.onState(true, CameraFault.NONE))
        assertEquals(E.CameraFailure, signals.onState(false, CameraFault.CRITICAL))
    }
}
