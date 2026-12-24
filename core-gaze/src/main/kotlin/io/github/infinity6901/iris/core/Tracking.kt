package io.github.infinity6901.iris.core

enum class ActionTarget { IN_APP, SYSTEM }

enum class TrackingState {
    STOPPED, STARTING, CALIBRATING, TRACKING, PAUSED_USER, PAUSED_CONFIDENCE,
    PAUSED_CAMERA_UNAVAILABLE, PAUSED_LOCKED, RESUME_REQUIRED, STOPPING,
}

sealed interface TrackingEvent {
    data class UserStart(val target: ActionTarget, val permissionGranted: Boolean, val calibrated: Boolean) : TrackingEvent
    data object UserPause : TrackingEvent
    data class UserResume(val fromVisibleActivity: Boolean) : TrackingEvent
    data object UserStop : TrackingEvent
    data class GazeResumeHeld(val epoch: Long) : TrackingEvent
    data object AccessibilityConnected : TrackingEvent
    data object AccessibilityDisconnected : TrackingEvent
    data object CameraAvailable : TrackingEvent
    data class CameraPreempted(val serviceRetained: Boolean) : TrackingEvent
    data object CameraClosed : TrackingEvent
    data object CameraFailure : TrackingEvent
    data object StartFailed : TrackingEvent
    data object PermissionRevoked : TrackingEvent
    data object ScreenLocked : TrackingEvent
    data object Unlocked : TrackingEvent
    data class DisplayChanged(val calibrationStillMatches: Boolean) : TrackingEvent
    data object FaceLost : TrackingEvent
    data object ConfidenceLow : TrackingEvent
    data object CalibrationDrift : TrackingEvent
    data class StableTracking(val epoch: Long) : TrackingEvent
    data class CalibrationRequested(val fromVisibleActivity: Boolean) : TrackingEvent
    data object CalibrationSucceeded : TrackingEvent
    data object CalibrationCancelled : TrackingEvent
    data object CalibrationInvalid : TrackingEvent
    data object ProcessShutdown : TrackingEvent
}

data class TrackingSnapshot(
    val state: TrackingState = TrackingState.STOPPED,
    val epoch: Long = 0,
    val target: ActionTarget = ActionTarget.IN_APP,
    val cameraValid: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val calibrated: Boolean = false,
    val stable: Boolean = false,
) {
    val accessibilitySatisfied: Boolean
        get() = target == ActionTarget.IN_APP || accessibilityConnected

    val ready: Boolean
        get() = stable && calibrated && cameraValid && accessibilitySatisfied
}
