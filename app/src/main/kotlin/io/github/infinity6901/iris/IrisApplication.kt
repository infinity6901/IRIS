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
import io.github.infinity6901.iris.core.Swipe
import io.github.infinity6901.iris.core.Observation
import io.github.infinity6901.iris.core.TrackingEvent
import io.github.infinity6901.iris.core.TrackingSessionController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class IrisApplication : Application() {
    val controller by lazy { TrackingSessionController(ServiceCameraHost(this)) }

    val directional by lazy {
        DirectionalSession(controller, resources.getStringArray(R.array.reading_pages).size, ::actOnOtherApp)
    }

    /** Set while the accessibility service is connected. */
    var accessibility: IrisAccessibilityService? = null
    var profile = Profile.READING
    private val gate = DispatchGate()

    private fun actOnOtherApp(direction: Direction, epoch: Long, gazeTimeMs: Long) {
        val service = accessibility ?: return
        val (width, height) = service.screenSize()
        val swipe = Swipe.plan(direction, profile, width, height) ?: return
        if (!gate.tryAcquire(controller.snapshot.value, epoch, gazeTimeMs, SystemClock.uptimeMillis())) return
        if (!service.perform(swipe) { gate.release() }) gate.release()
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
