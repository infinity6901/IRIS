package io.github.infinity6901.iris

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.infinity6901.iris.core.ActionTarget
import io.github.infinity6901.iris.core.ControlMode
import io.github.infinity6901.iris.core.TrackingEvent
import io.github.infinity6901.iris.core.TrackingSnapshot
import io.github.infinity6901.iris.core.TrackingState

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as IrisApplication
        setContent {
            val snapshot by app.controller.snapshot.collectAsStateWithLifecycle()
            val frames by app.frames.collectAsStateWithLifecycle()
            val face by app.face.collectAsStateWithLifecycle()
            val directional by app.directional.ui.collectAsStateWithLifecycle()
            // A screen timeout would lock the phone and close the camera mid-test.
            LocalView.current.keepScreenOn = snapshot.state != TrackingState.STOPPED &&
                snapshot.state != TrackingState.RESUME_REQUIRED
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    if (snapshot.state == TrackingState.CALIBRATING && directional.collecting) {
                        CalibrationTargets(directional, app.directional::cancelCalibration)
                        return@Surface
                    }
                    var reading by rememberSaveable { mutableStateOf(false) }
                    if (reading && snapshot.state in READING_STATES) {
                        Reader(directional, snapshot.state) {
                            ReaderControls(snapshot, app) { reading = false }
                        }
                        return@Surface
                    }
                    Column(
                        modifier = Modifier
                            .safeDrawingPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
                        Text(stringResource(R.string.status_label, snapshot.state.name))
                        Text(stringResource(R.string.frames_label, frames))
                        Text(stringResource(R.string.not_implemented))
                        Controls(snapshot, app)
                        if (snapshot.state == TrackingState.CALIBRATING) {
                            if (directional.timedOut) Text(stringResource(R.string.calibration_timeout))
                            Text(stringResource(R.string.calibration_how))
                            Button(onClick = { app.directional.beginCalibration(ControlMode.EYES) }) {
                                Text(stringResource(R.string.calibrate_eyes))
                            }
                            Button(onClick = { app.directional.beginCalibration(ControlMode.HEAD) }) {
                                Text(stringResource(R.string.calibrate_head))
                            }
                        }
                        if (snapshot.state == TrackingState.STOPPED) {
                            OtherApps(app, snapshot) {
                                app.directional.holdNextStart()
                                startTracking(app, ActionTarget.SYSTEM)
                            }
                        }
                        if (app.directional.hasCalibration && snapshot.state in READING_STATES &&
                            snapshot.target == ActionTarget.IN_APP
                        ) {
                            Button(onClick = { reading = true }) {
                                Text(stringResource(R.string.open_reader))
                            }
                        }
                        directional.result?.let { CalibrationReport(it) }
                        face?.let { Diagnostics(it) }
                    }
                }
            }
        }
    }
}

private val READING_STATES =
    setOf(TrackingState.TRACKING, TrackingState.PAUSED_USER, TrackingState.PAUSED_CONFIDENCE)

@Composable
private fun ReaderControls(snapshot: TrackingSnapshot, app: IrisApplication, onClose: () -> Unit) {
    if (snapshot.state == TrackingState.TRACKING) {
        Button(onClick = { app.controller.submit(TrackingEvent.UserPause) }) { Text(stringResource(R.string.pause)) }
    } else {
        Button(
            onClick = { app.controller.submit(TrackingEvent.UserResume(fromVisibleActivity = true)) },
            enabled = snapshot.ready,
        ) { Text(stringResource(R.string.resume)) }
    }
    TextButton(onClick = onClose) { Text(stringResource(R.string.close_reader)) }
    TextButton(onClick = { app.controller.submit(TrackingEvent.UserStop) }) { Text(stringResource(R.string.stop)) }
}

private fun MainActivity.hasCamera() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private fun MainActivity.startTracking(app: IrisApplication, target: ActionTarget = ActionTarget.IN_APP) {
    app.controller.submit(
        TrackingEvent.UserStart(target, permissionGranted = hasCamera(), calibrated = app.directional.hasCalibration),
    )
}

@Composable
private fun MainActivity.Controls(snapshot: TrackingSnapshot, app: IrisApplication) {
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        startTracking(app)
    }
    when (snapshot.state) {
        TrackingState.STOPPED -> Button(onClick = {
            if (hasCamera()) {
                startTracking(app)
            } else {
                val wanted = mutableListOf(Manifest.permission.CAMERA)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    wanted += Manifest.permission.POST_NOTIFICATIONS
                }
                permissions.launch(wanted.toTypedArray())
            }
        }) { Text(stringResource(R.string.start)) }

        TrackingState.STOPPING -> Unit

        else -> {
            if (snapshot.state == TrackingState.RESUME_REQUIRED) {
                Button(onClick = { app.controller.submit(TrackingEvent.UserResume(fromVisibleActivity = true)) }) {
                    Text(stringResource(R.string.resume))
                }
            }
            if (snapshot.state == TrackingState.PAUSED_USER || snapshot.state == TrackingState.PAUSED_CONFIDENCE) {
                Text(stringResource(R.string.paused_hint))
                Button(
                    onClick = { app.controller.submit(TrackingEvent.UserResume(fromVisibleActivity = true)) },
                    enabled = snapshot.ready,
                ) { Text(stringResource(R.string.resume)) }
            }
            if (snapshot.state == TrackingState.TRACKING) {
                Button(onClick = { app.controller.submit(TrackingEvent.UserPause) }) {
                    Text(stringResource(R.string.pause))
                }
            }
            if (snapshot.state in READING_STATES) {
                Button(onClick = {
                    app.controller.submit(TrackingEvent.CalibrationRequested(fromVisibleActivity = true))
                }) { Text(stringResource(R.string.recalibrate)) }
            }
            Button(onClick = { app.controller.submit(TrackingEvent.UserStop) }) {
                Text(stringResource(R.string.stop))
            }
        }
    }
}
