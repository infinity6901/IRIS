package io.github.infinity6901.iris.core

import kotlin.math.hypot

enum class Direction { UP, DOWN, LEFT, RIGHT }

data class GazeFeature(val x: Float, val y: Float)

/** Five-point calibration: a neutral centre and one centroid per direction. */
class DirectionalCalibration private constructor(
    private val center: GazeFeature,
    private val targets: Map<Direction, GazeFeature>,
) {
    /**
     * Returns the direction looked at, or null for neutral. [active] keeps its zone until
     * the gaze falls below [exit], which is lower than [enter].
     */
    fun classify(
        sample: GazeFeature,
        active: Direction? = null,
        enter: Float = 0.6f,
        exit: Float = 0.4f,
    ): Direction? {
        if (!sample.x.isFinite() || !sample.y.isFinite()) return null
        if (active != null && progress(sample, active) >= exit) return active
        return Direction.entries
            .map { it to progress(sample, it) }
            .filter { it.second >= enter }
            .maxByOrNull { it.second }
            ?.first
    }

    /** Position along the centre-to-target line: 0 is the centre, 1 is the target. */
    private fun progress(sample: GazeFeature, direction: Direction): Float {
        val target = targets.getValue(direction)
        val dx = target.x - center.x
        val dy = target.y - center.y
        return ((sample.x - center.x) * dx + (sample.y - center.y) * dy) / (dx * dx + dy * dy)
    }

    companion object {
        /** Returns null if samples are missing or a direction is too close to the centre. */
        fun fit(
            center: List<GazeFeature>,
            targets: Map<Direction, List<GazeFeature>>,
            minSeparation: Float = 0.05f,
        ): DirectionalCalibration? {
            val middle = mean(center) ?: return null
            val means = Direction.entries.associateWith { mean(targets[it].orEmpty()) ?: return null }
            val separated = means.values.all { hypot(it.x - middle.x, it.y - middle.y) >= minSeparation }
            return if (separated) DirectionalCalibration(middle, means) else null
        }

        private fun mean(samples: List<GazeFeature>): GazeFeature? {
            if (samples.isEmpty() || samples.any { !it.x.isFinite() || !it.y.isFinite() }) return null
            return GazeFeature(
                samples.map { it.x }.average().toFloat(),
                samples.map { it.y }.average().toFloat(),
            )
        }
    }
}
