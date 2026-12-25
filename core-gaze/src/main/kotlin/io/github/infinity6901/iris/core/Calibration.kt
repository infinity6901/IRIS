package io.github.infinity6901.iris.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/** One face result, reduced to what calibration and control need. */
data class Observation(
    val quality: FaceQuality,
    val gaze: GazeFeature?,
    val pose: HeadPose?,
    val eyeDistance: Float,
    val openness: Float,
    val timeMs: Long,
)

/** Head position at calibration time. Limits are starting guesses. */
data class Envelope(val yaw: Float, val pitch: Float, val eyeDistance: Float) {
    fun contains(o: Observation): Boolean {
        val pose = o.pose ?: return false
        return abs(pose.yaw - yaw) <= 12f && abs(pose.pitch - pitch) <= 12f &&
            o.eyeDistance / eyeDistance in 0.75f..1.3f
    }
}

/** Measured movement for one direction, in eye widths. */
data class DirectionReport(
    val direction: Direction,
    val separation: Float,
    val noise: Float,
    val openness: Float,
) {
    val usable: Boolean get() = separation >= maxOf(MIN_SEPARATION, NOISE_FACTOR * noise)

    companion object {
        const val MIN_SEPARATION = 0.02f
        const val NOISE_FACTOR = 2.5f
    }
}

data class CalibrationResult(
    val calibration: DirectionalCalibration?,
    val envelope: Envelope,
    val report: List<DirectionReport>,
    val centerOpenness: Float,
)

/** Collects the five targets in order. A null target is the centre. */
class CalibrationCollector(
    private val settleMs: Long = 1_200,
    private val samplesNeeded: Int = 30,
    private val timeoutMs: Long = 12_000,
) {
    private val targets: List<Direction?> = listOf(null) + Direction.entries
    private val collected = List(targets.size) { mutableListOf<Observation>() }
    private var index = 0
    private var stepStart: Long? = null

    var timedOut = false
        private set
    val done: Boolean get() = index == targets.size
    val target: Direction? get() = targets.getOrNull(index)
    val progress: Float get() = if (done) 1f else collected[index].size.toFloat() / samplesNeeded

    fun add(o: Observation) {
        if (done || timedOut) return
        val start = stepStart ?: o.timeMs.also { stepStart = it }
        if (o.timeMs - start > timeoutMs) {
            timedOut = true
            return
        }
        if (o.timeMs - start < settleMs) return
        if (o.quality != FaceQuality.OK || o.gaze == null || o.pose == null) return
        collected[index].add(o)
        if (collected[index].size == samplesNeeded) {
            index++
            stepStart = null
        }
    }

    /** Only valid once [done]. */
    fun result(): CalibrationResult {
        check(done)
        val center = collected[0]
        val centerGaze = center.map { it.gaze!! }
        val middle = mean(centerGaze)
        val report = Direction.entries.mapIndexed { i, direction ->
            val samples = collected[i + 1]
            val gaze = samples.map { it.gaze!! }
            val target = mean(gaze)
            val dx = target.x - middle.x
            val dy = target.y - middle.y
            val separation = hypot(dx, dy)
            // Scatter along the line from centre to target, pooled over both.
            val noise = if (separation == 0f) {
                0f
            } else {
                fun variance(points: List<GazeFeature>): Float {
                    val along = points.map { (it.x * dx + it.y * dy) / separation }
                    val average = along.average()
                    return along.map { (it - average) * (it - average) }.average().toFloat()
                }
                sqrt((variance(centerGaze) + variance(gaze)) / 2)
            }
            DirectionReport(direction, separation, noise, samples.map { it.openness }.average().toFloat())
        }
        val calibration = if (report.all { it.usable }) {
            DirectionalCalibration.fit(
                centerGaze,
                Direction.entries.mapIndexed { i, d -> d to collected[i + 1].map { it.gaze!! } }.toMap(),
                minSeparation = DirectionReport.MIN_SEPARATION,
            )
        } else {
            null
        }
        val envelope = Envelope(
            yaw = center.map { it.pose!!.yaw }.average().toFloat(),
            pitch = center.map { it.pose!!.pitch }.average().toFloat(),
            eyeDistance = center.map { it.eyeDistance }.average().toFloat(),
        )
        return CalibrationResult(calibration, envelope, report, center.map { it.openness }.average().toFloat())
    }

    private fun mean(points: List<GazeFeature>) = GazeFeature(
        points.map { it.x }.average().toFloat(),
        points.map { it.y }.average().toFloat(),
    )
}
