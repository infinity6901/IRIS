package io.github.infinity6901.iris

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import android.view.Surface
import android.view.accessibility.AccessibilityEvent
import io.github.infinity6901.iris.core.Swipe
import io.github.infinity6901.iris.core.TrackingEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Performs swipes and shows the overlay. It requests no screen content and ignores events.
 * The tracking controller decides whether anything may be dispatched.
 */
class IrisAccessibilityService : AccessibilityService() {
    private val app get() = application as IrisApplication
    private var scope: CoroutineScope? = null
    private var overlay: ControlOverlay? = null
    private var rotation = Surface.ROTATION_0

    private val displays by lazy { getSystemService(DisplayManager::class.java) }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit

        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) return
            val now = displays.getDisplay(displayId)?.rotation ?: return
            // Refresh rate changes also land here; only rotation invalidates calibration.
            if (now == rotation) return
            rotation = now
            app.controller.submit(TrackingEvent.DisplayChanged(calibrationStillMatches = now == Surface.ROTATION_0))
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        rotation = displays.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        displays.registerDisplayListener(displayListener, null)
        val view = ControlOverlay(this) { app.controller.submit(TrackingEvent.UserStop) }
        overlay = view
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also {
            it.launch {
                combine(app.controller.snapshot, app.directional.ui, ::Pair)
                    .collect { (snapshot, ui) -> view.render(snapshot, ui) }
            }
        }
        app.accessibility = this
        app.controller.submit(TrackingEvent.AccessibilityConnected)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        if (app.accessibility !== this) return
        app.accessibility = null
        app.controller.submit(TrackingEvent.AccessibilityDisconnected)
        displays.unregisterDisplayListener(displayListener)
        scope?.cancel()
        scope = null
        overlay?.remove()
        overlay = null
    }

    @Suppress("DEPRECATION")
    fun screenSize(): Pair<Int, Int> {
        val metrics = DisplayMetrics()
        displays.getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(metrics)
        return metrics.widthPixels to metrics.heightPixels
    }

    /** Returns false if Android refused the gesture. [onDone] runs once either way it ends. */
    fun perform(swipe: Swipe, onDone: (completed: Boolean) -> Unit): Boolean {
        val path = Path().apply {
            moveTo(swipe.fromX, swipe.fromY)
            lineTo(swipe.toX, swipe.toY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, SWIPE_MS))
            .build()
        val callback = object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = onDone(true)
            override fun onCancelled(gestureDescription: GestureDescription?) = onDone(false)
        }
        return dispatchGesture(gesture, callback, null)
    }

    private companion object {
        const val SWIPE_MS = 300L
    }
}
