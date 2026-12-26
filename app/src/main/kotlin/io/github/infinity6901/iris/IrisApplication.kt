package io.github.infinity6901.iris

import android.app.Application
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.core.content.ContextCompat
import io.github.infinity6901.iris.core.Direction
import io.github.infinity6901.iris.core.DirectionalSession
import io.github.infinity6901.iris.core.DispatchGate
import io.github.infinity6901.iris.core.Profile
import io.github.infinity6901.iris.core.ScrollMode
import io.github.infinity6901.iris.core.Scrolling
import io.github.infinity6901.iris.core.Swipe
import io.github.infinity6901.iris.core.SystemAction
import io.github.infinity6901.iris.core.TrackingState
import io.github.infinity6901.iris.core.Observation
import io.github.infinity6901.iris.core.TrackingEvent
import io.github.infinity6901.iris.core.TrackingSessionController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class IrisApplication : Application() {
    private companion object {
        const val STEP_MS = 500L
        const val AUTO_TRAVEL = 0.45f
    }

    val controller by lazy { TrackingSessionController(ServiceCameraHost(this)) }

    val directional by lazy {
        DirectionalSession(controller, resources.getStringArray(R.array.reading_pages).size, ::actOnOtherApp)
    }

    /** Set while the accessibility service is connected. */
    var accessibility: IrisAccessibilityService? = null
    var profile = Profile.READING
    private val gate = DispatchGate()

    var scrollMode = ScrollMode.STEP

    /** Share of the screen height moved by one step. */
    var stepSize = 0.35f

    /** Screen heights per second while auto-scrolling. */
    var autoSpeed = 0.1f

    /** A disconnected service never reports how its last gesture ended. */
    fun gestureAbandoned() {
        gate.release()
        directional.stopAutoScroll()
    }

    private fun actOnOtherApp(action: SystemAction, epoch: Long, gazeTimeMs: Long) {
        val service = accessibility ?: return
        val (width, height) = service.screenSize()
        // Steady scrolling is only offered for the reading profile.
        if (!gate.tryAcquire(controller.snapshot.value, epoch, gazeTimeMs, SystemClock.uptimeMillis())) {
            if (action == SystemAction.StartAuto) directional.stopAutoScroll()
            return
        }
        val started = when (action) {
            SystemAction.StartAuto -> autoScroll(epoch, width, height)
            is SystemAction.Step -> step(service, action.direction, epoch, width, height)
        }
        if (!started) {
            gate.release()
            directional.stopAutoScroll()
        }
    }

    private fun mayContinue(epoch: Long): Boolean {
        val snapshot = controller.snapshot.value
        return snapshot.state == TrackingState.TRACKING && snapshot.epoch == epoch &&
            SystemClock.uptimeMillis() - directional.lastObservationMs <= 500
    }

    private fun step(
        service: IrisAccessibilityService,
        direction: Direction,
        epoch: Long,
        width: Int,
        height: Int,
    ): Boolean {
        val swipe = Swipe.plan(direction, profile, width, height) ?: return false
        // Page viewers need a flick. Scrolling needs a drag that does not coast.
        if (profile != Profile.READING) return service.perform(swipe) { gate.release() }
        val drag = Scrolling.step(direction == Direction.DOWN, stepSize, width, height)
        return service.drag(drag, STEP_MS, { mayContinue(epoch) }) { gate.release() }
    }

    /** Repeats a long slow drag until stopped. */
    private fun autoScroll(epoch: Long, width: Int, height: Int): Boolean {
        val service = accessibility ?: return false
        val drag = Scrolling.step(forward = true, AUTO_TRAVEL, width, height)
        val duration = (AUTO_TRAVEL / autoSpeed * 1_000).toLong()
        val keepGoing = { directional.ui.value.autoScrolling && mayContinue(epoch) }
        return service.drag(drag, duration, keepGoing) { reachedEnd ->
            // A touch on the screen cancels the gesture, which also ends scrolling.
            if (reachedEnd && keepGoing() && autoScroll(epoch, width, height)) return@drag
            gate.release()
            directional.stopAutoScroll()
        }
    }

    private val frameCount = MutableStateFlow(0L)
    val frames: StateFlow<Long> = frameCount.asStateFlow()

    fun countFrame() = frameCount.update { it + 1 }

    private val latestFace = MutableStateFlow<FaceSample?>(null)
    val face: StateFlow<FaceSample?> = latestFace.asStateFlow()

    fun showFace(sample: FaceSample?) {
        latestFace.value = sample
        sample?.let {
            directional.onObservation(
                Observation(
                    quality = it.quality,
                    gaze = it.features?.gaze,
                    look = it.look,
                    pose = it.pose,
                    eyeDistance = it.features?.eyeDistance ?: 0f,
                    openness = it.features?.openness ?: 0f,
                    timeMs = SystemClock.uptimeMillis(),
                ),
            )
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Registered for the whole process: unlock must be seen after the camera service has gone.
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
                when {
                    intent.action == Intent.ACTION_SCREEN_OFF -> controller.submit(TrackingEvent.ScreenLocked)
                    intent.action == Intent.ACTION_USER_PRESENT || !locked ->
                        controller.submit(TrackingEvent.Unlocked)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }
}
