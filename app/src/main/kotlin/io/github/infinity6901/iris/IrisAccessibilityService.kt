package io.github.infinity6901.iris

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import android.view.Surface
import android.view.accessibility.AccessibilityEvent
import io.github.infinity6901.iris.core.Scrolling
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
        app.gestureAbandoned()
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

    /**
     * Drags the finger slowly, then rests before lifting so the page does not coast. The drag
     * is sent in short parts and [keepGoing] is checked between them. [onDone] reports whether
     * the far end was reached.
     */
    fun drag(
        swipe: Swipe,
        durationMs: Long,
        keepGoing: () -> Boolean,
        onDone: (reachedEnd: Boolean) -> Unit,
    ): Boolean {
        val parts = Scrolling.segments(swipe, durationMs)
        val partMs = (durationMs / parts.size).coerceAtLeast(1)

        fun path(part: Swipe) = Path().apply {
            moveTo(part.fromX, part.fromY)
            lineTo(part.toX, part.toY)
        }

        fun send(
            stroke: GestureDescription.StrokeDescription,
            then: (GestureDescription.StrokeDescription) -> Unit,
        ): Boolean {
            val callback = object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) = then(stroke)
                override fun onCancelled(gestureDescription: GestureDescription?) = onDone(false)
            }
            return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), callback, null)
        }

        fun advance(done: Int, previous: GestureDescription.StrokeDescription) {
            if (done < parts.size && keepGoing()) {
                val next = previous.continueStroke(path(parts[done]), 0, partMs, true)
                if (!send(next) { advance(done + 1, it) }) onDone(false)
            } else {
                // Always lift, even when stopping, or the finger would stay down.
                val end = parts[done - 1]
                // A one-pixel sideways creep keeps touch events coming, so apps see the finger
                // as stopped vertically before it lifts.
                val rest = Path().apply {
                    moveTo(end.toX, end.toY)
                    lineTo(end.toX + 1, end.toY)
                }
                val lift = previous.continueStroke(rest, 0, REST_MS, false)
                if (!send(lift) { onDone(done == parts.size) }) onDone(false)
            }
        }

        val first = GestureDescription.StrokeDescription(path(parts.first()), 0, partMs, true)
        return send(first) { advance(1, it) }
    }

    private companion object {
        const val REST_MS = 200L
        const val SWIPE_MS = 300L
    }
}
