package io.github.infinity6901.iris

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import io.github.infinity6901.iris.core.ActionTarget
import io.github.infinity6901.iris.core.Direction
import io.github.infinity6901.iris.core.DirectionalUi
import io.github.infinity6901.iris.core.TrackingSnapshot
import io.github.infinity6901.iris.core.TrackingState

/** Status that lets touches through, plus a Stop button. Shown only while controlling apps. */
class ControlOverlay(private val context: Context, private val onStop: () -> Unit) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val label = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 16f
    }
    private val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
    private val status = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.argb(190, 20, 20, 30))
        setPadding(24, 12, 24, 12)
        addView(label)
        addView(bar, LinearLayout.LayoutParams(260, LinearLayout.LayoutParams.WRAP_CONTENT))
    }
    private val stop = Button(context).apply {
        setText(R.string.stop)
        setOnClickListener { onStop() }
    }
    private var shown = false

    fun render(snapshot: TrackingSnapshot, ui: DirectionalUi) {
        val visible = snapshot.target == ActionTarget.SYSTEM &&
            snapshot.state != TrackingState.STOPPED && snapshot.state != TrackingState.STOPPING
        if (!visible) {
            remove()
            return
        }
        if (!shown) {
            windows.addView(status, params(Gravity.TOP or Gravity.START, touchable = false))
            windows.addView(stop, params(Gravity.TOP or Gravity.END, touchable = true))
            shown = true
        }
        val arrow = when (ui.direction) {
            Direction.UP -> "▲"
            Direction.DOWN -> "▼"
            else -> ""
        }
        label.text = when (snapshot.state) {
            TrackingState.TRACKING -> if (ui.autoScrolling) {
                context.getString(R.string.overlay_scrolling)
            } else {
                context.getString(R.string.overlay_active, arrow)
            }
            TrackingState.PAUSED_USER, TrackingState.PAUSED_CONFIDENCE ->
                context.getString(R.string.overlay_paused, arrow)
            TrackingState.STARTING -> context.getString(R.string.overlay_starting)
            else -> context.getString(R.string.overlay_open_iris)
        }
        bar.progress = if (arrow.isEmpty()) 0 else (ui.dwell * 100).toInt()
        // The camera stops if the screen times out while someone is reading.
        status.keepScreenOn = snapshot.state == TrackingState.TRACKING ||
            snapshot.state == TrackingState.PAUSED_USER || snapshot.state == TrackingState.PAUSED_CONFIDENCE
    }

    fun remove() {
        if (!shown) return
        shown = false
        listOf<View>(status, stop).forEach(windows::removeView)
    }

    private fun params(corner: Int, touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = corner }
    }
}
