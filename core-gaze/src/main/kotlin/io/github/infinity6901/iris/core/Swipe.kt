package io.github.infinity6901.iris.core

/** What "next" and "previous" mean in the app being controlled. */
enum class Profile { READING, MANGA_NEXT_LEFT, MANGA_NEXT_RIGHT }

/** One straight finger stroke in display pixels. */
data class Swipe(val fromX: Float, val fromY: Float, val toX: Float, val toY: Float) {
    companion object {
        /**
         * Looking down means next and up means previous. Returns null for other directions.
         * Strokes stay in the middle of the screen, clear of system gesture edges.
         */
        fun plan(direction: Direction, profile: Profile, width: Int, height: Int): Swipe? {
            val forward = when (direction) {
                Direction.DOWN -> true
                Direction.UP -> false
                else -> return null
            }
            if (width <= 0 || height <= 0) return null
            fun stroke(x1: Float, y1: Float, x2: Float, y2: Float) =
                Swipe(x1 * width, y1 * height, x2 * width, y2 * height)
            val next = when (profile) {
                // Scrolling forward drags the content up.
                Profile.READING -> stroke(0.5f, 0.7f, 0.5f, 0.35f)
                Profile.MANGA_NEXT_LEFT -> stroke(0.8f, 0.5f, 0.2f, 0.5f)
                Profile.MANGA_NEXT_RIGHT -> stroke(0.2f, 0.5f, 0.8f, 0.5f)
            }
            return if (forward) next else Swipe(next.toX, next.toY, next.fromX, next.fromY)
        }
    }
}
