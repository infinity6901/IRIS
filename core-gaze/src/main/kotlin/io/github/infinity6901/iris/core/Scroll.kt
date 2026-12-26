package io.github.infinity6901.iris.core

import kotlin.math.ceil

/** How a held look scrolls in the reading profile. */
enum class ScrollMode {
    /** One step per look. */
    STEP,

    /** Steps repeat while the look is held. */
    HOLD,

    /** A look down starts steady scrolling and a look up stops it. */
    AUTO,
}

/** What the session asks to be done in another app. */
sealed interface SystemAction {
    data class Step(val direction: Direction) : SystemAction
    data object StartAuto : SystemAction
}

object Scrolling {
    /** Longest part of a drag that runs before the state is checked again. */
    const val SEGMENT_MS = 300L

    /** A vertical drag of [fraction] of the screen. Forward moves the finger up. */
    fun step(forward: Boolean, fraction: Float, width: Int, height: Int): Swipe {
        require(fraction > 0f && fraction <= 0.6f)
        val x = width * 0.5f
        val low = height * (0.5f + fraction / 2)
        val high = height * (0.5f - fraction / 2)
        return if (forward) Swipe(x, low, x, high) else Swipe(x, high, x, low)
    }

    /** Splits a drag into equal parts, each no longer than [SEGMENT_MS]. */
    fun segments(drag: Swipe, durationMs: Long): List<Swipe> {
        val count = ceil(durationMs.coerceAtLeast(1) / SEGMENT_MS.toDouble()).toInt()
        fun at(i: Int, from: Float, to: Float) = from + (to - from) * i / count
        return List(count) { i ->
            Swipe(
                at(i, drag.fromX, drag.toX),
                at(i, drag.fromY, drag.toY),
                at(i + 1, drag.fromX, drag.toX),
                at(i + 1, drag.fromY, drag.toY),
            )
        }
    }
}
