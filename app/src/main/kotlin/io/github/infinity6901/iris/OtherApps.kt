package io.github.infinity6901.iris

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.infinity6901.iris.core.Profile
import io.github.infinity6901.iris.core.ScrollMode
import io.github.infinity6901.iris.core.TrackingSnapshot

/** Setup for controlling other apps. Shown while stopped, after a calibration. */
@Composable
fun OtherApps(app: IrisApplication, snapshot: TrackingSnapshot, onStart: () -> Unit) {
    val context = LocalContext.current
    var profile by rememberSaveable { mutableStateOf(app.profile) }
    var dwell by rememberSaveable { mutableLongStateOf(1_000L) }
    var mode by rememberSaveable { mutableStateOf(app.scrollMode) }
    var stepSize by rememberSaveable { mutableFloatStateOf(app.stepSize) }
    var speed by rememberSaveable { mutableFloatStateOf(app.autoSpeed) }

    Text(stringResource(R.string.other_apps), style = MaterialTheme.typography.titleLarge)
    if (!app.directional.hasCalibration) {
        Text(stringResource(R.string.other_apps_calibrate))
        return
    }
    Profile.entries.forEach {
        FilterChip(
            selected = profile == it,
            onClick = { profile = it },
            label = {
                Text(
                    stringResource(
                        when (it) {
                            Profile.READING -> R.string.profile_reading
                            Profile.MANGA_NEXT_LEFT -> R.string.profile_manga_left
                            Profile.MANGA_NEXT_RIGHT -> R.string.profile_manga_right
                        },
                    ),
                )
            },
        )
    }
    if (profile == Profile.READING) {
        ScrollMode.entries.forEach {
            FilterChip(
                selected = mode == it,
                onClick = { mode = it },
                label = {
                    Text(
                        stringResource(
                            when (it) {
                                ScrollMode.STEP -> R.string.mode_step
                                ScrollMode.HOLD -> R.string.mode_hold
                                ScrollMode.AUTO -> R.string.mode_auto
                            },
                        ),
                    )
                },
            )
        }
        Text(stringResource(R.string.step_size))
        Choices(
            listOf(0.2f to R.string.small, 0.35f to R.string.medium, 0.55f to R.string.large),
            stepSize,
        ) { stepSize = it }
        if (mode == ScrollMode.AUTO) {
            Text(stringResource(R.string.auto_speed))
            Choices(
                listOf(0.05f to R.string.slow, 0.1f to R.string.medium, 0.18f to R.string.fast),
                speed,
            ) { speed = it }
        }
    }
    Text(stringResource(R.string.look_duration))
    listOf(700L, 1_000L, 1_400L).forEach {
        FilterChip(selected = dwell == it, onClick = { dwell = it }, label = { Text("${it / 1000f} s") })
    }
    if (snapshot.accessibilityConnected) {
        Text(stringResource(R.string.other_apps_how))
        Button(onClick = {
            app.profile = profile
            app.scrollMode = if (profile == Profile.READING) mode else ScrollMode.STEP
            app.stepSize = stepSize
            app.autoSpeed = speed
            app.directional.configure(dwell, app.scrollMode)
            onStart()
        }) { Text(stringResource(R.string.start_other_apps)) }
    } else {
        Text(stringResource(R.string.accessibility_why))
        Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
            Text(stringResource(R.string.open_accessibility))
        }
    }
}

@Composable
private fun Choices(options: List<Pair<Float, Int>>, selected: Float, onSelect: (Float) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(stringResource(label)) })
        }
    }
}
