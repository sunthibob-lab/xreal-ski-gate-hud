package com.skigatehud.app

import android.app.AlertDialog
import android.content.DialogInterface
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import com.skigatehud.core.CourseLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.time.Duration
import java.util.concurrent.TimeUnit
import org.junit.Before

/**
 * Launches the real activity with its real layouts on the JVM. GL rendering is
 * not exercised (no GPU), but inflation, wiring, the safety gate, controls and
 * the HUD update loop are.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h400dp-land")
class MainActivitySmokeTest {

    @Before fun paceFrames() {
        // Real devices deliver a frame every ~16 ms; by default Robolectric runs
        // self-reposting frame callbacks back-to-back without advancing the clock.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    private fun launch() = Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun MainActivity.text(id: Int) = findViewById<TextView>(id).text.toString()
    private fun MainActivity.click(id: Int) = findViewById<Button>(id).performClick()
    private fun advance(seconds: Double) {
        val steps = (seconds * 60).toInt()
        repeat(steps) { ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS) }
    }

    private fun acknowledgeSafety() {
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(dialog.isShowing)
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        advance(0.05) // dialog click handlers and the first frames are posted to the main looper
        assertFalse(dialog.isShowing)
    }

    @Test fun controlsLockedUntilSafetyAcknowledged() {
        val a = launch()
        assertFalse(a.findViewById<Button>(R.id.btnStartPause).isEnabled)
        acknowledgeSafety()
        assertTrue(a.findViewById<Button>(R.id.btnStartPause).isEnabled)
    }

    @Test fun startRunUpdatesHud() {
        val a = launch()
        acknowledgeSafety()
        assertEquals("READY", a.text(R.id.hudStatus))
        assertEquals("RED", a.text(R.id.hudGateColor))
        assertEquals("0/12", a.text(R.id.hudGates))

        a.click(R.id.btnAssist) // hands-free: every gate is cleared, so the count is deterministic
        assertEquals("AUTO STEER: ON", a.text(R.id.btnAssist))
        a.click(R.id.btnStartPause)
        assertEquals("PAUSE", a.text(R.id.btnStartPause))
        advance(6.0)
        assertEquals("RUNNING", a.text(R.id.hudStatus))
        assertTrue("speed should be > 0", a.text(R.id.hudSpeed).toInt() > 0)
        assertTrue(a.text(R.id.hudTime) != "0:00.0")
        // ~10 s at up to 25 km/h is ~60 m: several gates (first at 25 m, then every ~16 m).
        advance(4.0)
        val passed = a.text(R.id.hudGates).substringBefore('/').toInt()
        assertTrue("expected gates to be passed, got $passed", passed in 2..4)
        assertEquals("MISSED 0", a.text(R.id.hudMissed))
        assertEquals(if (passed % 2 == 0) "RED" else "BLUE", a.text(R.id.hudGateColor))

        a.click(R.id.btnStartPause)
        advance(0.1)
        assertEquals("PAUSED", a.text(R.id.hudStatus))
        assertEquals("RESUME", a.text(R.id.btnStartPause))
    }

    @Test fun speedAndCourseControls() {
        val a = launch()
        acknowledgeSafety()
        assertEquals("25 km/h", a.text(R.id.txtTargetSpeed))
        a.click(R.id.btnSpeedUp)
        assertEquals("30 km/h", a.text(R.id.txtTargetSpeed))
        a.click(R.id.btnSpeedDown); a.click(R.id.btnSpeedDown)
        assertEquals("20 km/h", a.text(R.id.txtTargetSpeed))

        a.click(R.id.btnCourse)
        assertEquals(CourseLevel.ADVANCED.displayName.uppercase(), a.text(R.id.btnCourse))
        advance(0.1)
        assertEquals("0/${CourseLevel.ADVANCED.gateCount}", a.text(R.id.hudGates))
        assertEquals("45 km/h", a.text(R.id.txtTargetSpeed))

        a.click(R.id.btnStartPause)
        assertFalse("course switch disabled while running", a.findViewById<Button>(R.id.btnCourse).isEnabled)
        advance(3.0)
        a.click(R.id.btnReset)
        advance(0.1)
        assertEquals("READY", a.text(R.id.hudStatus))
        assertEquals("0:00.0", a.text(R.id.hudTime))
    }

    @Test fun keyboardControls() {
        val a = launch()
        acknowledgeSafety()
        a.onKeyDown(KeyEvent.KEYCODE_SPACE, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE))
        advance(1.0)
        assertEquals("RUNNING", a.text(R.id.hudStatus))
        a.onKeyDown(KeyEvent.KEYCODE_DPAD_UP, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        assertEquals("30 km/h", a.text(R.id.txtTargetSpeed))
        a.onKeyDown(KeyEvent.KEYCODE_R, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_R))
        advance(0.1)
        assertEquals("READY", a.text(R.id.hudStatus))
    }

    @Test fun touchSteeringDrivesInput() {
        val a = launch()
        acknowledgeSafety()
        a.click(R.id.btnStartPause)
        advance(2.0)
        val area = a.findViewById<View>(R.id.courseArea)
        val indicator = a.findViewById<SteerIndicatorView>(R.id.steerIndicator)
        val y = area.height / 2f
        val down = android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, area.width * 0.9f, y, 0)
        area.dispatchTouchEvent(down)
        advance(0.5)
        assertTrue("touching the right side steers right: ${indicator.steer}", indicator.steer > 0.9f)
        val move = android.view.MotionEvent.obtain(0, 100, android.view.MotionEvent.ACTION_MOVE, area.width * 0.2f, y, 0)
        area.dispatchTouchEvent(move)
        advance(0.2)
        assertTrue("sliding left steers left: ${indicator.steer}", indicator.steer < -0.5f)
        val up = android.view.MotionEvent.obtain(0, 200, android.view.MotionEvent.ACTION_UP, area.width * 0.2f, y, 0)
        area.dispatchTouchEvent(up)
        advance(0.1)
        assertEquals(0f, indicator.steer)
    }

    @Test fun keyboardSteering() {
        val a = launch()
        acknowledgeSafety()
        val indicator = a.findViewById<SteerIndicatorView>(R.id.steerIndicator)
        a.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        advance(0.1)
        assertEquals(-1f, indicator.steer)
        a.onKeyUp(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT))
        advance(0.1)
        assertEquals(0f, indicator.steer)
    }

    @Test fun pausingActivityPausesRun() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        acknowledgeSafety()
        a.click(R.id.btnStartPause)
        advance(1.0)
        controller.pause()
        assertEquals("RESUME", a.text(R.id.btnStartPause))
    }

    @Test fun phoneRendersCourseWithoutExternalDisplay() {
        val a = launch()
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.glView).visibility)
        assertEquals(View.GONE, a.findViewById<View>(R.id.glassesActive).visibility)
    }
}
