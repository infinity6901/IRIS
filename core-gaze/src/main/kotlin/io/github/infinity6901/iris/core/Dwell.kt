package io.github.infinity6901.iris.core

/**
 * Fires once after a zone is held for [dwellMs]. The gaze must return to neutral before
 * anything fires again, and [cooldownMs] must have passed. Neutral readings no longer than
 * [dropoutMs] after the zone was last seen are treated as jitter. With [repeatMs] set, a zone
 * that stays held keeps firing at that interval.
 */
class DwellDetector(
    private val dwellMs: Long = 700,
    private val cooldownMs: Long = 600,
    private val maxSampleGapMs: Long = 200,
    private val dropoutMs: Long = 150,
    private val repeatMs: Long? = null,
) {
    private var zone: Direction? = null
    private var since = 0L
    private var last: Long? = null
    private var firedAt: Long? = null
    private var armed = false
    private var repeating = false
    private var seen = 0L

    fun onSample(direction: Direction?, timeMs: Long): Direction? {
        val previous = last
        last = timeMs
        if (previous != null && timeMs - previous !in 0..maxSampleGapMs) {
            zone = null
            armed = false
            repeating = false
        }
        if (direction == null) {
            if (zone != null && timeMs - seen <= dropoutMs) return null
            repeating = false
            zone = null
            armed = true
            return null
        }
        if (direction != zone) {
            repeating = false
            zone = direction
            since = timeMs
        }
        seen = timeMs
        if (repeating && repeatMs != null) {
            if (timeMs - checkNotNull(firedAt) < repeatMs) return null
            firedAt = timeMs
            return direction
        }
        val cooled = firedAt?.let { timeMs - it >= cooldownMs } ?: true
        if (!armed || !cooled || timeMs - since < dwellMs) return null
        armed = false
        firedAt = timeMs
        repeating = repeatMs != null
        return direction
    }

    /** How far the current look is towards firing, from 0 to 1. */
    fun progress(timeMs: Long): Float =
        if (zone == null || !armed) 0f else ((timeMs - since).toFloat() / dwellMs).coerceIn(0f, 1f)

    /** Call whenever the tracking epoch changes. */
    fun reset() {
        zone = null
        last = null
        armed = false
        repeating = false
    }
}
