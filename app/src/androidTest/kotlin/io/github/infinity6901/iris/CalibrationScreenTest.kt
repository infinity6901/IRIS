package io.github.infinity6901.iris

import android.Manifest
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalibrationScreenTest {
    @get:Rule(order = 0)
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private fun awaitText(text: String) = compose.waitUntil(30_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun startCalibrateCancelAndStop() {
        compose.onNodeWithText("Start camera").performClick()
        awaitText("Calibrate with eyes")
        compose.onNodeWithText("Calibrate with eyes").performScrollTo().performClick()
        awaitText("Cancel")
        compose.onNodeWithText("Cancel").performClick()
        awaitText("Tracking state: RESUME_REQUIRED")
        compose.onNodeWithText("Stop").performScrollTo().performClick()
        awaitText("Tracking state: STOPPED")
    }
}
