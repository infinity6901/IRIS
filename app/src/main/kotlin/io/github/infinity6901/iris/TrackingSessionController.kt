package io.github.infinity6901.iris

import io.github.infinity6901.iris.core.TrackingEvent
import io.github.infinity6901.iris.core.TrackingReducer
import io.github.infinity6901.iris.core.TrackingSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The only owner of tracking state. One instance per process. */
class TrackingSessionController {
    private val mutableSnapshot = MutableStateFlow(TrackingSnapshot())
    val snapshot: StateFlow<TrackingSnapshot> = mutableSnapshot.asStateFlow()

    @Synchronized
    fun submit(event: TrackingEvent) {
        mutableSnapshot.value = TrackingReducer.reduce(mutableSnapshot.value, event)
    }
}
