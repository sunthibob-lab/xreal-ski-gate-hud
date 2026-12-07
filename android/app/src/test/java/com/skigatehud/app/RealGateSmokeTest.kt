package com.skigatehud.app

import android.app.Application
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.map.HillMapActivity
import com.skigatehud.app.map.SkiMapRepository
import com.skigatehud.app.terrain.TerrainRepository
import com.skigatehud.core.geo.GateSource
import com.skigatehud.core.geo.GateStatus
import com.skigatehud.core.geo.GateSurvey
import com.skigatehud.core.geo.Geo
import com.skigatehud.core.geo.GeoPoint
import com.skigatehud.core.gps.FixSource
import com.skigatehud.core.gps.GpsFix
import com.skigatehud.core.gps.RecordedRun
import com.skigatehud.core.gps.SpeedSource
import com.skigatehud.core.gps.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/**
 * Mapping real gates on the Buck Hill map and reviewing a run against them. Survey results and the
 * GPS track here are SYNTHETIC test values, not measurements.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h400dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RealGateSmokeTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val summit = GeoPoint(44.72316, -93.28736)
    private val base = GeoPoint(44.72490, -93.28403)

    @Before fun setUp() {
        ShadowChoreographer.setPaused(true)
        shadowOf(app).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)
        LocationHub.resetForTest()
        TerrainRepository.clearMemoryForTest()
        TerrainRepository.fetcher = { throw java.io.IOException("offline (test)") }
        SkiMapRepository.fetcher = { throw java.net.UnknownHostException("overpass-api.de") }
        SkiMapRepository.resetForTest()
        Storage.coursesDir(app).deleteRecursively(); Storage.runsDir(app).deleteRecursively(); Storage.selectCourse(app, null)
    }

    private fun waitFor(what: String, cond: () -> Boolean) {
        repeat(600) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            if (cond()) return
            Thread.sleep(25)
        }
        throw AssertionError("timed out waiting for $what")
    }

    private fun View.allText(): String = when (this) {
        is TextView -> text.toString()
        is ViewGroup -> (0 until childCount).joinToString("\n") { getChildAt(it).allText() }
        else -> ""
    }

    @Test fun surveyEstimateAndPlanAreKeptApartThroughEditsAndSaving() {
        val a = Robolectric.buildActivity(HillMapActivity::class.java).setup().get()
        waitFor("terrain") { a.terrain.loaded }
        a.setStart(a.proj.toLocal(summit)); a.setFinish(a.proj.toLocal(base))
        a.generate(); waitFor("generated") { !a.routing && a.course.gates.isNotEmpty() }
        // Generated gates are plans.
        assertTrue(a.course.gates.all { it.status == GateStatus.PLANNED })

        // Re-survey gate 3 on site (synthetic survey result, 1 m from the planned spot).
        val g3 = a.course.gates[2].point
        a.startSurvey(2)
        assertNotNull(a.surveyor)
        a.finishSurvey(Geo.destination(g3, 90.0, 1.0), GateSurvey(20, 3.2, 0.8, 1_700_000_000_000L, 24.0))
        assertNull(a.surveyor)
        assertEquals(GateStatus.VERIFIED, a.course.gates[2].status)
        assertEquals(3.2, a.course.gates[2].uncertaintyM!!, 1e-9)
        assertNotNull("lidar height, not GPS", a.course.gates[2].point.altM)
        assertTrue(a.surveyMessage, a.surveyMessage.contains("Verified on site ±3.2 m"))

        // A new surveyed gate with poor accuracy goes in course order and is not "verified".
        val n = a.course.gates.size
        a.startSurvey(-1)
        a.finishSurvey(Geo.destination(a.course.gates[5].point, 0.0, 3.0), GateSurvey(20, 9.0, 2.0, 1_700_000_000_000L, 30.0))
        assertEquals(n + 1, a.course.gates.size)
        assertEquals(GateStatus.SURVEYED_LOW_ACCURACY, a.course.gates[a.selected].status)
        assertTrue(a.surveyMessage.contains("Too uncertain to count as verified"))

        // Tapping the map adds a real gate as a map estimate; toggling makes it a plan.
        a.addGateAt(a.proj.toLocal(Geo.destination(summit, 135.0, 40.0)))
        assertEquals(GateStatus.MAP_ESTIMATE, a.course.gates[a.selected].status)
        a.toggleSelectedKind()
        assertEquals(GateStatus.PLANNED, a.course.gates[a.selected].status)

        // Dragging the verified gate downgrades it to a map estimate (insertions shift indices: find it).
        val v = a.course.gates.indexOfFirst { it.status == GateStatus.VERIFIED }
        assertTrue(v >= 0)
        val moved = a.proj.toLocal(a.course.gates[v].point).let { com.skigatehud.core.geo.Enu(it.east + 2, it.north) }
        a.moveGate(v, moved)
        assertEquals(GateStatus.MAP_ESTIMATE, a.course.gates[v].status)
        a.select(v)
        a.startSurvey(v); a.finishSurvey(a.proj.toGeo(moved), GateSurvey(22, 2.5, 0.6, 1_700_000_000_000L, 25.0))
        assertEquals(GateStatus.VERIFIED, a.course.gates[v].status)

        val text = a.window.decorView.allText()
        assertTrue(text, text.contains("Survey gate where I stand"))
        assertTrue(text, text.contains("verified on site"))

        // Saved and reopened: sources and survey records are kept.
        a.save("Real gates test")
        val saved = Storage.loadCourse(Storage.listCourses(app).single())!!
        assertEquals(a.course.gates.map { it.source }, saved.gates.map { it.source })
        assertEquals(22, saved.gates[v].survey!!.samples)
    }

    @Test fun runReviewComparesTheTrackWithAChosenCourse() {
        // Course: two surveyed gates 30 m apart heading SE, one map estimate (SYNTHETIC values).
        val sv = GateSurvey(20, 2.5, 0.7, 1_700_000_000_000L, 22.0)
        val g1 = Geo.destination(summit, 135.0, 30.0); val g2 = Geo.destination(summit, 135.0, 60.0); val g3 = Geo.destination(summit, 135.0, 90.0)
        val course = com.skigatehud.core.geo.GeoCourse("Real test", emptyList(), hill = "Buck Hill")
            .withGate(g1, source = GateSource.SURVEYED, survey = sv)
            .withGate(g2, source = GateSource.SURVEYED, survey = sv)
            .withGate(g3, source = GateSource.MAP_ESTIMATE)
        val courseFile = Storage.saveCourse(app, course)
        // SYNTHETIC track 10 m to the side of the line, ±3 m fixes, recorded without a course.
        val pts = (0..60).map { i ->
            val p = Geo.destination(Geo.destination(summit, 135.0, i * 2.0), 45.0, 10.0)
            TrackPoint(GpsFix(1_700_000_000_000L + i * 1000L, i * 1_000_000_000L, p.lat, p.lon, null, 3.0, null, 6.0, null, null, FixSource.GPS), 0, 6.0, SpeedSource.DOPPLER)
        }
        val runFile = Storage.saveRun(app, RecordedRun("Test run", 1_700_000_000_000L, pts, 60.0), null)

        val d = Robolectric.buildActivity(RunDetailActivity::class.java, Intent(app, RunDetailActivity::class.java)
            .putExtra(RunDetailActivity.EXTRA_FILE, runFile.absolutePath)
            .putExtra(RunDetailActivity.EXTRA_COMPARE_COURSE, courseFile.name)).setup().get()
        val cmp = d.comparison!!
        assertEquals(3, cmp.reached)
        assertEquals(10.0, cmp.gates[0].closestM!!, 0.1)
        assertTrue(cmp.gates[0].sideClear)          // 10 m vs 2 × 3.9 m
        assertTrue(!cmp.gates[2].sideClear)         // map estimate: error unknown
        val text = d.window.decorView.allText()
        assertTrue(text, text.contains("TRACK vs COURSE"))
        assertTrue(text, text.contains("chosen for comparison"))
        assertTrue(text, text.contains("cannot tell whether a gate was cleanly passed"))
        assertTrue(text, text.contains("error unknown (map estimate)"))
    }
}
