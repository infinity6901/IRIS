package io.github.infinity6901.iris

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.infinity6901.iris.core.CalibrationResult
import io.github.infinity6901.iris.core.Direction
import io.github.infinity6901.iris.core.DirectionalUi
import io.github.infinity6901.iris.core.TrackingState
import kotlin.math.roundToInt

/** Full-screen targets. The dot sits at the centre or near one edge. */
@Composable
fun CalibrationTargets(ui: DirectionalUi, onCancel: () -> Unit) {
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
        val at = when (ui.target) {
            null -> Alignment.Center
            Direction.UP -> Alignment.TopCenter
            Direction.DOWN -> Alignment.BottomCenter
            Direction.LEFT -> Alignment.CenterStart
            Direction.RIGHT -> Alignment.CenterEnd
        }
        Box(Modifier.align(at).size(64.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(progress = { ui.progress }, modifier = Modifier.fillMaxSize())
            // Hollow while you move to the dot, solid while it is being recorded.
            val color = MaterialTheme.colorScheme.error
            val dot = Modifier.size(24.dp)
            Box(if (ui.recording) dot.background(color, CircleShape) else dot.border(3.dp, color, CircleShape))
        }
        TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.BottomStart)) {
            Text(stringResource(R.string.cancel))
        }
    }
}

@Composable
fun CalibrationReport(result: CalibrationResult) {
    val context = LocalContext.current
    Button(onClick = {
        context.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("IRIS calibration", result.numbers))
    }) { Text(stringResource(R.string.copy_numbers)) }
    Text(
        result.signal?.let { stringResource(R.string.calibration_ok, it.name) }
            ?: stringResource(R.string.calibration_weak),
        style = MaterialTheme.typography.titleMedium,
    )
    result.reports.forEach { report ->
        Text(stringResource(R.string.report_signal, report.signal.name, percent(report.centerAccuracy)))
        report.directions.forEach {
            Text(
                stringResource(
                    R.string.report_line,
                    it.direction.name,
                    percent(it.accuracy),
                    it.moveX,
                    it.moveY,
                ),
            )
        }
    }
}

private fun percent(share: Float) = (share * 100).roundToInt()

/**
 * Full-screen page turning by gaze. The arrows sit at the screen edges, where calibration put
 * its targets, and the text stays in the middle, away from both.
 */
@Composable
fun Reader(ui: DirectionalUi, state: TrackingState, controls: @Composable () -> Unit) {
    val pages = stringArrayResource(R.array.reading_pages)
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.look_up_back))
        LookProgress(ui, Direction.UP)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { controls() }
        Text(stringResource(R.string.status_label, state.name))
        Spacer(Modifier.weight(1f))
        Text(pages[ui.page], style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.weight(1f))
        Text(stringResource(R.string.reader_status, ui.page + 1, pages.size, ui.pageTurns, ui.direction?.name ?: "-"))
        LookProgress(ui, Direction.DOWN)
        Text(stringResource(R.string.look_down_next))
    }
}

/** Fills while a look towards [direction] is being held. */
@Composable
private fun LookProgress(ui: DirectionalUi, direction: Direction) {
    LinearProgressIndicator(progress = { if (ui.direction == direction) ui.dwell else 0f })
}
