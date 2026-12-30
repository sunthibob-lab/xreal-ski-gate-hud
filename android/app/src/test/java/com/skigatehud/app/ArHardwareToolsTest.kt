package com.skigatehud.app

import android.app.Application
import android.content.Intent
import android.view.View
import android.widget.TextView
import com.skigatehud.app.glasses.ArCalibrationActivity
import com.skigatehud.app.glasses.ArDiagnosticsActivity
import com.skigatehud.app.glasses.ArStatus
import com.skigatehud.core.ArCalibration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/**
 * Glasses tools on Robolectric (no glasses, no GPU): calibration screen → saved prefs → treadmill
 * view, and diagnostics report honesty.
 * None of this replaces looking through the real glasses.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h400dp-land")
class ArHardwareToolsTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        AppPrefs.setSideBySide(app, false)
        AppPrefs.setCalibration(app, ArCalibration.DEFAULT); AppPrefs.setSeeThroughReport(app, emptyMap())
        ArStatus.last = null
    }

    @After fun tearDown() {
        AppPrefs.setCalibration(app, ArCalibration.DEFAULT); AppPrefs.setSideBySide(app, false)
    }

    private fun waitFor(what: String, cond: () -> Boolean) {
        repeat(600) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            if (cond()) return
            Thread.sleep(25)
        }
        throw AssertionError("timed out waiting for $what")
    }

    private fun text(a: android.app.Activity, id: Int) = a.findViewById<TextView>(id).text.toString()


    @Test fun calibrationIsAdjustedSavedAndUsedByTheTreadmillView() {
        val c = Robolectric.buildActivity(ArCalibrationActivity::class.java).setup().get()
        assertTrue(c.working.isDefault)
        assertTrue(text(c, R.id.calValues), text(c, R.id.calValues).contains("not calibrated"))
        repeat(5) { c.findViewById<View>(R.id.btnCalRight).performClick() }
        repeat(2) { c.findViewById<View>(R.id.btnCalUp).performClick() }
        repeat(4) { c.findViewById<View>(R.id.btnCalRollCw).performClick() }
        repeat(10) { c.findViewById<View>(R.id.btnCalSizePlus).performClick() }
        repeat(6) { c.findViewById<View>(R.id.btnCalDistPlus).performClick() }
        c.findViewById<View>(R.id.btnCalEyePlus).performClick()
        val w = c.working
        assertEquals(0.05f, w.centerX, 1e-5f); assertEquals(0.02f, w.centerY, 1e-5f)
        assertEquals(1.0f, w.rollDeg, 1e-5f); assertEquals(1.2f, w.sizeScale, 1e-5f)
        assertEquals(3.0f, w.distanceOffsetM, 1e-5f); assertEquals(0.0025f, w.eyeShift, 1e-6f)
        assertTrue(c.unsaved); assertTrue(text(c, R.id.calValues).contains("Not saved yet"))
        assertTrue(AppPrefs.calibration.isDefault) // nothing applied before saving

        c.findViewById<View>(R.id.btnCalSave).performClick()
        assertFalse(c.unsaved)
        // Persisted: a fresh load reads the same values.
        AppPrefs.load(app)
        assertEquals(1.2f, AppPrefs.calibration.sizeScale, 1e-4f)
        assertTrue(app.getSharedPreferences("settings", 0).getString("ar_calibration", "")!!.startsWith("v1;"))

        // The treadmill view applies it (and side-by-side) to every frame.
        val holder = SnapshotHolder(com.skigatehud.core.TreadmillSession().snapshot())
        assertEquals(AppPrefs.calibration, SceneViews.frame(holder, 0.0).calibration)
        assertEquals(0f, SceneViews.frame(holder, 0.0).stereoIpdM)
        AppPrefs.setSideBySide(app, true)
        assertEquals(SceneViews.IPD_M, SceneViews.frame(holder, 0.0).stereoIpdM)
        AppPrefs.setCalibration(app, ArCalibration.DEFAULT)
        assertEquals(null, SceneViews.frame(holder, 0.0).calibration)
    }

    @Test fun diagnosticsReportOnlyWhatAndroidAndTheAppReport() {
        val t = Robolectric.buildActivity(TreadmillActivity::class.java).setup().get()
        repeat(80) { org.robolectric.shadows.ShadowLooper.idleMainLooper(16, java.util.concurrent.TimeUnit.MILLISECONDS) }
        assertNotNull(ArStatus.last)
        t.findViewById<View>(R.id.navArDiagnostics).performClick()
        assertEquals(ArDiagnosticsActivity::class.java.name, shadowOf(t).nextStartedActivity.component!!.className)

        val d = Robolectric.buildActivity(ArDiagnosticsActivity::class.java).setup().get()
        val rep = d.reportText()
        listOf("GLASSES / DISPLAYS (Android DisplayManager)", "Display 0", "built-in", "not readable by this app",
            "RENDERING (this app)", "pure black", "Treadmill view", "phone screen with controls", "Set status", "READY",
            "TRACKING", "Head tracking", "none: gates are fixed to the display", "Position tracking", "Gate hits / misses", "not judged",
            "World-locked gates", "no: needs 6DoF", "SEE-THROUGH CHECK (reported by you, not measured)", "Not answered yet.",
        ).forEach { assertTrue("missing \"$it\" in\n$rep", rep.contains(it)) }
        // Never invents a glasses connection or tracking.
        listOf("XREAL Air 2 connected", "6DoF: yes", "world-locked: yes", "head tracking: active", "GPS", "compass").forEach { assertFalse(it, rep.contains(it, ignoreCase = true)) }
        assertTrue(rep.contains("Separate glasses display") && rep.contains("no (glasses absent, or mirroring"))

        // The user's own observations are stored and shown as such.
        d.answer("black", "pass"); d.answer("red", "fail")
        val rep2 = text(d, R.id.diagReport)
        assertTrue(rep2, Regex("Black transparent +yes").containsMatchIn(rep2))
        assertTrue(rep2, Regex("Red visible +NO").containsMatchIn(rep2))
        assertTrue(rep2, Regex("Both eyes +not answered").containsMatchIn(rep2))
        assertEquals("pass", AppPrefs.seeThroughReport(app)["black"])
    }
}
