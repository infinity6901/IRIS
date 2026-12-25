package io.github.infinity6901.iris

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import io.github.infinity6901.iris.core.FaceFeatures
import io.github.infinity6901.iris.core.FaceQuality
import io.github.infinity6901.iris.core.FeatureExtractor
import io.github.infinity6901.iris.core.HeadPose
import io.github.infinity6901.iris.core.Point
import io.github.infinity6901.iris.core.RollingStats

/** What the diagnostics screen shows. Holds no image data. */
data class FaceSample(
    val quality: FaceQuality,
    val landmarks: List<Point>,
    val features: FaceFeatures?,
    val pose: HeadPose?,
    val aspectRatio: Float,
    val perSecond: Float,
    val medianLatencyMs: Long,
    val p95LatencyMs: Long,
)

/** Runs the face model on live frames. Create, call [analyze] and [close] on one thread. */
class FaceTracker(context: Context, private val onSample: (FaceSample) -> Unit) {
    private val stats = RollingStats()
    private var lastTimestamp = 0L

    private val landmarker = FaceLandmarker.createFromOptions(
        context,
        FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL).build())
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumFaces(1)
            .setOutputFacialTransformationMatrixes(true)
            .setResultListener { result, image -> report(result, image.width, image.height) }
            .setErrorListener { }
            .build(),
    )

    fun analyze(frame: ImageProxy) {
        // MediaPipe requires strictly increasing timestamps.
        val timestamp = maxOf(SystemClock.uptimeMillis(), lastTimestamp + 1)
        lastTimestamp = timestamp
        val source = frame.toBitmap()
        val rotation = Matrix().apply { postRotate(frame.imageInfo.rotationDegrees.toFloat()) }
        val upright = Bitmap.createBitmap(source, 0, 0, source.width, source.height, rotation, true)
        landmarker.detectAsync(BitmapImageBuilder(upright).build(), timestamp)
    }

    private fun report(result: FaceLandmarkerResult, width: Int, height: Int) {
        val now = SystemClock.uptimeMillis()
        stats.add(now, now - result.timestampMs())
        val points = result.faceLandmarks().firstOrNull()?.map { Point(it.x(), it.y()) }.orEmpty()
        val features = FeatureExtractor.extract(points, width, height)
        val pose = result.facialTransformationMatrixes()
            .map { matrices -> matrices.firstOrNull()?.let(HeadPose::fromMatrix) }
            .orElse(null)
        onSample(
            FaceSample(
                quality = FeatureExtractor.quality(features, pose),
                landmarks = points,
                features = features,
                pose = pose,
                aspectRatio = width.toFloat() / height,
                perSecond = stats.perSecond,
                medianLatencyMs = stats.latency(50),
                p95LatencyMs = stats.latency(95),
            ),
        )
    }

    fun close() = landmarker.close()

    companion object {
        const val MODEL = "face_landmarker.task"
    }
}
