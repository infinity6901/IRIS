package io.github.infinity6901.iris.core

/**
 * Fires once after a zone is held for [dwellMs]. The gaze must return to neutral before
 * anything fires again, and [cooldownMs] must have passed.
 */
class DwellDetector(
    private val dwellMs: Long = 700,
    private val cooldownMs: Long = 600,
    private val maxSampleGapMs: Long = 200,
) {
    private var zone: Direction? = null
    private var since = 0L
    private var last: Long? = null
    private var firedAt: Long? = null
    private var armed = false

    fun onSample(direction: Direction?, timeMs: Long): Direction? {
        val previous = last
        last = timeMs
        if (previous != null && timeMs - previous !in 0..maxSampleGapMs) {
            zone = null
            armed = false
        }
        if (direction == null) {
            zone = null
            armed = true
            return null
        }
        if (direction != zone) {
            zone = direction
            since = timeMs
        }
        val cooled = firedAt?.let { timeMs - it >= cooldownMs } ?: true
        if (!armed || !cooled || timeMs - since < dwellMs) return null
        armed = false
        firedAt = timeMs
        return direction
    }

    /** Call whenever the tracking epoch changes. */
    fun reset() {
        zone = null
        last = null
        armed = false
    }
}
