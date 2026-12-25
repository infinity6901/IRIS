package io.github.infinity6901.iris.core

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot

/** A landmark in normalized image coordinates of the upright, unmirrored frame. */
data class Point(val x: Float, val y: Float)

/** Degrees. Sign conventions still need checking on a real device. */
data class HeadPose(val yaw: Float, val pitch: Float, val roll: Float) {
    companion object {
        /** Reads a column-major 4x4 face transformation matrix. */
        fun fromMatrix(m: FloatArray): HeadPose? {
            if (m.size != 16 || m.any { !it.isFinite() }) return null
            fun r(row: Int, column: Int) = m[column * 4 + row].toDouble()
            val scale = Math.sqrt(r(0, 0) * r(0, 0) + r(1, 0) * r(1, 0) + r(2, 0) * r(2, 0))
            if (scale < 1e-6) return null
            val yaw = atan2(r(0, 2), r(2, 2))
            val pitch = asin((-r(1, 2) / scale).coerceIn(-1.0, 1.0))
            val roll = atan2(r(1, 0), r(1, 1))
            return HeadPose(
                Math.toDegrees(yaw).toFloat(),
                Math.toDegrees(pitch).toFloat(),
                Math.toDegrees(roll).toFloat(),
            )
        }
    }
}

enum class FaceQuality { OK, NO_FACE, EYES_CLOSED, HEAD_TURNED }

/**
 * [gaze] is the iris offset from the middle of the eye, in eye widths, averaged over both eyes.
 * Positive x is towards the image's right and positive y is down.
 */
data class FaceFeatures(
    val gaze: GazeFeature,
    val openness: Float,
    val eyeDistance: Float,
    val faceCenter: Point,
)

object FeatureExtractor {
    const val LANDMARK_COUNT = 478

    // Corners are listed image-left first.
    private class Eye(val left: Int, val right: Int, val top: Int, val bottom: Int, val iris: Int)

    private val eyes = listOf(
        Eye(left = 33, right = 133, top = 159, bottom = 145, iris = 468),
        Eye(left = 362, right = 263, top = 386, bottom = 374, iris = 473),
    )

    /** Returns null if the landmarks are incomplete or degenerate. */
    fun extract(landmarks: List<Point>, imageWidth: Int, imageHeight: Int): FaceFeatures? {
        if (landmarks.size < LANDMARK_COUNT || imageWidth <= 0 || imageHeight <= 0) return null
        if (landmarks.any { !it.x.isFinite() || !it.y.isFinite() }) return null
        fun px(i: Int) = Point(landmarks[i].x * imageWidth, landmarks[i].y * imageHeight)

        var gazeX = 0f
        var gazeY = 0f
        var openness = 0f
        val centers = eyes.map { eye ->
            val a = px(eye.left)
            val b = px(eye.right)
            val dx = b.x - a.x
            val dy = b.y - a.y
            val width = hypot(dx, dy)
            if (width < 1f) return null
            val middle = Point((a.x + b.x) / 2, (a.y + b.y) / 2)
            val iris = px(eye.iris)
            val ox = iris.x - middle.x
            val oy = iris.y - middle.y
            // Projected on the corner line and its normal, so head roll does not leak in.
            gazeX += (ox * dx + oy * dy) / (width * width) / eyes.size
            gazeY += (oy * dx - ox * dy) / (width * width) / eyes.size
            val top = px(eye.top)
            val bottom = px(eye.bottom)
            openness += hypot(top.x - bottom.x, top.y - bottom.y) / width / eyes.size
            middle
        }
        val eyeDistance = hypot(centers[1].x - centers[0].x, centers[1].y - centers[0].y) / imageWidth
        val faceCenter = Point(
            landmarks.map { it.x }.average().toFloat(),
            landmarks.map { it.y }.average().toFloat(),
        )
        return FaceFeatures(GazeFeature(gazeX, gazeY), openness, eyeDistance, faceCenter)
    }

    /** Thresholds are starting guesses and have not been measured. */
    fun quality(features: FaceFeatures?, pose: HeadPose?): FaceQuality = when {
        features == null -> FaceQuality.NO_FACE
        features.openness < 0.12f -> FaceQuality.EYES_CLOSED
        pose != null && (Math.abs(pose.yaw) > 30f || Math.abs(pose.pitch) > 25f) -> FaceQuality.HEAD_TURNED
        else -> FaceQuality.OK
    }
}
