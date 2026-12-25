package io.github.infinity6901.iris.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import io.github.infinity6901.iris.core.TrackingEvent as Event
import io.github.infinity6901.iris.core.TrackingState as State

data class DirectionalUi(
    /** True while targets are on screen. [target] null then means the centre. */
    val collecting: Boolean = false,
    val mode: ControlMode = ControlMode.EYES,
    val target: Direction? = null,
    val progress: Float = 0f,
    val recording: Boolean = false,
    val result: CalibrationResult? = null,
    val timedOut: Boolean = false,
    val direction: Direction? = null,
    /** Progress of the current look towards a page turn or resume. */
    val dwell: Float = 0f,
    val page: Int = 0,
    val pageTurns: Int = 0,
)

/**
 * Feeds face results into calibration and the reading test. Call from one thread.
 * All state changes go through the controller.
 */
class DirectionalSession(
    private val controller: TrackingSessionController,
    private val pageCount: Int,
    /** Receives looks meant for another app, with the epoch and time of the gaze behind them. */
    private val onSystemAction: (Direction, Long, Long) -> Unit = { _, _, _ -> },
) {
    private val mutableUi = MutableStateFlow(DirectionalUi())
    val ui: StateFlow<DirectionalUi> = mutableUi.asStateFlow()

    private var collector: CalibrationCollector? = null
    private var calibration: DirectionalCalibration? = null
    private var envelope: Envelope? = null
    private var signal = Signal.IRIS

    private var epoch = -1L
    private var goodCount = 0
    private var badSince: Long? = null
    private var smoothed: GazeFeature? = null
    private var smoothedAt = 0L
    private var active: Direction? = null
    private var pageDwell = DwellDetector(dwellMs = 700, cooldownMs = 1_200)
    private var holdNextStart = false
    private val resumeDwell = DwellDetector(dwellMs = 2_000)

    val hasCalibration: Boolean get() = calibration != null

    /** Sets how long a look must be held before it acts. */
    fun setDwell(millis: Long) {
        pageDwell = DwellDetector(dwellMs = millis, cooldownMs = 1_200)
    }

    /** Pauses as soon as the next session reaches tracking, so it never starts in control. */
    fun holdNextStart() {
        holdNextStart = true
    }

    fun beginCalibration(mode: ControlMode) {
        if (controller.snapshot.value.state != State.CALIBRATING) return
        collector = CalibrationCollector(mode)
        mutableUi.value = mutableUi.value.copy(
            collecting = true, mode = mode, target = null, progress = 0f, result = null, timedOut = false,
        )
    }

    fun cancelCalibration() {
        collector = null
        mutableUi.value = mutableUi.value.copy(collecting = false)
        controller.submit(Event.CalibrationCancelled)
    }

    fun onObservation(o: Observation) {
        val before = controller.snapshot.value
        if (before.epoch != epoch) {
            epoch = before.epoch
            resetRuntime()
        }
        if (before.state == State.CALIBRATING) {
            calibrate(o)
            return
        }
        if (collector != null) {
            collector = null
            mutableUi.value = mutableUi.value.copy(collecting = false)
        }
        val fitted = calibration ?: return
        watchQuality(o)
        if (holdNextStart && controller.snapshot.value.state == State.TRACKING) {
            holdNextStart = false
            controller.submit(Event.UserPause)
            return
        }
        steer(fitted, o)
    }

    private fun calibrate(o: Observation) {
        val current = collector ?: return
        current.add(o)
        when {
            current.done -> {
                val result = current.result()
                collector = null
                mutableUi.value = mutableUi.value.copy(collecting = false, result = result)
                if (result.calibration != null) {
                    calibration = result.calibration
                    signal = checkNotNull(result.signal)
                    envelope = result.envelope
                    controller.submit(Event.CalibrationSucceeded)
                }
            }
            current.timedOut -> {
                collector = null
                mutableUi.value = mutableUi.value.copy(collecting = false, timedOut = true)
            }
            else -> mutableUi.value = mutableUi.value.copy(
                target = current.target, progress = current.progress, recording = current.recording,
            )
        }
    }

    /** Reports steady tracking, or a problem that has lasted longer than a blink. */
    private fun watchQuality(o: Observation) {
        val moved = o.quality == FaceQuality.OK && envelope?.contains(o) == false
        if (o.quality == FaceQuality.OK && !moved) {
            badSince = null
            goodCount++
            val now = controller.snapshot.value
            if (goodCount >= STABLE_SAMPLES && !now.stable) controller.submit(Event.StableTracking(now.epoch))
            return
        }
        goodCount = 0
        val since = badSince ?: o.timeMs.also { badSince = it }
        if (o.timeMs - since < LOSS_MS) return
        controller.submit(
            when {
                moved || o.quality == FaceQuality.HEAD_TURNED -> Event.CalibrationDrift
                o.quality == FaceQuality.NO_FACE -> Event.FaceLost
                else -> Event.ConfidenceLow
            },
        )
    }

    private fun steer(fitted: DirectionalCalibration, o: Observation) {
        val snapshot = controller.snapshot.value
        if (snapshot.epoch != epoch) return
        val gaze = signal.read(o)
        if (gaze == null || o.quality != FaceQuality.OK || envelope?.contains(o) != true) {
            mutableUi.value = mutableUi.value.copy(direction = null, dwell = 0f)
            return
        }
        active = fitted.classify(smooth(gaze, o.timeMs), active)
        mutableUi.value = mutableUi.value.copy(direction = active)
        when (snapshot.state) {
            State.TRACKING -> pageDwell.onSample(active, o.timeMs)?.let {
                if (snapshot.target == ActionTarget.SYSTEM) {
                    onSystemAction(it, epoch, o.timeMs)
                } else {
                    turnPage(it)
                }
            }
            // Looking up for two seconds is the only gaze action that resumes.
            State.PAUSED_USER, State.PAUSED_CONFIDENCE ->
                if (resumeDwell.onSample(active, o.timeMs) == Direction.UP) {
                    controller.submit(Event.GazeResumeHeld(epoch))
                }
            else -> Unit
        }
        val detector = if (snapshot.state == State.TRACKING) pageDwell else resumeDwell
        mutableUi.value = mutableUi.value.copy(dwell = detector.progress(o.timeMs))
    }

    private fun turnPage(direction: Direction) {
        val step = when (direction) {
            Direction.DOWN -> 1
            Direction.UP -> -1
            else -> return
        }
        val ui = mutableUi.value
        val page = (ui.page + step).coerceIn(0, pageCount - 1)
        if (page != ui.page) mutableUi.value = ui.copy(page = page, pageTurns = ui.pageTurns + 1)
    }

    private fun smooth(gaze: GazeFeature, timeMs: Long): GazeFeature {
        val previous = smoothed
        val elapsed = timeMs - smoothedAt
        val next = if (previous == null || elapsed !in 0..300) {
            gaze
        } else {
            val alpha = elapsed / (elapsed + SMOOTHING_MS)
            GazeFeature(
                previous.x + alpha * (gaze.x - previous.x),
                previous.y + alpha * (gaze.y - previous.y),
            )
        }
        smoothed = next
        smoothedAt = timeMs
        return next
    }

    private fun resetRuntime() {
        goodCount = 0
        badSince = null
        smoothed = null
        active = null
        pageDwell.reset()
        resumeDwell.reset()
        mutableUi.value = mutableUi.value.copy(direction = null, dwell = 0f)
    }

    private companion object {
        const val STABLE_SAMPLES = 10
        const val LOSS_MS = 600L
        const val SMOOTHING_MS = 120f
    }
}
