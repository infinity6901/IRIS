package io.github.infinity6901.iris

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.infinity6901.iris.core.FaceQuality

@Composable
fun Diagnostics(sample: FaceSample) {
    Text(
        stringResource(
            when (sample.quality) {
                FaceQuality.OK -> R.string.face_ok
                FaceQuality.NO_FACE -> R.string.face_none
                FaceQuality.EYES_CLOSED -> R.string.face_eyes_closed
                FaceQuality.HEAD_TURNED -> R.string.face_turned
            },
        ),
        style = MaterialTheme.typography.titleLarge,
    )
    Text(stringResource(R.string.performance, sample.perSecond, sample.medianLatencyMs, sample.p95LatencyMs))
    sample.features?.let {
        Text(stringResource(R.string.eye_values, it.gaze.x, it.gaze.y, it.openness, it.eyeDistance))
    }
    sample.pose?.let { Text(stringResource(R.string.head_values, it.yaw, it.pitch, it.roll)) }

    // Landmarks only, mirrored so it behaves like a mirror. No camera image is shown.
    val color = MaterialTheme.colorScheme.primary
    val iris = MaterialTheme.colorScheme.error
    Canvas(Modifier.height(320.dp).aspectRatio(sample.aspectRatio)) {
        sample.landmarks.forEachIndexed { index, point ->
            val at = Offset((1 - point.x) * size.width, point.y * size.height)
            val isIris = index >= 468
            drawCircle(if (isIris) iris else color, if (isIris) 5f else 2f, at)
        }
    }
}
