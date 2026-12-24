package io.github.infinity6901.iris.core

/** Allows one gesture in flight, and only for fresh gaze from the current epoch. */
class DispatchGate(private val maxGazeAgeMs: Long = 200) {
    private var inFlight = false

    @Synchronized
    fun tryAcquire(snapshot: TrackingSnapshot, epoch: Long, gazeTimeMs: Long, nowMs: Long): Boolean {
        val allowed = !inFlight &&
            snapshot.state == TrackingState.TRACKING &&
            snapshot.cameraValid &&
            snapshot.accessibilitySatisfied &&
            snapshot.epoch == epoch &&
            nowMs - gazeTimeMs in 0..maxGazeAgeMs
        if (allowed) inFlight = true
        return allowed
    }

    /** Call on completion or cancellation, including callbacks from old epochs. */
    @Synchronized
    fun release() {
        inFlight = false
    }
}
