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
    private val actions = mutableListOf<SystemAction>()
    private val session = DirectionalSession(controller, pageCount = 3) { a, _, _ -> actions += a }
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
        pitch: Float = 0f,
        look: GazeFeature? = gaze,
    ) {
        repeat((millis / 33).toInt()) {
            time += 33
            val pose = HeadPose(yaw, pitch, 0f)
            session.onObservation(Observation(quality, gaze, look, pose, 0.2f, 0.3f, time))
        }
    }

    private fun start() {
        controller.submit(TrackingEvent.UserStart(ActionTarget.IN_APP, true, session.hasCalibration))
        controller.onCameraEvent(camera.session, TrackingEvent.CameraAvailable)
    }

    /** Runs a calibration. [signals] supplies iris and blendshape values for each target. */
    private fun calibrate(
        mode: ControlMode = ControlMode.EYES,
        signals: (Direction?) -> Pair<GazeFeature, GazeFeature> = { at(it) to at(it) },
        head: (Direction?) -> Pair<Float, Float> = { 0f to 0f },
    ) {
        session.beginCalibration(mode)
        var guard = 0
        while (session.ui.value.collecting) {
            val target = session.ui.value.target
            val (iris, look) = signals(target)
            val (yaw, pitch) = head(target)
            feed(iris, 100, yaw = yaw, pitch = pitch, look = look)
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
    fun calibrationValidatesAndPausesBeforeControl() {
        start()
        calibrate()
        assertEquals(S.PAUSED_USER, state)
        val result = session.ui.value.result!!
        assertEquals(listOf(Signal.IRIS, Signal.BLENDSHAPE), result.reports.map { it.signal })
        assertTrue(result.reports.all { it.usable })
        val lines = result.numbers.lines()
        assertEquals(12, lines.size)
        assertTrue(lines[3].startsWith("1 UP 0.000/0.000 -0.100/0.000"))
    }

    @Test
    fun noEyeMovementFailsAndStaysCalibrating() {
        start()
        calibrate(signals = { center to center })
        assertEquals(S.CALIBRATING, state)
        assertFalse(session.hasCalibration)
        assertTrue(session.ui.value.result!!.reports.none { it.usable })
    }

    @Test
    fun movementThatDoesNotRepeatFails() {
        val collector = CalibrationCollector(ControlMode.EYES)
        var t = 0L
        while (!collector.done) {
            // The second round moves the opposite way to the first.
            val flip = if (collector.step < 5) 1f else -1f
            val v = at(collector.target).let { GazeFeature(it.x * flip, it.y * flip) }
            t += 33
            collector.add(Observation(FaceQuality.OK, v, v, HeadPose(0f, 0f, 0f), 0.2f, 0.3f, t))
        }
        assertEquals(null, collector.result().calibration)
    }

    @Test
    fun theSignalThatWorksIsChosen() {
        start()
        calibrate(signals = { center to at(it) })
        assertEquals(Signal.BLENDSHAPE, session.ui.value.result!!.signal)
        assertEquals(S.PAUSED_USER, state)
    }

    @Test
    fun leftAndRightMayBeMissing() {
        start()
        calibrate(signals = { d ->
            val v = if (d == Direction.LEFT || d == Direction.RIGHT) center else at(d)
            v to v
        })
        assertEquals(S.PAUSED_USER, state)
    }

    @Test
    fun headModeTurnsPagesAndAllowsHeadMovement() {
        fun head(d: Direction?) = when (d) {
            Direction.UP -> 0f to 10f
            Direction.DOWN -> 0f to -10f
            Direction.LEFT -> 10f to 0f
            Direction.RIGHT -> -10f to 0f
            null -> 0f to 0f
        }
        start()
        calibrate(ControlMode.HEAD, signals = { center to center }, head = ::head)
        assertEquals(Signal.HEAD, session.ui.value.result!!.signal)
        feed(center, 600)
        controller.submit(TrackingEvent.UserResume(true))
        feed(center, 300)
        feed(center, 2_000, pitch = -13f)
        assertEquals(S.TRACKING, state)
        assertEquals(1, session.ui.value.page)
    }

    @Test
    fun noFaceTimesOut() {
        start()
        session.beginCalibration(ControlMode.EYES)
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
    fun systemControlStartsPausedAndSendsActionsAfterResume() {
        start()
        calibrate()
        controller.submit(TrackingEvent.UserStop)
        controller.onCameraClosed(camera.session)
        controller.submit(TrackingEvent.AccessibilityConnected)
        session.holdNextStart()
        controller.submit(TrackingEvent.UserStart(ActionTarget.SYSTEM, true, true))
        controller.onCameraEvent(camera.session, TrackingEvent.CameraAvailable)
        feed(at(Direction.DOWN), 3_000)
        assertEquals(S.PAUSED_USER, state)
        assertTrue(actions.isEmpty())
        feed(center, 600)
        feed(at(Direction.UP), 2_600)
        assertEquals(S.TRACKING, state)
        feed(center, 600)
        feed(at(Direction.DOWN), 1_500)
        assertEquals(listOf(SystemAction.Step(Direction.DOWN)), actions)
        assertEquals(0, session.ui.value.page)
        controller.submit(TrackingEvent.AccessibilityDisconnected)
        assertEquals(S.STOPPING, state)
    }

    private fun controlOtherApp(mode: ScrollMode) {
        start()
        calibrate()
        controller.submit(TrackingEvent.UserStop)
        controller.onCameraClosed(camera.session)
        controller.submit(TrackingEvent.AccessibilityConnected)
        session.configure(1_000, mode)
        controller.submit(TrackingEvent.UserStart(ActionTarget.SYSTEM, true, true))
        controller.onCameraEvent(camera.session, TrackingEvent.CameraAvailable)
        feed(center, 900)
        assertEquals(S.TRACKING, state)
    }

    @Test
    fun holdRepeatsUntilTheGazeReturns() {
        controlOtherApp(ScrollMode.HOLD)
        feed(at(Direction.DOWN), 4_000)
        assertTrue(actions.size in 3..4)
        val count = actions.size
        feed(center, 2_000)
        assertEquals(count, actions.size)
    }

    @Test
    fun autoScrollStartsOnLookDownAndStopsOnLookUp() {
        controlOtherApp(ScrollMode.AUTO)
        feed(at(Direction.DOWN), 3_000)
        assertEquals(listOf<SystemAction>(SystemAction.StartAuto), actions)
        assertTrue(session.ui.value.autoScrolling)
        feed(center, 2_000)
        assertTrue(session.ui.value.autoScrolling)
        feed(at(Direction.UP), 900)
        assertFalse(session.ui.value.autoScrolling)
        feed(at(Direction.UP), 3_000)
        assertEquals(1, actions.size)
    }

    @Test
    fun autoScrollStopsWhenTheFaceIsLostOrAfterTheLimit() {
        controlOtherApp(ScrollMode.AUTO)
        feed(at(Direction.DOWN), 2_000)
        feed(null, 500, FaceQuality.NO_FACE)
        assertFalse(session.ui.value.autoScrolling)
        feed(center, 600)
        feed(at(Direction.DOWN), 2_000)
        assertTrue(session.ui.value.autoScrolling)
        feed(center, 5 * 60_000L)
        assertFalse(session.ui.value.autoScrolling)
    }

    @Test
    fun dragsAreSplitIntoShortSegments() {
        val drag = Scrolling.step(forward = true, fraction = 0.4f, width = 1000, height = 2000)
        assertEquals(Swipe(500f, 1400f, 500f, 600f), drag)
        val parts = Scrolling.segments(drag, 500)
        assertEquals(2, parts.size)
        assertEquals(parts[0].toY, parts[1].fromY, 0f)
        assertEquals(drag.toY, parts.last().toY, 0f)
        assertEquals(30, Scrolling.segments(drag, 9_000).size)
    }

    @Test
    fun swipesFollowTheProfile() {
        val next = Swipe.plan(Direction.DOWN, Profile.READING, 1000, 2000)!!
        assertEquals(Swipe(500f, 1400f, 500f, 700f), next)
        val back = Swipe.plan(Direction.UP, Profile.READING, 1000, 2000)!!
        assertEquals(Swipe(500f, 700f, 500f, 1400f), back)
        assertTrue(Swipe.plan(Direction.DOWN, Profile.MANGA_NEXT_LEFT, 1000, 2000)!!.let { it.toX < it.fromX })
        assertTrue(Swipe.plan(Direction.DOWN, Profile.MANGA_NEXT_RIGHT, 1000, 2000)!!.let { it.toX > it.fromX })
        assertEquals(null, Swipe.plan(Direction.LEFT, Profile.READING, 1000, 2000))
        assertEquals(null, Swipe.plan(Direction.DOWN, Profile.READING, 0, 2000))
    }

    @Test
    fun gazeAlreadyRestingUpDoesNotResume() {
        calibrateAndResume()
        controller.submit(TrackingEvent.UserPause)
        feed(at(Direction.UP), 5_000)
        assertEquals(S.PAUSED_USER, state)
    }
}
