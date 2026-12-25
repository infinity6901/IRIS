package io.github.infinity6901.iris

import android.Manifest
import android.app.UiAutomation
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.infinity6901.iris.core.ActionTarget
import io.github.infinity6901.iris.core.TrackingEvent
import io.github.infinity6901.iris.core.TrackingState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CameraLifecycleTest {
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    private val app = ApplicationProvider.getApplicationContext<IrisApplication>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: ActivityScenario<MainActivity>

    private val state get() = app.controller.snapshot.value.state

    @Before
    fun launch() {
        activity = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun stop() {
        wake()
        submit(TrackingEvent.UserStop)
        await("stopped") { state == TrackingState.STOPPED }
        activity.close()
    }

    private fun submit(event: TrackingEvent) = instrumentation.runOnMainSync { app.controller.submit(event) }

    private fun shell(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation
            .getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            .executeShellCommand(command))
            .use { it.readBytes() }
    }

    private fun wake() {
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
    }

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 30_000
        while (!condition()) {
            check(SystemClock.elapsedRealtime() < deadline) { "Timed out waiting for $what; state is $state" }
            SystemClock.sleep(50)
        }
    }

    private fun startCamera() {
        val before = app.frames.value
        submit(TrackingEvent.UserStart(ActionTarget.IN_APP, permissionGranted = true, calibrated = false))
        await("camera open") { state == TrackingState.CALIBRATING }
        await("frames") { app.frames.value > before + 5 }
    }

    private fun assertFramesStopped() {
        SystemClock.sleep(500)
        val count = app.frames.value
        SystemClock.sleep(1_000)
        assertEquals(count, app.frames.value)
    }

    @Test
    fun stopClosesTheCamera() {
        startCamera()
        submit(TrackingEvent.UserStop)
        await("stopped") { state == TrackingState.STOPPED }
        assertFramesStopped()
    }

    @Test
    fun liveFramesGoThroughTheFaceModel() {
        startCamera()
        await("model results") { (app.face.value?.perSecond ?: 0f) > 0f }
        submit(TrackingEvent.UserStop)
        await("stopped") { state == TrackingState.STOPPED }
        await("results cleared") { app.face.value == null }
    }

    @Test
    fun cameraCanBeRestartedRepeatedly() {
        repeat(3) {
            startCamera()
            submit(TrackingEvent.UserStop)
            await("stopped") { state == TrackingState.STOPPED }
        }
    }

    @Test
    fun notificationStopActionStops() {
        startCamera()
        app.startService(Intent(app, CameraService::class.java).setAction(CameraService.ACTION_STOP))
        await("stopped") { state == TrackingState.STOPPED }
        assertFramesStopped()
    }

    @Test
    fun screenLockClosesTheCameraAndRequiresResume() {
        startCamera()
        shell("input keyevent KEYCODE_SLEEP")
        await("locked") { state == TrackingState.PAUSED_LOCKED }
        assertFramesStopped()
        wake()
        await("resume required") { state == TrackingState.RESUME_REQUIRED }
        assertFramesStopped()
        val before = app.frames.value
        submit(TrackingEvent.UserResume(fromVisibleActivity = true))
        await("camera reopened") { state == TrackingState.CALIBRATING && app.frames.value > before }
    }
}
