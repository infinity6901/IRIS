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
    val autoScrolling: Boolean = false,
)

/**
 * Feeds face results into calibration and the reading test. Call from one thread.
 * All state changes go through the controller.
 */
class DirectionalSession(
    private val controller: TrackingSessionController,
    private val pageCount: Int,
    /** Receives requests for another app, with the epoch and time of the gaze behind them. */
    private val onSystemAction: (SystemAction, Long, Long) -> Unit = { _, _, _ -> },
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

    private var scrollMode = ScrollMode.STEP
    private var autoSince = 0L
    private var stopLookSince: Long? = null
    private var lostSince: Long? = null

    /** When the last face result arrived. Scrolling must not continue without new ones. */
    var lastObservationMs = 0L
        private set

    /** Sets how long a look must be held, and what holding it does in other apps. */
    fun configure(dwellMs: Long, mode: ScrollMode) {
        scrollMode = mode
        pageDwell = DwellDetector(
            dwellMs = dwellMs,
            cooldownMs = 1_200,
            repeatMs = if (mode == ScrollMode.HOLD) REPEAT_MS else null,
        )
    }

    fun stopAutoScroll() {
        if (!mutableUi.value.autoScrolling) return
        mutableUi.value = mutableUi.value.copy(autoScrolling = false)
        // The look that stopped it must not also act.
        pageDwell.reset()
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
        lastObservationMs = o.timeMs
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
            val since = lostSince ?: o.timeMs.also { lostSince = it }
            if (o.timeMs - since >= AUTO_LOSS_MS) stopAutoScroll()
            return
        }
        lostSince = null
        active = fitted.classify(smooth(gaze, o.timeMs), active)
        mutableUi.value = mutableUi.value.copy(direction = active)
        when (snapshot.state) {
            State.TRACKING -> when {
                mutableUi.value.autoScrolling -> watchForStop(o.timeMs)
                else -> pageDwell.onSample(active, o.timeMs)?.let { act(it, snapshot.target, o.timeMs) }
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

    private fun act(direction: Direction, target: ActionTarget, timeMs: Long) {
        when {
            target != ActionTarget.SYSTEM -> turnPage(direction)
            scrollMode == ScrollMode.AUTO && direction == Direction.DOWN -> {
                autoSince = timeMs
                stopLookSince = null
                mutableUi.value = mutableUi.value.copy(autoScrolling = true)
                onSystemAction(SystemAction.StartAuto, epoch, timeMs)
            }
            else -> onSystemAction(SystemAction.Step(direction), epoch, timeMs)
        }
    }

    /** Stopping is quicker than starting and needs no return to the middle first. */
    private fun watchForStop(timeMs: Long) {
        if (timeMs - autoSince >= AUTO_LIMIT_MS) {
            stopAutoScroll()
            return
        }
        if (active != Direction.UP) {
            stopLookSince = null
            return
        }
        val since = stopLookSince ?: timeMs.also { stopLookSince = it }
        if (timeMs - since >= AUTO_STOP_MS) stopAutoScroll()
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
        lostSince = null
        stopLookSince = null
        mutableUi.value = mutableUi.value.copy(direction = null, dwell = 0f, autoScrolling = false)
    }

    private companion object {
        const val STABLE_SAMPLES = 10
        const val LOSS_MS = 600L
        const val SMOOTHING_MS = 120f
        const val REPEAT_MS = 900L
        const val AUTO_STOP_MS = 400L
        const val AUTO_LOSS_MS = 400L
        const val AUTO_LIMIT_MS = 5 * 60_000L
    }
}
