package io.github.infinity6901.iris

import android.Manifest
import android.app.UiAutomation
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import android.widget.ScrollView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.infinity6901.iris.core.ActionTarget
import io.github.infinity6901.iris.core.Direction
import io.github.infinity6901.iris.core.Profile
import io.github.infinity6901.iris.core.Scrolling
import io.github.infinity6901.iris.core.Swipe
import io.github.infinity6901.iris.core.TrackingEvent
import io.github.infinity6901.iris.core.TrackingState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class AccessibilityControlTest {
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    private val app = ApplicationProvider.getApplicationContext<IrisApplication>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private lateinit var activity: ActivityScenario<MainActivity>

    private val state get() = app.controller.snapshot.value.state

    // By default the test harness switches other accessibility services off. Anything that asks
    // for UiAutomation without this flag, such as the permission rule, restores that default,
    // so ask with the flag every time.
    private fun shell(command: String): String {
        val automation =
            instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        return ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
            .use { String(it.readBytes()) }
    }

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 30_000
        while (!condition()) {
            check(SystemClock.elapsedRealtime() < deadline) { "Timed out waiting for $what; state is $state" }
            SystemClock.sleep(50)
        }
    }

    private fun submit(event: TrackingEvent) = instrumentation.runOnMainSync { app.controller.submit(event) }

    private fun enableService() {
        val name = "${app.packageName}/${IrisAccessibilityService::class.java.name}"
        shell("settings put secure enabled_accessibility_services $name")
        shell("settings put secure accessibility_enabled 1")
        val deadline = SystemClock.elapsedRealtime() + 30_000
        while (!app.controller.snapshot.value.accessibilityConnected) {
            check(SystemClock.elapsedRealtime() < deadline) {
                "Service did not connect. " + shell("dumpsys accessibility").take(3_000)
            }
            SystemClock.sleep(50)
        }
    }

    private fun disableService() {
        shell("settings delete secure enabled_accessibility_services")
        await("service disconnected") { !app.controller.snapshot.value.accessibilityConnected }
    }

    @Before
    fun setUp() {
        activity = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun tearDown() {
        submit(TrackingEvent.UserStop)
        await("stopped") { state == TrackingState.STOPPED }
        disableService()
        activity.close()
    }

    private fun startSystemControl() {
        submit(TrackingEvent.UserStart(ActionTarget.SYSTEM, permissionGranted = true, calibrated = false))
    }

    @Test
    fun systemControlNeedsTheService() {
        startSystemControl()
        assertEquals(TrackingState.STOPPED, state)
    }

    @Test
    fun turningTheServiceOffStopsTheCamera() {
        enableService()
        startSystemControl()
        await("camera open") { state == TrackingState.CALIBRATING }
        disableService()
        await("stopped") { state == TrackingState.STOPPED }
        SystemClock.sleep(500)
        val frames = app.frames.value
        SystemClock.sleep(1_000)
        assertEquals(frames, app.frames.value)
    }

    /** Replaces the screen with a long blank list and returns it, scrolled partway down. */
    private fun showLongList(): ScrollView {
        lateinit var list: ScrollView
        activity.onActivity {
            list = ScrollView(it)
            // A ScrollView ignores the child's layout height, so set a minimum height instead.
            list.addView(View(it).apply { minimumHeight = 40_000 })
            it.setContentView(list)
        }
        instrumentation.waitForIdleSync()
        instrumentation.runOnMainSync { list.scrollTo(0, 10_000) }
        SystemClock.sleep(1_000)
        assertEquals(10_000, list.scrollY)
        return list
    }

    private fun drag(durationMs: Long, fraction: Float, keepGoing: () -> Boolean): Pair<Boolean, Int> {
        val done = CountDownLatch(1)
        var reachedEnd = false
        var height = 0
        instrumentation.runOnMainSync {
            val service = checkNotNull(app.accessibility)
            val size = service.screenSize()
            height = size.second
            val swipe = Scrolling.step(forward = true, fraction, size.first, size.second)
            assertTrue(
                service.drag(swipe, durationMs, keepGoing) {
                    reachedEnd = it
                    done.countDown()
                },
            )
        }
        assertTrue(done.await(20, TimeUnit.SECONDS))
        return reachedEnd to height
    }

    @Test
    fun controlledStepScrollsItsDistanceWithoutCoasting() {
        enableService()
        val list = showLongList()
        val before = list.scrollY
        val (reachedEnd, height) = drag(500, 0.35f) { true }
        SystemClock.sleep(100)
        val justAfter = list.scrollY
        SystemClock.sleep(1_500)
        val later = list.scrollY
        val moved = later - before
        assertTrue(reachedEnd)
        assertTrue("moved $moved of $height, ${justAfter - before} just after", moved in (height * 0.25).toInt()..(height * 0.40).toInt())
        assertTrue("coasted from $justAfter to $later", later - justAfter <= height / 100)
    }

    @Test
    fun longDragStopsSoonAfterBeingTold() {
        enableService()
        val list = showLongList()
        val before = list.scrollY
        val started = SystemClock.elapsedRealtime()
        val (reachedEnd, height) = drag(9_000, 0.45f) { SystemClock.elapsedRealtime() - started < 1_500 }
        val took = SystemClock.elapsedRealtime() - started
        SystemClock.sleep(1_000)
        assertFalse(reachedEnd)
        assertTrue("took $took ms", took < 5_000)
        val moved = list.scrollY - before
        assertTrue("moved $moved", moved > 0 && moved < height * 0.25)
    }

    @Test
    fun serviceCanCompleteASwipe() {
        enableService()
        val done = CountDownLatch(1)
        var completed = false
        instrumentation.runOnMainSync {
            val service = checkNotNull(app.accessibility)
            val (width, height) = service.screenSize()
            val swipe = checkNotNull(Swipe.plan(Direction.DOWN, Profile.READING, width, height))
            assertTrue(
                service.perform(swipe) {
                    completed = it
                    done.countDown()
                },
            )
        }
        assertTrue(done.await(10, TimeUnit.SECONDS))
        assertTrue(completed)
    }
}
