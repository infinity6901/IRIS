package io.github.infinity6901.iris.core

enum class CameraFault { NONE, RECOVERABLE, CRITICAL }

/** Turns camera open/error reports into events, emitting only on change. */
class CameraSignals {
    private var last: TrackingEvent? = null
    private var hasOpened = false

    fun onState(open: Boolean, fault: CameraFault): TrackingEvent? {
        val event = when {
            fault == CameraFault.CRITICAL -> TrackingEvent.CameraFailure
            open -> TrackingEvent.CameraAvailable
            // Not open yet and no error is the normal startup sequence.
            hasOpened || fault == CameraFault.RECOVERABLE ->
                TrackingEvent.CameraPreempted(serviceRetained = true)
            else -> null
        }
        if (open) hasOpened = true
        if (event == null || event == last) return null
        last = event
        return event
    }
}
