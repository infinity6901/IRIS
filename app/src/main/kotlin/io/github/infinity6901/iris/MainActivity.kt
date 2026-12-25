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
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.infinity6901.iris.core.ActionTarget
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
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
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
                        face?.let { Diagnostics(it) }
                    }
                }
            }
        }
    }
}

private fun MainActivity.hasCamera() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private fun MainActivity.startTracking(app: IrisApplication) {
    app.controller.submit(
        TrackingEvent.UserStart(ActionTarget.IN_APP, permissionGranted = hasCamera(), calibrated = false),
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
            Button(onClick = { app.controller.submit(TrackingEvent.UserStop) }) {
                Text(stringResource(R.string.stop))
            }
        }
    }
}
