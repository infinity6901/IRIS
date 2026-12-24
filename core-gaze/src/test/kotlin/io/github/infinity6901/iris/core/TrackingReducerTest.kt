package io.github.infinity6901.iris.core

import io.github.infinity6901.iris.core.TrackingEvent as E
import io.github.infinity6901.iris.core.TrackingState as S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TrackingReducerTest {
    private val epoch = 7L

    private fun snapshot(state: S, target: ActionTarget) = TrackingSnapshot(
        state = state,
        epoch = epoch,
        target = target,
        cameraValid = state !in setOf(S.STOPPED, S.PAUSED_LOCKED, S.PAUSED_CAMERA_UNAVAILABLE, S.RESUME_REQUIRED),
        accessibilityConnected = true,
        calibrated = true,
        stable = true,
    )

    private fun events(target: ActionTarget) = listOf(
        E.UserStart(target, permissionGranted = true, calibrated = true),
        E.UserPause, E.UserResume(true), E.UserStop, E.GazeResumeHeld(epoch),
        E.AccessibilityConnected, E.AccessibilityDisconnected,
        E.CameraAvailable, E.CameraPreempted(true), E.CameraPreempted(false),
        E.CameraClosed, E.CameraFailure, E.StartFailed, E.PermissionRevoked,
        E.ScreenLocked, E.Unlocked, E.DisplayChanged(true), E.DisplayChanged(false),
        E.FaceLost, E.ConfidenceLow, E.CalibrationDrift, E.StableTracking(epoch),
        E.CalibrationRequested(true), E.CalibrationSucceeded, E.CalibrationCancelled,
        E.CalibrationInvalid, E.ProcessShutdown,
    )

    /** Every pair that is allowed to change state. All other pairs must not. */
    private fun expected(state: S, e: E, target: ActionTarget): S {
        if (e == E.ProcessShutdown) return S.STOPPED
        if (state == S.STOPPED) return if (e is E.UserStart) S.STARTING else state
        if (state == S.STOPPING) return if (e == E.CameraClosed) S.STOPPED else state
        if (e == E.UserStop || e == E.PermissionRevoked || e == E.CameraFailure) return S.STOPPING
        if (e == E.AccessibilityDisconnected && target == ActionTarget.SYSTEM) return S.STOPPING
        if (e == E.ScreenLocked) return S.PAUSED_LOCKED

        val active: Map<E, S> = mapOf(
            E.CameraPreempted(true) to S.PAUSED_CAMERA_UNAVAILABLE,
            E.CameraPreempted(false) to S.RESUME_REQUIRED,
            E.CameraClosed to S.RESUME_REQUIRED,
            E.DisplayChanged(true) to S.PAUSED_CONFIDENCE,
            E.DisplayChanged(false) to S.RESUME_REQUIRED,
            E.CalibrationInvalid to S.RESUME_REQUIRED,
            E.CalibrationRequested(true) to S.CALIBRATING,
        )
        val resume: Map<E, S> = mapOf(E.UserResume(true) to S.TRACKING, E.GazeResumeHeld(epoch) to S.TRACKING)
        val table: Map<E, S> = when (state) {
            S.STARTING -> mapOf(
                E.StableTracking(epoch) to S.TRACKING,
                E.StartFailed to S.STOPPING,
                E.CameraPreempted(true) to S.RESUME_REQUIRED,
                E.CameraPreempted(false) to S.RESUME_REQUIRED,
                E.CameraClosed to S.RESUME_REQUIRED,
                E.DisplayChanged(true) to S.RESUME_REQUIRED,
                E.DisplayChanged(false) to S.RESUME_REQUIRED,
            )
            S.CALIBRATING -> mapOf(
                E.CalibrationSucceeded to S.PAUSED_USER,
                E.CalibrationCancelled to S.RESUME_REQUIRED,
                E.UserPause to S.RESUME_REQUIRED,
                E.CameraPreempted(true) to S.RESUME_REQUIRED,
                E.CameraPreempted(false) to S.RESUME_REQUIRED,
                E.CameraClosed to S.RESUME_REQUIRED,
                E.DisplayChanged(true) to S.RESUME_REQUIRED,
                E.DisplayChanged(false) to S.RESUME_REQUIRED,
            )
            S.TRACKING -> active + mapOf(
                E.UserPause to S.PAUSED_USER,
                E.FaceLost to S.PAUSED_CONFIDENCE,
                E.ConfidenceLow to S.PAUSED_CONFIDENCE,
                E.CalibrationDrift to S.PAUSED_CONFIDENCE,
            )
            S.PAUSED_USER, S.PAUSED_CONFIDENCE -> active + resume
            S.PAUSED_CAMERA_UNAVAILABLE -> mapOf(
                E.CameraAvailable to S.PAUSED_CONFIDENCE,
                E.CameraClosed to S.RESUME_REQUIRED,
            )
            S.PAUSED_LOCKED -> mapOf(E.Unlocked to S.RESUME_REQUIRED)
            S.RESUME_REQUIRED -> mapOf(
                E.UserResume(true) to S.STARTING,
                E.CalibrationRequested(true) to S.STARTING,
            )
            S.STOPPED, S.STOPPING -> emptyMap()
        }
        return table[e] ?: state
    }

    @Test
    fun everyStateAndEventPairMatchesTheTable() {
        for (target in ActionTarget.entries) {
            for (state in S.entries) {
                for (event in events(target)) {
                    assertEquals(
                        "$target $state $event",
                        expected(state, event, target),
                        TrackingReducer.reduce(snapshot(state, target), event).state,
                    )
                }
            }
        }
    }

    @Test
    fun staleEpochCannotStartOrResume() {
        val paused = snapshot(S.PAUSED_USER, ActionTarget.IN_APP)
        assertEquals(S.PAUSED_USER, TrackingReducer.reduce(paused, E.GazeResumeHeld(epoch - 1)).state)
        val unstable = paused.copy(stable = false)
        assertEquals(false, TrackingReducer.reduce(unstable, E.StableTracking(epoch - 1)).stable)
    }

    @Test
    fun cancelledCalibrationCanBeLeftWithoutStopping() {
        var s = snapshot(S.CALIBRATING, ActionTarget.IN_APP)
        s = TrackingReducer.reduce(s, E.CalibrationCancelled)
        s = TrackingReducer.reduce(s, E.UserResume(true))
        assertEquals(S.PAUSED_CONFIDENCE, s.state)
    }

    @Test
    fun randomSequencesKeepSafetyInvariants() {
        val random = Random(1234)
        var reachedTracking = 0
        repeat(5_000) {
            var s = TrackingSnapshot()
            val target = ActionTarget.entries.random(random)
            repeat(200) {
                val e = when (val picked = events(target).random(random)) {
                    is E.StableTracking -> E.StableTracking(s.epoch - random.nextInt(2))
                    is E.GazeResumeHeld -> E.GazeResumeHeld(s.epoch - random.nextInt(2))
                    else -> picked
                }
                val next = TrackingReducer.reduce(s, e)
                assertTrue(next.epoch >= s.epoch)
                if (next.state != s.state) assertTrue(next.epoch > s.epoch)
                if (next.state == S.TRACKING) {
                    reachedTracking++
                    assertTrue("$s $e", next.cameraValid && next.calibrated && next.accessibilitySatisfied)
                }
                s = next
            }
        }
        assertTrue("sequences never reached TRACKING", reachedTracking > 0)
    }
}
