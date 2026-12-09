package com.skigatehud.app

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.view.View
import android.widget.TextView
import com.skigatehud.app.glasses.ArCalibrationActivity
import com.skigatehud.app.glasses.ArDiagnosticsActivity
import com.skigatehud.app.glasses.ArPreviewActivity
import com.skigatehud.app.glasses.ArStatus
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.map.HillMapActivity
import com.skigatehud.app.map.SkiMapRepository
import com.skigatehud.app.terrain.TerrainRepository
import com.skigatehud.core.ArCalibration
import com.skigatehud.core.GateColor
import com.skigatehud.core.geo.BuckHill
import com.skigatehud.core.geo.CourseInspection
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.GeoGate
import com.skigatehud.core.geo.GeoPoint
import com.skigatehud.core.geo.Gpx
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
 * v5.4 AR tools on Robolectric (no glasses, no GPU): calibration screen → saved prefs → AR Preview,
 * diagnostics report honesty, the 3D inspection hand-over, and the Unity viewer launcher.
 * None of this replaces looking through the real glasses.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h400dp-land")
class ArHardwareToolsTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val summit = GeoPoint(44.72316, -93.28736)
    private val base = GeoPoint(44.72490, -93.28403)

    @Before fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        LocationHub.resetForTest()
        AppPrefs.setLidar(app, BuckHill.Lidar.USGS_2022); AppPrefs.setSideBySide(app, false)
        AppPrefs.setCalibration(app, ArCalibration.DEFAULT); AppPrefs.setSeeThroughReport(app, emptyMap())
        TerrainRepository.clearMemoryForTest()
        TerrainRepository.fetcher = { throw java.io.IOException("offline (test)") }
        SkiMapRepository.fetcher = { throw java.net.UnknownHostException("overpass-api.de") }
        SkiMapRepository.resetForTest(); SkiMapRepository.cacheFile(app).delete()
        Storage.coursesDir(app).deleteRecursively(); Storage.selectCourse(app, null)
        ArStatus.last = null
    }

    @After fun tearDown() {
        AppPrefs.setCalibration(app, ArCalibration.DEFAULT); AppPrefs.setSideBySide(app, false); LocationHub.resetForTest()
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

    /** A straight 10-gate course from the summit to the base, saved like the Course Creator does. */
    private fun savedCourse(): java.io.File {
        val gates = (0 until 10).map { i ->
            val t = (i + 1) / 11.0
            GeoGate(GeoPoint(summit.lat + t * (base.lat - summit.lat) + (if (i % 2 == 0) 1 else -1) * 0.00003, summit.lon + t * (base.lon - summit.lon)),
                if (i % 2 == 0) GateColor.RED else GateColor.BLUE)
        }
        val f = Storage.saveCourse(app, GeoCourse("AR tools test", gates, start = summit, finish = base))
        Storage.selectCourse(app, f)
        return f
    }

    @Test fun calibrationIsAdjustedSavedAndUsedByTheArPreview() {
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

        // The AR Preview applies it: narrower FOV, viewpoint 3 m back, shift/roll passed to the renderer.
        val f = savedCourse()
        val ar = Robolectric.buildActivity(ArPreviewActivity::class.java,
            Intent(app, ArPreviewActivity::class.java).putExtra(HillMapActivity.EXTRA_COURSE_FILE, f.name)).setup().get()
        waitFor("terrain") { ar.terrain.loaded }
        ar.rebuild()
        val r = ar.result!!
        assertEquals(AppPrefs.calibration, r.frame.calibration)
        assertEquals(AppPrefs.calibration.scaledFovYDeg(23.5f), r.frame.fovYDeg, 0.1f)
        val vp = ar.viewpoint!!.pos
        assertEquals(3.0, kotlin.math.hypot(r.eye.east - vp.east, r.eye.north - vp.north), 1e-6)
        // Auto pitch: aimed at the visible gates below, not the fixed −6°.
        assertTrue("pitch ${ar.pitch}", ar.pitch < -2.0 && ar.pitch != -6.0)

        // Reset: back to defaults, saved.
        c.reset(confirm = false)
        assertTrue(AppPrefs.calibration.isDefault); assertTrue(c.working.isDefault)
    }

    @Test fun diagnosticsReportOnlyWhatAndroidAndTheAppReport() {
        val f = savedCourse()
        val ar = Robolectric.buildActivity(ArPreviewActivity::class.java,
            Intent(app, ArPreviewActivity::class.java).putExtra(HillMapActivity.EXTRA_COURSE_FILE, f.name)).setup().get()
        waitFor("terrain") { ar.terrain.loaded }
        ar.rebuild()
        assertNotNull(ArStatus.last)
        ar.findViewById<View>(R.id.btnArDiagnostics).performClick()
        assertEquals(ArDiagnosticsActivity::class.java.name, shadowOf(ar).nextStartedActivity.component!!.className)

        val d = Robolectric.buildActivity(ArDiagnosticsActivity::class.java).setup().get()
        val rep = d.reportText()
        listOf("GLASSES / DISPLAYS (Android DisplayManager)", "Display 0", "built-in", "not readable by this app",
            "RENDERING (this app)", "pure black", "TRACKING", "not used by this Android app", "World-locked gates", "no: needs 6DoF",
            "Spatial anchors", "LOCATION AND COMPASS", "CURRENT AR VIEWPOINT", "Start", "AR tools test", "map (course file)",
            "SEE-THROUGH CHECK (reported by you, not measured)", "Not answered yet.", "Unity viewer (3DoF)", "not installed",
        ).forEach { assertTrue("missing \"$it\" in\n$rep", rep.contains(it)) }
        // Never invents a glasses connection or tracking.
        listOf("XREAL Air 2 connected", "6DoF: yes", "world-locked: yes", "head tracking: active").forEach { assertFalse(it, rep.contains(it, ignoreCase = true)) }
        assertTrue(rep.contains("Separate glasses display") && rep.contains("no (glasses absent, or mirroring"))

        // The user's own observations are stored and shown as such.
        d.answer("black", "pass"); d.answer("red", "fail")
        val rep2 = text(d, R.id.diagReport)
        assertTrue(rep2, Regex("Black transparent +yes").containsMatchIn(rep2))
        assertTrue(rep2, Regex("Red visible +NO").containsMatchIn(rep2))
        assertTrue(rep2, Regex("Both eyes +not answered").containsMatchIn(rep2))
        assertEquals("pass", AppPrefs.seeThroughReport(app)["black"])
    }

    @Test fun inspectionOpensFromTheArPreviewAndStepsThroughTheGates() {
        val f = savedCourse()
        val ar = Robolectric.buildActivity(ArPreviewActivity::class.java,
            Intent(app, ArPreviewActivity::class.java).putExtra(HillMapActivity.EXTRA_COURSE_FILE, f.name)).setup().get()
        ar.findViewById<View>(R.id.btnArInspect).performClick()
        val i = shadowOf(ar).nextStartedActivity
        assertEquals(HillMapActivity::class.java.name, i.component!!.className)
        assertTrue(i.getBooleanExtra(HillMapActivity.EXTRA_INSPECT, false))

        val m = Robolectric.buildActivity(HillMapActivity::class.java, i).setup().get()
        waitFor("terrain") { m.terrain.loaded }
        assertTrue(m.previewing)
        assertEquals(CourseInspection.View.OVERVIEW, m.inspectMode)
        // Built-in run lines: the gates are checked against them.
        assertTrue(text(m, R.id.inspectText), text(m, R.id.inspectText).let { it.contains("on mapped runs") || it.contains("Outside mapped runs") })
        m.findViewById<View>(R.id.btnInspectNext).performClick()
        assertEquals(CourseInspection.View.GATE, m.inspectMode); assertEquals(0, m.inspectGate); assertEquals(0, m.selected)
        assertTrue(text(m, R.id.inspectText), text(m, R.id.inspectText).startsWith("Gate 1 of 10 · red"))
        m.findViewById<View>(R.id.btnInspectNext).performClick()
        assertTrue(text(m, R.id.inspectText), text(m, R.id.inspectText).startsWith("Gate 2 of 10 · blue"))
        m.findViewById<View>(R.id.btnInspectPrev).performClick(); m.findViewById<View>(R.id.btnInspectPrev).performClick()
        assertEquals(9, m.inspectGate) // wraps to the last gate
        m.inspectView(CourseInspection.View.FROM_FINISH)
        assertFalse(m.orbit)
        assertEquals(CourseInspection.camera(CourseInspection.View.FROM_FINISH, m.course.gates.map { m.proj.toLocal(it.point) }, m.start, m.finish)!!.yawDeg, m.camYaw, 1e-9)
    }

    @Test fun unityViewerLauncherIsHonestWhenMissingAndPassesTheCourseWhenInstalled() {
        val f = savedCourse()
        val ar = Robolectric.buildActivity(ArPreviewActivity::class.java,
            Intent(app, ArPreviewActivity::class.java).putExtra(HillMapActivity.EXTRA_COURSE_FILE, f.name)).setup().get()
        ar.openUnityViewer()
        val dlg = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(dlg)
        assertTrue(shadowOf(dlg).title.toString().contains("not installed"))
        assertEquals(null, shadowOf(ar).nextStartedActivity)

        // Pretend the Unity viewer is installed (launcher activity only).
        val cn = ComponentName(ArPreviewActivity.UNITY_PACKAGE, "com.unity3d.player.UnityPlayerActivity")
        val spm = shadowOf(app.packageManager)
        spm.addActivityIfNotPresent(cn)
        spm.addIntentFilterForActivity(cn, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        ar.openUnityViewer()
        val launched = shadowOf(ar).nextStartedActivity
        assertEquals(ArPreviewActivity.UNITY_PACKAGE, launched.component!!.packageName)
        val gpx = launched.getStringExtra(ArPreviewActivity.EXTRA_COURSE_GPX)!!
        val back = Gpx.read(gpx.byteInputStream(), "x").course!!
        assertEquals(10, back.gates.size); assertNotNull(back.start); assertNotNull(back.finish)
        assertEquals(AppPrefs.eyeHeightM.toFloat(), launched.getFloatExtra(ArPreviewActivity.EXTRA_EYE_HEIGHT, 0f), 1e-6f)
    }
}
