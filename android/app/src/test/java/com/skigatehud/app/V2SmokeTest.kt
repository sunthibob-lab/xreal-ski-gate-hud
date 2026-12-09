package com.skigatehud.app

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import org.robolectric.RuntimeEnvironment
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.RecordingService
import com.skigatehud.app.gps.Storage
import com.skigatehud.core.geo.DemoData
import com.skigatehud.core.geo.Geo
import com.skigatehud.core.geo.GeoPoint
import com.skigatehud.core.gps.RecordingState
import com.skigatehud.core.gps.RunStats
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * V2 screens on the JVM with real Android LocationManager plumbing: location
 * fixes are injected through Robolectric's LocationManager shadow, exactly as
 * a GNSS receiver would deliver them, and flow through LocationHub,
 * RunRecorder, the dashboard and storage.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h400dp-land")
class V2SmokeTest {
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
    }

    @After fun tearDown() = LocationHub.resetForTest()

    /** Advance the (paused) main looper and clock by exactly [seconds], in display-frame steps. */
    private fun advance(seconds: Double) {
        var ms = Math.round(seconds * 1000)
        while (ms > 0) { val step = minOf(16L, ms); ShadowLooper.idleMainLooper(step, TimeUnit.MILLISECONDS); ms -= step }
    }

    private fun Activity.text(id: Int) = findViewById<TextView>(id).text.toString()

    private fun Activity.buttonWithText(label: String): Button {
        fun find(v: View): Button? = when {
            v is Button && v.text.toString().equals(label, ignoreCase = true) -> v
            v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
            else -> null
        }
        return find(window.decorView) ?: error("no button '$label'")
    }

    /** Delivers a fix through the LocationManager like a GNSS receiver would. */
    private fun fix(p: GeoPoint, accuracy: Float, speedMps: Float?) {
        val loc = Location(LocationManager.GPS_PROVIDER).apply {
            latitude = p.lat; longitude = p.lon; altitude = p.altM ?: 0.0
            this.accuracy = accuracy
            if (speedMps != null) { speed = speedMps; speedAccuracyMetersPerSecond = 0.3f }
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
        shadowOf(app.getSystemService(LocationManager::class.java)).simulateLocation(loc)
        advance(0.02)
    }

    @Test fun homeShowsDeviceCheckAndModes() {
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        val report = a.deviceReport()
        assertTrue(report, report.contains("GNSS receiver") && report.contains("6DoF / spatial anchors   NO"))
        a.findViewById<Button>(R.id.btnCourseSetup).performClick()
        assertEquals(CourseSetupActivity::class.java.name, shadowOf(a).nextStartedActivity.component!!.className)
        // Live Run left the rail in v5.3 (six tabs); it is still one tap away from Home.
        assertEquals(null, a.findViewById<View>(R.id.navLive))
        a.go(com.skigatehud.app.ui.SectionActivity.Section.LIVE)
        assertEquals(DashboardActivity::class.java.name, shadowOf(a).nextStartedActivity.component!!.className)
        for ((nav, cls) in listOf(R.id.navMountain to com.skigatehud.app.map.MountainActivity::class.java, R.id.navMap to com.skigatehud.app.map.HillMapActivity::class.java,
                R.id.navAr to com.skigatehud.app.glasses.ArPreviewActivity::class.java, R.id.navHistory to RunsActivity::class.java, R.id.navSettings to SettingsActivity::class.java)) {
            a.findViewById<View>(nav).performClick()
            assertEquals(cls.name, shadowOf(a).nextStartedActivity.component!!.className)
        }
    }

    @Test fun dashboardShowsRealGpsRecordsAndSaves() {
        val a = Robolectric.buildActivity(DashboardActivity::class.java).setup().get()
        advance(0.6)
        assertEquals("gps", LocationHub.activeProvider)
        assertEquals("--", a.text(R.id.dashSpeed))
        assertTrue(a.text(R.id.dashGps), a.text(R.id.dashGps).contains("NO FIX"))

        // Standing at the start with a good fix: speed 0 from Doppler, accuracy GOOD.
        fix(start, 4f, 0f)
        assertEquals("0", a.text(R.id.dashSpeed))
        assertTrue(a.text(R.id.dashGps).contains("GOOD"))

        a.findViewById<Button>(R.id.btnRec).performClick()
        assertEquals(RecordingState.RECORDING, LocationHub.recorder.state)
        assertEquals(RecordingService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        assertEquals(a.getString(R.string.dash_pause), a.text(R.id.btnRec))

        // 20 s straight down the hill at 10 m/s (36 km/h), one fix per second.
        for (t in 1..20) { advance(1.0 - 0.02); fix(Geo.destination(start, 170.0, 10.0 * t), 4f, 10f) }
        assertEquals("36", a.text(R.id.dashSpeed))
        // Distance counts from the first recorded fix (t = 1 s) to t = 20 s: 190 m.
        val dist = LocationHub.recorder.distanceM
        assertEquals(190.0, dist, 5.0)
        assertEquals("190 m", a.text(R.id.dashDistance))
        assertEquals(20.0, LocationHub.recorder.elapsedSeconds(SystemClock.elapsedRealtimeNanos()), 0.1)
        assertTrue(a.text(R.id.dashTime), a.text(R.id.dashTime).matches(Regex("0:(19|20)\\.\\d")))

        // Under trees: accuracy 40 m -> clearly insufficient, no speed shown.
        advance(0.98); fix(Geo.destination(start, 170.0, 210.0), 40f, 10f)
        assertEquals("--", a.text(R.id.dashSpeed))
        assertTrue(a.text(R.id.dashGps).contains("INSUFFICIENT"))
        assertTrue(a.text(R.id.dashGpsMessage).contains("too poor"))

        // Pause then stop & save.
        a.findViewById<Button>(R.id.btnRec).performClick()
        assertEquals(RecordingState.PAUSED, LocationHub.recorder.state)
        a.findViewById<Button>(R.id.btnStop).performClick()
        val runs = Storage.listRuns(app)
        assertEquals(1, runs.size)
        val saved = Storage.load(runs[0]).run!!
        assertEquals(21, saved.points.size) // 20 moving fixes + the 40 m one; the fix before START is not recorded
        val stats = RunStats.of(saved)
        assertEquals(dist, stats.distanceM, 0.5)
        assertEquals(36.0, stats.maxSpeedKmh!!, 0.01)
    }

    @Test fun noGnssReceiverIsReported() {
        val lm = app.getSystemService(LocationManager::class.java)
        shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER, false)
        shadowOf(app.packageManager).setSystemFeature(android.content.pm.PackageManager.FEATURE_LOCATION_GPS, false)
        val caps = LocationHub.capabilities(app)
        // Robolectric always lists the gps provider; the feature flag is what a Wi-Fi-only device lacks.
        assertTrue(!caps.gpsFeature)
    }

    @Test fun demoCourseOpensInCourseViewer() {
        val c = Robolectric.buildActivity(CoursesActivity::class.java).setup().get()
        c.buttonWithText("DEMO COURSE").performClick()
        val course = assertNotNull(Storage.selectedCourse(app)).let { Storage.selectedCourse(app)!! }
        assertTrue(course.name.startsWith(DemoData.PREFIX))
        assertEquals(14, course.gates.size)

        val v = Robolectric.buildActivity(CourseViewActivity::class.java).setup().get()
        advance(0.2)
        assertEquals(CourseViewActivity.Mode.OVERVIEW, v.mode)
        v.buttonWithText("LOOK AROUND").performClick(); advance(0.1)
        assertEquals(CourseViewActivity.Mode.LOOK, v.mode)
    }

    @Test fun courseViewHiddenWhileMoving() {
        Storage.selectCourse(app, Storage.saveCourse(app, DemoData.course()))
        val v = Robolectric.buildActivity(CourseViewActivity::class.java).setup().get()
        advance(0.2)
        fix(start, 4f, 0f); advance(0.1)
        assertTrue(!v.movingLock())
        advance(1.0); fix(Geo.destination(start, 170.0, 6.0), 4f, 6f) // 21.6 km/h
        advance(0.1)
        assertTrue(v.movingLock())
    }

    @Test fun demoRunStatsAndReplay() {
        val r = Robolectric.buildActivity(RunsActivity::class.java).setup().get()
        r.buttonWithText("CREATE DEMO RUN (SIMULATED)").performClick()
        val file = Storage.listRuns(app).single()
        val d = Robolectric.buildActivity(RunDetailActivity::class.java,
            Intent(app, RunDetailActivity::class.java).putExtra(RunDetailActivity.EXTRA_FILE, file.absolutePath)).setup().get()
        fun all(v: View): List<String> = when (v) {
            is TextView -> listOf(v.text.toString())
            is ViewGroup -> (0 until v.childCount).flatMap { all(v.getChildAt(it)) }
            else -> emptyList()
        }
        val texts = all(d.window.decorView)
        assertTrue(texts.any { it.contains("SIMULATED DEMO DATA") })
        assertTrue(texts.contains("MAX SPEED"))
        d.buttonWithText("3D REPLAY").performClick()
        val replayIntent = shadowOf(d).nextStartedActivity
        val v = Robolectric.buildActivity(CourseViewActivity::class.java, replayIntent).setup().get()
        advance(0.3)
        assertEquals(CourseViewActivity.Mode.REPLAY, v.mode)
    }
}
