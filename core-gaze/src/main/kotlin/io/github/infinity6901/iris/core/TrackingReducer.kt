package io.github.infinity6901.iris.core

import io.github.infinity6901.iris.core.TrackingEvent as Event
import io.github.infinity6901.iris.core.TrackingState as State

/** Pure implementation of docs/IRIS_v1.3_Amendment.md, sections 4 to 7. */
object TrackingReducer {
    fun reduce(old: TrackingSnapshot, event: Event): TrackingSnapshot {
        val flagged = updateFlags(old, event)
        val next = flagged.copy(state = nextState(flagged, event))
        val invalidated = next.state != old.state ||
            next.cameraValid != old.cameraValid ||
            next.accessibilityConnected != old.accessibilityConnected ||
            event is Event.DisplayChanged
        return if (invalidated) next.copy(epoch = old.epoch + 1, stable = false) else next
    }

    private fun updateFlags(s: TrackingSnapshot, e: Event): TrackingSnapshot = when (e) {
        is Event.UserStart ->
            if (s.state == State.STOPPED) s.copy(target = e.target, calibrated = e.calibrated) else s
        Event.AccessibilityConnected -> s.copy(accessibilityConnected = true)
        Event.AccessibilityDisconnected -> s.copy(accessibilityConnected = false)
        Event.CameraAvailable -> s.copy(cameraValid = true)
        is Event.CameraPreempted, Event.CameraClosed, Event.CameraFailure,
        Event.PermissionRevoked, Event.ScreenLocked, Event.ProcessShutdown,
        -> s.copy(cameraValid = false)
        is Event.StableTracking -> if (e.epoch == s.epoch) s.copy(stable = true) else s
        Event.FaceLost, Event.ConfidenceLow, Event.CalibrationDrift -> s.copy(stable = false)
        is Event.DisplayChanged -> s.copy(calibrated = s.calibrated && e.calibrationStillMatches)
        Event.CalibrationSucceeded ->
            if (s.state == State.CALIBRATING) s.copy(calibrated = true) else s
        Event.CalibrationInvalid -> s.copy(calibrated = false)
        else -> s
    }

    private fun nextState(s: TrackingSnapshot, e: Event): State {
        val state = s.state
        if (e == Event.ProcessShutdown) return State.STOPPED
        if (state == State.STOPPING) return if (e == Event.CameraClosed) State.STOPPED else state
        if (state == State.STOPPED) return fromStopped(s, e)

        val stops = e == Event.UserStop || e == Event.PermissionRevoked || e == Event.CameraFailure ||
            (e == Event.AccessibilityDisconnected && s.target == ActionTarget.SYSTEM)
        if (stops) return State.STOPPING
        if (e == Event.ScreenLocked) return State.PAUSED_LOCKED

        return when (state) {
            State.STARTING -> fromStarting(s, e)
            State.CALIBRATING -> fromCalibrating(s, e)
            State.TRACKING, State.PAUSED_USER, State.PAUSED_CONFIDENCE -> fromActive(s, e)
            State.PAUSED_CAMERA_UNAVAILABLE -> when (e) {
                Event.CameraAvailable -> State.PAUSED_CONFIDENCE
                Event.CameraClosed -> State.RESUME_REQUIRED
                else -> state
            }
            State.PAUSED_LOCKED -> if (e == Event.Unlocked) State.RESUME_REQUIRED else state
            State.RESUME_REQUIRED -> fromResumeRequired(s, e)
            State.STOPPED, State.STOPPING -> state
        }
    }

    private fun fromStopped(s: TrackingSnapshot, e: Event): State =
        if (e is Event.UserStart && e.permissionGranted &&
            (e.target == ActionTarget.IN_APP || s.accessibilityConnected)
        ) {
            State.STARTING
        } else {
            State.STOPPED
        }

    private fun fromStarting(s: TrackingSnapshot, e: Event): State = when (e) {
        Event.CameraAvailable -> if (s.calibrated) s.state else State.CALIBRATING
        is Event.StableTracking -> if (s.ready) State.TRACKING else s.state
        Event.StartFailed -> State.STOPPING
        is Event.CameraPreempted, Event.CameraClosed, is Event.DisplayChanged -> State.RESUME_REQUIRED
        else -> s.state
    }

    private fun fromCalibrating(s: TrackingSnapshot, e: Event): State = when (e) {
        Event.CalibrationSucceeded -> State.PAUSED_USER
        Event.CalibrationCancelled, is Event.DisplayChanged, Event.UserPause,
        is Event.CameraPreempted, Event.CameraClosed,
        -> State.RESUME_REQUIRED
        else -> s.state
    }

    private fun fromActive(s: TrackingSnapshot, e: Event): State {
        val state = s.state
        val paused = state != State.TRACKING
        return when (e) {
            Event.UserPause -> if (paused) state else State.PAUSED_USER
            Event.FaceLost, Event.ConfidenceLow, Event.CalibrationDrift ->
                if (paused) state else State.PAUSED_CONFIDENCE
            is Event.UserResume -> if (paused && s.ready) State.TRACKING else state
            is Event.GazeResumeHeld ->
                if (paused && s.ready && e.epoch == s.epoch) State.TRACKING else state
            is Event.CameraPreempted ->
                if (e.serviceRetained) State.PAUSED_CAMERA_UNAVAILABLE else State.RESUME_REQUIRED
            Event.CameraClosed -> State.RESUME_REQUIRED
            is Event.DisplayChanged ->
                if (s.calibrated) State.PAUSED_CONFIDENCE else State.RESUME_REQUIRED
            Event.CalibrationInvalid -> State.RESUME_REQUIRED
            is Event.CalibrationRequested -> if (s.cameraValid) State.CALIBRATING else state
            else -> state
        }
    }

    private fun fromResumeRequired(s: TrackingSnapshot, e: Event): State = when (e) {
        is Event.UserResume -> when {
            s.cameraValid -> if (s.calibrated) State.PAUSED_CONFIDENCE else s.state
            e.fromVisibleActivity && s.accessibilitySatisfied -> State.STARTING
            else -> s.state
        }
        is Event.CalibrationRequested -> when {
            s.cameraValid -> State.CALIBRATING
            e.fromVisibleActivity && s.accessibilitySatisfied -> State.STARTING
            else -> s.state
        }
        else -> s.state
    }
}
