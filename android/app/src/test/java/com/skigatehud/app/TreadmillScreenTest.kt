package com.skigatehud.app

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.DialogInterface
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import com.skigatehud.core.TransparencyTest
import com.skigatehud.core.TreadmillCourse
import com.skigatehud.core.TreadmillSettings
import com.skigatehud.core.TreadmillStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * The treadmill screen on the JVM at a Beam Pro-like landscape size. GL content is not drawn here,
 * so the screenshots use the plain-canvas renderer (one of the three methods of the transparency
 * test). None of this says anything about how the view looks through real glasses.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w914dp-h411dp-land-420dpi")
class TreadmillScreenTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val out = File("build/screenshots").apply { mkdirs() }

    @Before fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        app.getSharedPreferences("settings", 0).edit().clear().commit()
        AppPrefs.load(app)
    }

    private fun advance(seconds: Double) = repeat((seconds * 1000 / 16).toInt()) { ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS) }

    private fun shot(a: Activity, name: String) {
        val root = a.window.decorView
        val bmp = Bitmap.createBitmap(root.width.coerceAtLeast(1), root.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        FileOutputStream(File(out, "v8_$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun open(): TreadmillActivity = Robolectric.buildActivity(TreadmillActivity::class.java).setup().get()

    private fun acknowledge(): AlertDialog {
        val d = ShadowDialog.getLatestDialog() as AlertDialog
        d.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        return d
    }

    private fun Activity.text(id: Int) = findViewById<TextView>(id).text.toString()

    @Test fun safetyNoticeComesFirstAndLocksTheControls() {
        val a = open()
        val d = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(d.isShowing)
        val body = org.robolectric.Shadows.shadowOf(d).message.toString()
        assertTrue(body, body.contains("does not track you"))
        assertTrue(body, body.contains("stop the belt"))
        assertFalse(a.findViewById<Button>(R.id.tmStartPause).isEnabled)
        assertFalse(a.findViewById<View>(R.id.tmRhythmUp).isEnabled)
        acknowledge()
        assertTrue(a.findViewById<Button>(R.id.tmStartPause).isEnabled)
    }

    @Test fun gatesPassAtTheChosenRhythm() {
        val a = open(); acknowledge()
        a.findViewById<View>(R.id.tmRhythmDown).performClick() // 1.2 → 1.1 s
        assertEquals("1.1 s", a.text(R.id.tmRhythmValue))
        assertEquals(1.1, AppPrefs.treadmill.secondsBetweenGates, 1e-9)
        a.findViewById<Button>(R.id.tmStartPause).performClick()
        val s = a.sessionForTest
        assertEquals(TreadmillStatus.COUNTDOWN, s.status)
        assertTrue(a.findViewById<TextView>(R.id.hudCountdown).visibility == View.VISIBLE)
        // While the set runs, the settings are locked.
        assertFalse(a.findViewById<View>(R.id.tmRhythmUp).isEnabled)
        advance(5.0 + 0.1)
        assertEquals(TreadmillStatus.RUNNING, s.status)
        val lead = TreadmillCourse.leadInSeconds(s.settings)
        advance(lead + 2 * 1.1 + 0.1) // three gates
        assertEquals(3, s.gatesPassed)
        assertEquals("3/30", a.text(R.id.hudGates))
        assertEquals("BLUE · RIGHT", a.text(R.id.hudGateColor)) // gate 4 (index 3) is blue, on the right
        // One clack per gate, on the side of the gate just hit (gate 3, index 2, is red on the left).
        assertEquals(3, a.clack.played)
        assertEquals(-1, a.clack.lastSide)
        // Pause, resume, stop.
        a.findViewById<Button>(R.id.tmStartPause).performClick()
        assertEquals(TreadmillStatus.PAUSED, s.status)
        val d = s.distanceM; advance(1.0); assertEquals(d, s.distanceM, 0.0)
        a.findViewById<Button>(R.id.tmStop).performClick()
        assertEquals(TreadmillStatus.READY, s.status); assertEquals(0, s.gatesPassed)
    }

    @Test fun keysRunTheSetAndLeavingPausesIt() {
        val ctl = Robolectric.buildActivity(TreadmillActivity::class.java).setup()
        val a = ctl.get(); acknowledge()
        a.onKeyDown(KeyEvent.KEYCODE_DPAD_UP, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(1.3, a.sessionForTest.settings.secondsBetweenGates, 1e-9)
        a.onKeyDown(KeyEvent.KEYCODE_SPACE, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE))
        assertEquals(TreadmillStatus.COUNTDOWN, a.sessionForTest.status)
        advance(6.0)
        assertEquals(TreadmillStatus.RUNNING, a.sessionForTest.status)
        ctl.pause()
        assertEquals(TreadmillStatus.PAUSED, a.sessionForTest.status)
        ctl.resume()
        a.onKeyDown(KeyEvent.KEYCODE_R, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_R))
        assertEquals(TreadmillStatus.READY, a.sessionForTest.status)
    }

    @Test fun settingsAreRememberedAndClamped() {
        AppPrefs.setTreadmill(app, TreadmillSettings(secondsBetweenGates = 2.95, gateCount = 7))
        val a = open(); acknowledge()
        assertEquals("3.0 s", a.text(R.id.tmRhythmValue))
        a.findViewById<View>(R.id.tmRhythmUp).performClick()
        assertEquals("3.0 s", a.text(R.id.tmRhythmValue)) // max
        a.findViewById<View>(R.id.tmGatesDown).performClick()
        assertEquals("5", a.text(R.id.tmGatesValue))     // min
        a.findViewById<View>(R.id.tmOffset).performClick()
        assertEquals(com.skigatehud.core.GateOffset.WIDE, AppPrefs.treadmill.offset)
        assertTrue(a.text(R.id.tmSummary).contains("Nothing is tracked or scored"))
    }

    @Test fun fullScreenHidesTheControls() {
        val a = open(); acknowledge()
        a.setFullScreen(true); ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        assertEquals(View.GONE, a.findViewById<View>(R.id.tmStartPause).let { v -> var p = v.parent as View; while (p.parent is View && p.parent !is android.widget.ScrollView) p = p.parent as View; (p.parent as View).visibility })
        a.findViewById<View>(R.id.tmGlView).let { (it.parent as View).performClick() }
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.tmStartPause).isShown.let { if (it) View.VISIBLE else View.GONE })
    }

    @Test fun captureScreens() {
        AppPrefs.setGlassesMethod(app, TransparencyTest.Method.CANVAS_BLACK) // so the JVM draws the gates
        val a = open()
        acknowledge()
        advance(0.3); shot(a, "treadmill_ready")
        a.findViewById<Button>(R.id.tmStartPause).performClick()
        advance(2.2); shot(a, "treadmill_countdown")
        advance(3.0 + TreadmillCourse.leadInSeconds(a.sessionForTest.settings) + 2 * 1.2 + 0.4); shot(a, "treadmill_running")
        a.setFullScreen(true); advance(0.3); shot(a, "treadmill_fullscreen")
    }

    @Test fun gateSoundsCanBeTurnedOff() {
        AppPrefs.setBeep(app, false)
        val a = open(); acknowledge()
        a.findViewById<Button>(R.id.tmStartPause).performClick()
        advance(5.1 + TreadmillCourse.leadInSeconds(a.sessionForTest.settings) + 1.3)
        assertTrue(a.sessionForTest.gatesPassed >= 1)
        assertEquals(0, a.clack.played)
    }

    /** The app's own view a few frames after a gate is hit: flash and knocked pole. */
    @Test fun captureGateHit() {
        AppPrefs.setGlassesMethod(app, TransparencyTest.Method.CANVAS_BLACK)
        AppPrefs.setTreadmill(app, TreadmillSettings(secondsBetweenGates = 2.0))
        val a = open(); acknowledge()
        a.findViewById<Button>(R.id.tmStartPause).performClick()
        val s = a.sessionForTest
        while (s.gatesPassed < 1) ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)
        repeat(2) { ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS) }
        shot(a, "treadmill_gate_hit_flash")
        repeat(4) { ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS) }
        shot(a, "treadmill_gate_hit_knock")
    }
}
