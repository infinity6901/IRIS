package io.github.infinity6901.iris

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FaceModelTest {
    /** Proves the bundled model and native library load. It cannot prove detection accuracy. */
    @Test
    fun bundledModelRunsAndFindsNoFaceInABlankImage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val options = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(FaceTracker.MODEL).build())
            .build()
        FaceLandmarker.createFromOptions(context, options).use { landmarker ->
            val blank = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888)
            assertEquals(0, landmarker.detect(BitmapImageBuilder(blank).build()).faceLandmarks().size)
        }
    }
}
