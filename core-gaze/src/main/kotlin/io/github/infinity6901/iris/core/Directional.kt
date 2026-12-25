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
     * Returns the direction looked at, or null for neutral. A direction is entered when its
     * calibrated point is nearer than the centre and every other direction. [active] then keeps
     * its zone until the gaze falls back below [exit] of the way there.
     */
    fun classify(sample: GazeFeature, active: Direction? = null, exit: Float = 0.35f): Direction? {
        if (!sample.x.isFinite() || !sample.y.isFinite()) return null
        if (active != null && active in targets && progress(sample, active) >= exit) return active
        fun distance(point: GazeFeature) = hypot(sample.x - point.x, sample.y - point.y)
        val nearest = targets.entries.minByOrNull { distance(it.value) } ?: return null
        return if (distance(nearest.value) < distance(center)) nearest.key else null
    }

    /** Position along the centre-to-target line: 0 is the centre, 1 is the target. */
    private fun progress(sample: GazeFeature, direction: Direction): Float {
        val target = targets.getValue(direction)
        val dx = target.x - center.x
        val dy = target.y - center.y
        return ((sample.x - center.x) * dx + (sample.y - center.y) * dy) / (dx * dx + dy * dy)
    }

    companion object {
        /**
         * [targets] may leave out left or right. Returns null if up or down is missing, samples
         * are missing, or a target is too close to the centre.
         */
        fun fit(
            center: List<GazeFeature>,
            targets: Map<Direction, List<GazeFeature>>,
            minSeparation: Float = 1e-4f,
        ): DirectionalCalibration? {
            val middle = mean(center) ?: return null
            if (Direction.UP !in targets || Direction.DOWN !in targets) return null
            val means = targets.mapValues { mean(it.value) ?: return null }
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
