package com.skigatehud.app

import android.Manifest
import android.app.Activity
import android.app.Application
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.RecordingService
import com.skigatehud.app.gps.Storage
import com.skigatehud.core.geo.DemoData
import com.skigatehud.core.geo.Enu
import com.skigatehud.core.geo.Geo
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.GeoPoint
import com.skigatehud.core.geo.HillSource
import com.skigatehud.core.gps.RecordingState
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.math.hypot

/** The v3 screens (Home, Live Run, Run History, Course Setup) wired to real GPS plumbing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h400dp-land")
class RedesignSmokeTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val start = GeoPoint(47.13, 10.265, 2000.0)

    @Before fun setUp() {
        // Never download terrain in tests.
        com.skigatehud.app.terrain.TerrainRepository.fetcher = { throw java.io.IOException("offline (test)") }
        com.skigatehud.app.terrain.TerrainRepository.clearMemoryForTest()
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        LocationHub.resetForTest()
        HomeActivity.safetyShown = true
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS)
        Storage.runsDir(app).deleteRecursively(); Storage.coursesDir(app).deleteRecursively(); Storage.selectCourse(app, null)
        Storage.setHillName(app, null)
    }

    @After fun tearDown() = LocationHub.resetForTest()

    private fun advance(seconds: Double) {
        var ms = Math.round(seconds * 1000)
        while (ms > 0) { val step = minOf(16L, ms); ShadowLooper.idleMainLooper(step, TimeUnit.MILLISECONDS); ms -= step }
    }

    private fun Activity.text(id: Int) = findViewById<TextView>(id).text.toString()
    private fun Activity.allText(): String {
        fun all(v: View): List<String> = when (v) {
            is TextView -> listOf(v.text.toString())
            is ViewGroup -> (0 until v.childCount).flatMap { all(v.getChildAt(it)) }
            else -> emptyList()
        }
        return all(window.decorView).joinToString("\n")
    }

    private fun fix(p: GeoPoint, accuracy: Float, speedMps: Float?, vAcc: Float = 6f) {
        val loc = Location(LocationManager.GPS_PROVIDER).apply {
            latitude = p.lat; longitude = p.lon; altitude = p.altM ?: 0.0
            this.accuracy = accuracy; verticalAccuracyMeters = vAcc
            if (speedMps != null) { speed = speedMps; speedAccuracyMetersPerSecond = 0.3f }
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
        shadowOf(app.getSystemService(LocationManager::class.java)).simulateLocation(loc)
        advance(0.02)
    }

    private fun courseDownFrom(p: GeoPoint, gates: Int = 8) =
        GeoCourse.generate("Test slalom", p.copy(altM = null), 170.0, gates, 15.0, 3.0).copy(hill = "Test Hill", slopeDeg = 20.0)

    @Test fun homeShowsStatusAndQuickStartRecords() {
        Storage.selectCourse(app, Storage.saveCourse(app, courseDownFrom(start)))
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        advance(0.6)
        assertEquals("Starting GPS…", a.text(R.id.homeGps))
        assertEquals("Test slalom", a.text(R.id.homeCourse))
        assertEquals("0", a.text(R.id.homeRuns))
        assertTrue(a.text(R.id.homeHill), a.text(R.id.homeHill).contains("Test Hill") && a.text(R.id.homeHill).contains("selected course"))
        assertTrue(a.allText().contains("8 gates"))

        fix(start, 4f, 0f)
        assertEquals("GPS good", a.text(R.id.homeGps))
        assertEquals("At your course", a.text(R.id.homeLocation))

        Storage.setHillName(app, "My Hill"); advance(1.0); fix(start, 4f, 0f)
        assertTrue(a.text(R.id.homeHill), a.text(R.id.homeHill).contains("My Hill"))

        a.findViewById<View>(R.id.btnQuickStart).performClick()
        assertEquals(RecordingState.RECORDING, LocationHub.recorder.state)
        assertEquals(RecordingService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        assertEquals(DashboardActivity::class.java.name, shadowOf(a).nextStartedActivity.component!!.className)
    }

    @Test fun approximatePermissionAndNetworkLocationAreNamed() {
        // Network (Wi-Fi/cell) fix while GPS searches: shown as approximate, never recorded.
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        advance(0.6)
        LocationHub.startRecording()
        val net = Location(LocationManager.NETWORK_PROVIDER).apply {
            latitude = start.lat; longitude = start.lon; accuracy = 350f
            time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
        shadowOf(app.getSystemService(LocationManager::class.java)).simulateLocation(net)
        advance(0.6)
        assertEquals("Approximate", a.text(R.id.homeLocation))
        assertTrue(a.allText(), a.allText().contains("Wi-Fi/cell position"))
        assertEquals(0, LocationHub.recorder.live(SystemClock.elapsedRealtimeNanos()).pointCount)
        assertEquals(null, LocationHub.lastFix)
        LocationHub.resetForTest()

        // Approximate-only permission (Android 12+ choice) is detected and named.
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val b = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        advance(0.6)
        assertEquals("Approximate location only", b.text(R.id.homeGps))
        assertEquals(com.skigatehud.core.gps.GpsAction.GRANT_PRECISE, LocationHub.diagnosis(b).action)
    }

    @Test fun liveRunLabelsMeasuredAndEstimatedValues() {
        Storage.selectCourse(app, Storage.saveCourse(app, courseDownFrom(start)))
        val a = Robolectric.buildActivity(DashboardActivity::class.java).setup().get()
        advance(0.6)
        assertEquals("--", a.text(R.id.dashSpeed))
        assertEquals("--", a.text(R.id.dashElevation))
        assertTrue(a.text(R.id.dashProgress).contains("Unknown"))

        fix(start, 4f, 0f)
        a.findViewById<View>(R.id.btnRec).performClick()
        // 15 s down the course line at 8 m/s, losing 3 m of altitude per second.
        for (t in 1..15) {
            advance(0.98)
            fix(Geo.destination(start, 170.0, 8.0 * t).copy(altM = 2000.0 - 3.0 * t), 4f, 8f)
        }
        assertEquals("29", a.text(R.id.dashSpeed))
        val texts = a.allText()
        assertTrue(texts.contains("Measured · GPS Doppler"))
        assertTrue(a.text(R.id.dashAvg), a.text(R.id.dashAvg).toInt() in 25..30)
        assertEquals("≈1955", a.text(R.id.dashElevation))
        assertTrue(texts.contains("GPS altitude ±6 m · estimate"))
        assertTrue(a.text(R.id.dashDescent), a.text(R.id.dashDescent).startsWith("≈"))
        assertTrue(a.text(R.id.dashProgress), a.text(R.id.dashProgress).startsWith("≈ gate") && a.text(R.id.dashProgress).contains("estimate"))

        // Poor GPS: values that depend on the current fix go to "--", progress becomes unknown.
        advance(0.98); fix(Geo.destination(start, 170.0, 128.0), 40f, 8f)
        assertEquals("--", a.text(R.id.dashSpeed))
        assertEquals("--", a.text(R.id.dashElevation))
        assertTrue(a.text(R.id.dashProgress).contains("Unknown"))
        assertTrue(a.text(R.id.dashGps).contains("INSUFFICIENT"))

        // Glasses HUD opens (no presentation display in the test → overlay in this window).
        a.findViewById<View>(R.id.btnGlassesHud).performClick()
        assertTrue(a.hudShowing())

        a.findViewById<View>(R.id.btnStop).performClick()
        val saved = Storage.load(Storage.listRuns(app).single()).run!!
        assertEquals("Test Hill", saved.hill)
        assertEquals("Test slalom", saved.courseName)
    }

    @Test fun historyListsComparesAndShowsBests() {
        val course = DemoData.course()
        val t0 = System.currentTimeMillis() - 86_400_000L
        val r1 = DemoData.run(course, t0, seed = 3).copy(name = "Run morning", hill = "Test Hill")
        val r2 = DemoData.run(course, t0 + 3_600_000L, seed = 4).copy(name = "Run noon", hill = "Test Hill")
        Storage.saveRun(app, r1, course); Storage.saveRun(app, r2, course)

        val a = Robolectric.buildActivity(RunsActivity::class.java).setup().get()
        repeat(200) { if (a.summaries.size < 2) { Thread.sleep(10); advance(0.016) } }
        assertEquals(2, a.summaries.size)
        val texts = a.allText()
        assertTrue(texts.contains("PERSONAL BESTS"))
        assertTrue(texts.contains("Test Hill"))
        assertTrue(texts.contains("DURATION") && texts.contains("DESCENT ≈"))

        a.toggleCompare(a.summaries[0].id); a.toggleCompare(a.summaries[1].id)
        val cmp = a.allText()
        assertTrue(cmp, cmp.contains("Older run (A) → newer run (B)"))
        assertTrue(cmp.contains("Change"))
        assertTrue(cmp.contains("Max speed"))
    }

    @Test fun courseEditorAddsMovesRotatesAndSaves() {
        val a = Robolectric.buildActivity(CourseSetupActivity::class.java).setup().get()
        advance(0.2)
        assertEquals(0, a.course.gates.size)
        for (i in 0 until 5) a.addGateAt(Enu(if (i % 2 == 0) -3.0 else 3.0, -14.0 * i))
        assertEquals(5, a.course.gates.size)
        assertEquals(HillSource.NONE, a.hill.source)
        repeat(10) { a.changeSlope(2.0) } // from 15° default start
        assertEquals(HillSource.USER_SLOPE, a.hill.source)
        assertEquals(33.0, a.course.slopeDeg!!, 0.01)
        repeat(3) { a.changeSlope(-2.0) }
        assertEquals(27.0, a.course.slopeDeg!!, 0.01)

        // Screen <-> hill round trip and gate picking through the real camera.
        advance(0.1)
        val sm = a.screenMath()!!
        val e = Enu(3.0, -14.0)
        val y = a.hill.heightAt(e).toFloat()
        val p = sm.project(e.east.toFloat(), y, -e.north.toFloat())!!
        val g = a.groundAt(p.x, p.y)!!
        assertTrue("ground $g", hypot(g.east - e.east, g.north - e.north) < 0.2)
        val top = sm.project(e.east.toFloat(), y + 1.2f, -e.north.toFloat())!!
        assertEquals(1, a.gateAt(top.x, top.y))

        a.select(1); a.deleteSelected()
        assertEquals(4, a.course.gates.size)
        val before = a.course.bearingDeg!!
        a.rotate(10.0)
        assertEquals((before + 10) % 360, a.course.bearingDeg!!, 0.2)
        a.moveGate(3, Enu(0.0, -60.0))

        // Leaving with unsaved edits asks first instead of losing them.
        a.findViewById<View>(R.id.navHome).performClick()
        assertTrue(org.robolectric.shadows.ShadowDialog.getLatestDialog()?.isShowing == true)
        assertEquals(null, shadowOf(a).nextStartedActivity)
        org.robolectric.shadows.ShadowDialog.getLatestDialog()?.dismiss()

        a.save("Editor course")
        val sel = Storage.selectedCourse(app)!!
        assertEquals("Editor course", sel.name)
        assertEquals(4, sel.gates.size)
        assertEquals(27.0, sel.slopeDeg!!, 0.01)
        assertTrue(!a.dirty)
    }
}
