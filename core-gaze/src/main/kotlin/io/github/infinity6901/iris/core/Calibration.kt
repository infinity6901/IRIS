package io.github.infinity6901.iris.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

/** One face result, reduced to what calibration and control need. */
data class Observation(
    val quality: FaceQuality,
    val gaze: GazeFeature?,
    /** Eye direction estimated by the model's blendshapes. */
    val look: GazeFeature?,
    val pose: HeadPose?,
    val eyeDistance: Float,
    val openness: Float,
    val timeMs: Long,
)

/** What the user moves to point. */
enum class ControlMode { EYES, HEAD }

/** Where a direction is read from. Eye calibration tries both eye signals. */
enum class Signal(val mode: ControlMode) {
    IRIS(ControlMode.EYES),
    BLENDSHAPE(ControlMode.EYES),
    HEAD(ControlMode.HEAD),
    ;

    fun read(o: Observation): GazeFeature? = when (this) {
        // The eyes counter-rotate when the head turns, so add the head's share back.
        IRIS -> o.gaze?.let { gaze -> o.pose?.let { GazeFeature(gaze.x + IRIS_PER_YAW_DEGREE * it.yaw, gaze.y) } }
        BLENDSHAPE -> o.look
        HEAD -> o.pose?.let { GazeFeature(it.yaw / 30f, it.pitch / 30f) }
    }

    private companion object {
        /** Eye widths per degree, measured on one person and one phone. */
        const val IRIS_PER_YAW_DEGREE = 0.0043f
    }
}

/** Position at calibration time. Limits are starting guesses. */
data class Envelope(val yaw: Float, val pitch: Float, val eyeDistance: Float, val checkPose: Boolean = true) {
    fun contains(o: Observation): Boolean {
        val pose = o.pose ?: return false
        if (o.eyeDistance / eyeDistance !in 0.75f..1.3f) return false
        return !checkPose || (abs(pose.yaw - yaw) <= 12f && abs(pose.pitch - pitch) <= 12f)
    }
}

/**
 * [accuracy] is the share of samples from one round that a calibration made from the other
 * round got right. [moveX] and [moveY] are the average movement from the centre.
 */
data class DirectionReport(val direction: Direction, val accuracy: Float, val moveX: Float, val moveY: Float) {
    val usable: Boolean get() = accuracy >= MIN_ACCURACY

    companion object {
        const val MIN_ACCURACY = 0.8f
        const val MIN_CENTER_ACCURACY = 0.9f
    }
}

data class SignalReport(val signal: Signal, val centerAccuracy: Float, val directions: List<DirectionReport>) {
    private fun usable(d: Direction) = directions.any { it.direction == d && it.usable }

    /** Reading needs up, down and a quiet centre. Left and right are optional. */
    val usable: Boolean
        get() = centerAccuracy >= DirectionReport.MIN_CENTER_ACCURACY &&
            usable(Direction.UP) && usable(Direction.DOWN)

    val score: Float
        get() = minOf(centerAccuracy, directions.filter { it.direction.vertical }.minOfOrNull { it.accuracy } ?: 0f) +
            directions.map { it.accuracy }.average().toFloat() / 100

    private val Direction.vertical get() = this == Direction.UP || this == Direction.DOWN
}

data class CalibrationResult(
    val calibration: DirectionalCalibration?,
    val signal: Signal?,
    val envelope: Envelope,
    val reports: List<SignalReport>,
    /** One line of averages per dot, to diagnose a calibration. Numbers only, no images. */
    val numbers: String,
)

/** Shows the centre and four directions twice. A null target is the centre. */
class CalibrationCollector(
    val mode: ControlMode,
    private val settleMs: Long = 2_000,
    private val samplesNeeded: Int = 20,
    private val timeoutMs: Long = 12_000,
) {
    private val targets: List<Direction?> = List(ROUNDS) { listOf(null) + Direction.entries }.flatten()
    private val collected = List(targets.size) { mutableListOf<Observation>() }
    private var index = 0
    private var stepStart: Long? = null

    var timedOut = false
        private set
    val done: Boolean get() = index == targets.size
    val target: Direction? get() = targets.getOrNull(index)
    val step: Int get() = index

    /** True while samples for the current dot are being recorded. */
    val recording: Boolean get() = !done && collected[index].isNotEmpty()
    val progress: Float get() = if (done) 1f else collected[index].size.toFloat() / samplesNeeded

    fun add(o: Observation) {
        if (done || timedOut) return
        val start = stepStart ?: o.timeMs.also { stepStart = it }
        if (o.timeMs - start > timeoutMs) {
            timedOut = true
            return
        }
        if (o.timeMs - start < settleMs) return
        if (o.quality != FaceQuality.OK || o.gaze == null || o.look == null || o.pose == null) return
        collected[index].add(o)
        if (collected[index].size == samplesNeeded) {
            index++
            stepStart = null
        }
    }

    /** Only valid once [done]. */
    fun result(): CalibrationResult {
        check(done)
        val reports = Signal.entries.filter { it.mode == mode }.map(::evaluate)
        val best = reports.filter { it.usable }.maxByOrNull { it.score }
        val calibration = best?.let { report ->
            val included = report.directions.filter { it.usable }.map { it.direction }
            fit(report.signal, 0 until ROUNDS, included)
        }
        val center = samples(null, 0 until ROUNDS)
        val envelope = Envelope(
            yaw = center.map { it.pose!!.yaw }.average().toFloat(),
            pitch = center.map { it.pose!!.pitch }.average().toFloat(),
            eyeDistance = center.map { it.eyeDistance }.average().toFloat(),
            checkPose = mode == ControlMode.EYES,
        )
        return CalibrationResult(calibration, best?.signal?.takeIf { calibration != null }, envelope, reports, numbers(reports))
    }

    private fun numbers(reports: List<SignalReport>): String {
        fun stats(values: List<Float>): String {
            val average = values.average()
            val spread = sqrt(values.map { (it - average) * (it - average) }.average())
            return String.format(Locale.ROOT, "%.3f/%.3f", average, spread)
        }
        val header = "IRIS $mode " + reports.joinToString(" ") {
            "${it.signal}:" + (listOf(it.centerAccuracy) + it.directions.map { d -> d.accuracy })
                .joinToString(",") { share -> (share * 100).toInt().toString() }
        }
        val rows = targets.indices.map { i ->
            val s = collected[i]
            val values = listOf(
                s.map { it.gaze!!.x }, s.map { it.gaze!!.y }, s.map { it.look!!.x }, s.map { it.look!!.y },
                s.map { it.pose!!.yaw }, s.map { it.pose!!.pitch }, s.map { it.openness }, s.map { it.eyeDistance },
            )
            "${i / (targets.size / ROUNDS) + 1} ${targets[i]?.name ?: "MID"} " + values.joinToString(" ", transform = ::stats)
        }
        return (listOf(header, "round dot ix iy bx by yaw pitch open dist (mean/sd)") + rows).joinToString("\n")
    }

    private fun samples(target: Direction?, rounds: IntRange): List<Observation> =
        targets.indices.filter { targets[it] == target && it / (targets.size / ROUNDS) in rounds }
            .flatMap { collected[it] }

    private fun fit(signal: Signal, rounds: IntRange, directions: List<Direction>) = DirectionalCalibration.fit(
        samples(null, rounds).map { signal.read(it)!! },
        // A side direction that never moved is left out so the rest can still be fitted.
        directions.associateWith { d -> samples(d, rounds).map { signal.read(it)!! } }
            .filter { (d, points) -> d == Direction.UP || d == Direction.DOWN || moved(signal, rounds, points) },
    )

    private fun moved(signal: Signal, rounds: IntRange, points: List<GazeFeature>): Boolean {
        val center = samples(null, rounds).map { signal.read(it)!! }
        val dx = points.map { it.x }.average() - center.map { it.x }.average()
        val dy = points.map { it.y }.average() - center.map { it.y }.average()
        return dx * dx + dy * dy > 1e-6
    }

    private fun evaluate(signal: Signal): SignalReport {
        fun mean(points: List<GazeFeature>) = GazeFeature(
            points.map { it.x }.average().toFloat(),
            points.map { it.y }.average().toFloat(),
        )
        // Train on one round, test on the other, both ways round.
        val folds = (0 until ROUNDS).map { test ->
            val train = 1 - test
            fit(signal, train..train, Direction.entries) to test..test
        }
        fun accuracy(expected: Direction?): Float {
            var correct = 0
            var total = 0
            for ((model, rounds) in folds) {
                val tested = samples(expected, rounds)
                total += tested.size
                if (model != null) {
                    correct += tested.count { model.classify(signal.read(it)!!) == expected }
                }
            }
            return correct.toFloat() / total
        }
        val middle = mean(samples(null, 0 until ROUNDS).map { signal.read(it)!! })
        val directions = Direction.entries.map { d ->
            val at = mean(samples(d, 0 until ROUNDS).map { signal.read(it)!! })
            DirectionReport(d, accuracy(d), at.x - middle.x, at.y - middle.y)
        }
        return SignalReport(signal, accuracy(null), directions)
    }

    companion object {
        const val ROUNDS = 2
    }
}
