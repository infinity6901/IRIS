package io.github.infinity6901.iris.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    private val tracking = TrackingSnapshot(
        state = TrackingState.TRACKING, epoch = 3, cameraValid = true, calibrated = true,
    )

    @Test
    fun gateAllowsOneFreshCurrentGesture() {
        val gate = DispatchGate()
        assertFalse(gate.tryAcquire(tracking, 2, 1_000, 1_000))
        assertFalse(gate.tryAcquire(tracking, 3, 1_000, 1_201))
        assertFalse(gate.tryAcquire(tracking, 3, 1_001, 1_000))
        assertFalse(gate.tryAcquire(tracking.copy(state = TrackingState.PAUSED_USER), 3, 1_000, 1_000))
        assertFalse(gate.tryAcquire(tracking.copy(target = ActionTarget.SYSTEM), 3, 1_000, 1_000))
        assertTrue(gate.tryAcquire(tracking, 3, 1_000, 1_100))
        assertFalse(gate.tryAcquire(tracking, 3, 1_100, 1_100))
        gate.release()
        assertTrue(gate.tryAcquire(tracking, 3, 1_100, 1_100))
    }

    private fun calibration() = DirectionalCalibration.fit(
        center = listOf(GazeFeature(0f, 0f)),
        targets = mapOf(
            Direction.UP to listOf(GazeFeature(0f, -1f)),
            Direction.DOWN to listOf(GazeFeature(0f, 1f)),
            Direction.LEFT to listOf(GazeFeature(-1f, 0f)),
            Direction.RIGHT to listOf(GazeFeature(1f, 0f)),
        ),
    )!!

    @Test
    fun classifierHasHysteresis() {
        val c = calibration()
        assertNull(c.classify(GazeFeature(0.5f, 0f)))
        assertEquals(Direction.RIGHT, c.classify(GazeFeature(0.7f, 0f)))
        assertEquals(Direction.RIGHT, c.classify(GazeFeature(0.5f, 0f), active = Direction.RIGHT))
        assertNull(c.classify(GazeFeature(0.3f, 0f), active = Direction.RIGHT))
        assertNull(c.classify(GazeFeature(Float.NaN, 0f)))
    }

    @Test
    fun calibrationRejectsBadInput() {
        val same = Direction.entries.associateWith { listOf(GazeFeature(0f, 0f)) }
        assertNull(DirectionalCalibration.fit(listOf(GazeFeature(0f, 0f)), same))
        assertNull(DirectionalCalibration.fit(emptyList(), same))
        assertNull(DirectionalCalibration.fit(listOf(GazeFeature(0f, 0f)), emptyMap()))
    }

    private fun DwellDetector.hold(d: Direction?, from: Long, to: Long): List<Direction> =
        (from..to step 100).mapNotNull { onSample(d, it) }

    @Test
    fun dwellFiresOnceUntilNeutral() {
        val dwell = DwellDetector()
        dwell.hold(null, 0, 100)
        assertEquals(listOf(Direction.DOWN), dwell.hold(Direction.DOWN, 200, 3_000))
        dwell.hold(null, 3_100, 3_300)
        assertEquals(listOf(Direction.DOWN), dwell.hold(Direction.DOWN, 3_400, 4_500))
    }

    @Test
    fun briefDropoutNeitherCancelsNorRearms() {
        val dwell = DwellDetector()
        dwell.hold(null, 0, 100)
        dwell.hold(Direction.DOWN, 200, 500)
        assertEquals(0.43f, dwell.progress(500), 0.01f)
        dwell.hold(null, 600, 600)
        assertEquals(listOf(Direction.DOWN), dwell.hold(Direction.DOWN, 700, 1_000))
        dwell.hold(null, 1_100, 1_100)
        assertTrue(dwell.hold(Direction.DOWN, 1_200, 4_000).isEmpty())
    }

    @Test
    fun dwellIgnoresRestingGazeGapsAndResets() {
        val dwell = DwellDetector()
        assertTrue(dwell.hold(Direction.UP, 0, 2_000).isEmpty())
        dwell.hold(null, 2_100, 2_100)
        dwell.hold(Direction.UP, 2_200, 2_500)
        assertTrue(dwell.hold(Direction.UP, 5_000, 7_000).isEmpty())
        dwell.hold(null, 7_100, 7_100)
        dwell.reset()
        assertTrue(dwell.hold(Direction.UP, 7_200, 9_000).isEmpty())
    }
}
