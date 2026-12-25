package io.github.infinity6901.iris.core

import io.github.infinity6901.iris.core.TrackingState as S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectionalSessionTest {
    private val camera = object : CameraHost {
        var session = 0L
        override fun start(session: Long) {
            this.session = session
        }
        override fun stop(session: Long) = Unit
    }
    private val controller = TrackingSessionController(camera)
    private val session = DirectionalSession(controller, pageCount = 3)
    private var time = 0L
    private val state get() = controller.snapshot.value.state

    private val center = GazeFeature(0f, 0f)
    private fun at(d: Direction?, size: Float = 0.1f) = when (d) {
        null -> center
        Direction.UP -> GazeFeature(0f, -size)
        Direction.DOWN -> GazeFeature(0f, size)
        Direction.LEFT -> GazeFeature(-size, 0f)
        Direction.RIGHT -> GazeFeature(size, 0f)
    }

    private fun feed(
        gaze: GazeFeature?,
        millis: Long,
        quality: FaceQuality = FaceQuality.OK,
        yaw: Float = 0f,
    ) {
        repeat((millis / 33).toInt()) {
            time += 33
            session.onObservation(Observation(quality, gaze, HeadPose(yaw, 0f, 0f), 0.2f, 0.3f, time))
        }
    }

    private fun start() {
        controller.submit(TrackingEvent.UserStart(ActionTarget.IN_APP, true, session.hasCalibration))
        controller.onCameraEvent(camera.session, TrackingEvent.CameraAvailable)
    }

    private fun calibrate(size: Float = 0.1f) {
        session.beginCalibration()
        var guard = 0
        while (session.ui.value.collecting) {
            feed(at(session.ui.value.target, size), 100)
            check(++guard < 1_000)
        }
    }

    private fun calibrateAndResume() {
        start()
        calibrate()
        assertEquals(S.PAUSED_USER, state)
        feed(center, 600)
        controller.submit(TrackingEvent.UserResume(true))
        assertEquals(S.TRACKING, state)
        feed(center, 300)
    }

    @Test
    fun calibrationReportsSeparationAndPausesBeforeControl() {
        start()
        calibrate()
        assertEquals(S.PAUSED_USER, state)
        val result = session.ui.value.result!!
        assertTrue(result.report.all { it.usable })
        assertEquals(0.1f, result.report.first().separation, 1e-4f)
    }

    @Test
    fun tooLittleEyeMovementFailsAndStaysCalibrating() {
        start()
        calibrate(size = 0.01f)
        assertEquals(S.CALIBRATING, state)
        assertFalse(session.hasCalibration)
        assertTrue(session.ui.value.result!!.report.none { it.usable })
    }

    @Test
    fun noFaceTimesOut() {
        start()
        session.beginCalibration()
        feed(null, 13_000, FaceQuality.NO_FACE)
        assertTrue(session.ui.value.timedOut)
        assertEquals(S.CALIBRATING, state)
    }

    @Test
    fun lookingDownAndUpTurnsOnePageEach() {
        calibrateAndResume()
        feed(at(Direction.DOWN), 3_000)
        assertEquals(1, session.ui.value.page)
        feed(center, 1_500)
        feed(at(Direction.UP), 1_500)
        assertEquals(0, session.ui.value.page)
        assertEquals(2, session.ui.value.pageTurns)
    }

    @Test
    fun blinkIsIgnoredButLastingLossPauses() {
        calibrateAndResume()
        feed(center, 300, FaceQuality.EYES_CLOSED)
        assertEquals(S.TRACKING, state)
        feed(center, 300)
        feed(null, 900, FaceQuality.NO_FACE)
        assertEquals(S.PAUSED_CONFIDENCE, state)
    }

    @Test
    fun headMovementPausesAndGazeHoldResumes() {
        calibrateAndResume()
        feed(center, 900, yaw = 20f)
        assertEquals(S.PAUSED_CONFIDENCE, state)
        feed(at(Direction.UP), 4_000, yaw = 20f)
        assertEquals(S.PAUSED_CONFIDENCE, state)
        feed(center, 600)
        feed(at(Direction.UP), 1_000)
        assertEquals(S.PAUSED_CONFIDENCE, state)
        feed(at(Direction.UP), 1_600)
        assertEquals(S.TRACKING, state)
        assertEquals(0, session.ui.value.pageTurns)
    }

    @Test
    fun gazeAlreadyRestingUpDoesNotResume() {
        calibrateAndResume()
        controller.submit(TrackingEvent.UserPause)
        feed(at(Direction.UP), 5_000)
        assertEquals(S.PAUSED_USER, state)
    }
}
