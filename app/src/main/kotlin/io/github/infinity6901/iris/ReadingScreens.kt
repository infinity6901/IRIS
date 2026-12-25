package io.github.infinity6901.iris

import androidx.compose.foundation.background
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.infinity6901.iris.core.CalibrationResult
import io.github.infinity6901.iris.core.Direction
import io.github.infinity6901.iris.core.DirectionalUi
import io.github.infinity6901.iris.core.TrackingState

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
            Box(Modifier.size(20.dp).background(MaterialTheme.colorScheme.error, CircleShape))
        }
        Text(stringResource(R.string.calibration_hint), Modifier.align(BiasAlignment(0f, 0.3f)))
        TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.BottomStart)) {
            Text(stringResource(R.string.cancel))
        }
    }
}

@Composable
fun CalibrationReport(result: CalibrationResult) {
    Text(
        stringResource(if (result.calibration != null) R.string.calibration_ok else R.string.calibration_weak),
        style = MaterialTheme.typography.titleMedium,
    )
    result.report.forEach {
        Text(
            stringResource(
                R.string.report_line,
                it.direction.name,
                it.separation,
                it.noise,
                it.openness,
                stringResource(if (it.usable) R.string.usable else R.string.too_weak),
            ),
        )
    }
    Text(stringResource(R.string.report_center, result.centerOpenness))
}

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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { controls() }
        Text(stringResource(R.string.status_label, state.name))
        Spacer(Modifier.weight(1f))
        Text(pages[ui.page], style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.weight(1f))
        Text(stringResource(R.string.reader_status, ui.page + 1, pages.size, ui.pageTurns, ui.direction?.name ?: "-"))
        Text(stringResource(R.string.look_down_next))
    }
}
