package io.github.infinity6901.iris.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class FeaturesTest {
    /** Two level eyes 40 px wide in a 400x400 image, with each iris offset from centre. */
    private fun face(irisX: Float, irisY: Float, lid: Float = 6f, roll: Double = 0.0): List<Point> {
        val pixels = MutableList(FeatureExtractor.LANDMARK_COUNT) { Point(200f, 200f) }
        fun eye(cx: Float, left: Int, right: Int, top: Int, bottom: Int, iris: Int) {
            pixels[left] = Point(cx - 20, 200f)
            pixels[right] = Point(cx + 20, 200f)
            pixels[top] = Point(cx, 200f - lid)
            pixels[bottom] = Point(cx, 200f + lid)
            pixels[iris] = Point(cx + irisX, 200f + irisY)
        }
        eye(150f, 33, 133, 159, 145, 468)
        eye(250f, 362, 263, 386, 374, 473)
        return pixels.map {
            val x = it.x - 200
            val y = it.y - 200
            Point(
                (200 + x * cos(roll) - y * sin(roll)).toFloat() / 400,
                (200 + x * sin(roll) + y * cos(roll)).toFloat() / 400,
            )
        }
    }

    @Test
    fun gazeIsMeasuredInEyeWidthsAndIgnoresRoll() {
        for (roll in listOf(0.0, 0.3, -0.3)) {
            val f = FeatureExtractor.extract(face(irisX = 4f, irisY = -2f, roll = roll), 400, 400)!!
            assertEquals(0.1f, f.gaze.x, 1e-4f)
            assertEquals(-0.05f, f.gaze.y, 1e-4f)
            assertEquals(0.25f, f.eyeDistance, 1e-4f)
            assertEquals(0.3f, f.openness, 1e-4f)
        }
    }

    @Test
    fun badInputGivesNoFeatures() {
        assertNull(FeatureExtractor.extract(emptyList(), 400, 400))
        assertNull(FeatureExtractor.extract(face(0f, 0f), 0, 400))
        assertNull(FeatureExtractor.extract(List(478) { Point(0.5f, 0.5f) }, 400, 400))
        assertNull(FeatureExtractor.extract(List(478) { Point(Float.NaN, 0f) }, 400, 400))
    }

    @Test
    fun qualityReportsTheFirstProblem() {
        val open = FeatureExtractor.extract(face(0f, 0f), 400, 400)
        val closed = FeatureExtractor.extract(face(0f, 0f, lid = 1f), 400, 400)
        assertEquals(FaceQuality.NO_FACE, FeatureExtractor.quality(null, null))
        assertEquals(FaceQuality.EYES_CLOSED, FeatureExtractor.quality(closed, null))
        assertEquals(FaceQuality.HEAD_TURNED, FeatureExtractor.quality(open, HeadPose(40f, 0f, 0f)))
        assertEquals(FaceQuality.OK, FeatureExtractor.quality(open, HeadPose(0f, 0f, 20f)))
    }

    @Test
    fun headPoseReadsColumnMajorMatrix() {
        val a = Math.toRadians(20.0)
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        // Rotation about the vertical axis, stored column by column.
        val yaw = floatArrayOf(c, 0f, -s, 0f, 0f, 1f, 0f, 0f, s, 0f, c, 0f, 0f, 0f, 0f, 1f)
        val pose = HeadPose.fromMatrix(yaw)!!
        assertEquals(20f, pose.yaw, 1e-3f)
        assertEquals(0f, pose.pitch, 1e-3f)
        assertEquals(0f, pose.roll, 1e-3f)
        assertNull(HeadPose.fromMatrix(FloatArray(9)))
        assertNull(HeadPose.fromMatrix(FloatArray(16)))
    }

    @Test
    fun rollingStatsUsesRecentResults() {
        val stats = RollingStats(capacity = 10)
        assertEquals(0f, stats.perSecond, 0f)
        for (i in 1..20) stats.add(timeMs = i * 100L, latencyMs = i.toLong())
        assertEquals(10f, stats.perSecond, 1e-4f)
        assertEquals(15L, stats.latency(50))
        assertEquals(20L, stats.latency(95))
    }
}
