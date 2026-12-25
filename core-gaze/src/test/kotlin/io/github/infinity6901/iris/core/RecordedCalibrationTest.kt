package io.github.infinity6901.iris.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Averages per dot from a real eye calibration (OnePlus Nord 3, 2026-12-25). The method was
 * adjusted using this run, so passing here is not evidence that it works on new runs.
 */
class RecordedCalibrationTest {
    // iris x, iris y, blendshape x, blendshape y, yaw, pitch
    private val rows = """
        -0.001 -0.065 0.062 -0.023 0.032 5.833
        -0.007 -0.075 0.001 -0.083 0.748 5.521
        0.008 -0.037 0.092 0.187 0.728 5.162
        0.011 -0.058 0.087 0.014 1.554 5.907
        -0.027 -0.068 -0.062 -0.034 1.147 6.190
        -0.010 -0.063 0.014 -0.029 1.103 6.711
        -0.016 -0.078 -0.034 -0.144 1.282 7.044
        0.005 -0.037 0.060 0.188 1.259 6.027
        0.016 -0.055 0.092 0.040 2.118 6.138
        -0.025 -0.060 -0.064 0.019 1.580 6.149
    """.trimIndent().lines().map { line -> line.trim().split(" ").map(String::toFloat) }

    @Test
    fun recordedEyeRunCalibratesFromIris() {
        val collector = CalibrationCollector(ControlMode.EYES)
        var time = 0L
        while (!collector.done) {
            val r = rows[collector.step]
            time += 33
            collector.add(
                Observation(
                    FaceQuality.OK, GazeFeature(r[0], r[1]), GazeFeature(r[2], r[3]),
                    HeadPose(r[4], r[5], 0f), 0.15f, 0.36f, time,
                ),
            )
        }
        val result = collector.result()
        assertEquals(Signal.IRIS, result.signal)
        val iris = result.reports.first { it.signal == Signal.IRIS }
        assertEquals(1f, iris.centerAccuracy, 0f)
        assertTrue(iris.directions.all { it.accuracy == 1f })
    }
}
