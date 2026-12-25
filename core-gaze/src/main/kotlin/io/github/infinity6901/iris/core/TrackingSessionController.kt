package io.github.infinity6901.iris.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Starts and stops the camera. Each call carries the id of one camera session. */
interface CameraHost {
    /** May throw if the platform refuses to start. */
    fun start(session: Long)

    /** Must end with [TrackingSessionController.onCameraClosed], even if the camera never opened. */
    fun stop(session: Long)
}

/**
 * The only owner of tracking state. It decides when the camera runs and ignores reports
 * from camera sessions that are no longer current.
 */
class TrackingSessionController(private val camera: CameraHost) {
    private val mutableSnapshot = MutableStateFlow(TrackingSnapshot())
    val snapshot: StateFlow<TrackingSnapshot> = mutableSnapshot.asStateFlow()

    private var lastSession = 0L
    private var live: Long? = null
    private val closing = mutableSetOf<Long>()

    @Synchronized
    fun submit(event: TrackingEvent) {
        mutableSnapshot.value = TrackingReducer.reduce(mutableSnapshot.value, event)
        applyEffects()
    }

    /** A report from a running camera session. Dropped if that session was retired. */
    @Synchronized
    fun onCameraEvent(session: Long, event: TrackingEvent) {
        if (session == live) submit(event)
    }

    @Synchronized
    fun onCameraClosed(session: Long) {
        val wasLive = session == live
        if (wasLive) live = null
        val wasClosing = closing.remove(session)
        // A late close from an old session must not disturb a newer one.
        if (wasLive || (wasClosing && live == null && closing.isEmpty())) {
            submit(TrackingEvent.CameraClosed)
        }
    }

    private fun applyEffects() {
        val state = mutableSnapshot.value.state
        val current = live
        if (state in CAMERA_STATES) {
            if (current == null) startCamera()
        } else if (current != null) {
            live = null
            closing += current
            camera.stop(current)
        } else if (state == TrackingState.STOPPING && closing.isEmpty()) {
            submit(TrackingEvent.CameraClosed)
        }
    }

    private fun startCamera() {
        val session = ++lastSession
        live = session
        try {
            camera.start(session)
        } catch (_: RuntimeException) {
            live = null
            submit(TrackingEvent.StartFailed)
        }
    }

    private companion object {
        val CAMERA_STATES = setOf(
            TrackingState.STARTING,
            TrackingState.CALIBRATING,
            TrackingState.TRACKING,
            TrackingState.PAUSED_USER,
            TrackingState.PAUSED_CONFIDENCE,
            TrackingState.PAUSED_CAMERA_UNAVAILABLE,
        )
    }
}
