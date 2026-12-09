package com.skigatehud.app

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.map.HillMapActivity
import com.skigatehud.app.map.SkiMapRepository
import com.skigatehud.app.terrain.TerrainRepository
import com.skigatehud.core.GateColor
import com.skigatehud.core.geo.BuckHill
import org.junit.After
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
 * The Buck Hill map with the real lidar tiles built into the app (no network): terrain, two-point
 * course generation, gate editing, save / reopen / delete, and OpenStreetMap runs through a fake
 * Overpass server (SYNTHETIC data, not Buck Hill's real runs).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h400dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HillMapSmokeTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        LocationHub.resetForTest()
        TerrainRepository.clearMemoryForTest()
        TerrainRepository.fetcher = { throw java.io.IOException("offline (test)") }
        SkiMapRepository.fetcher = { throw java.net.UnknownHostException("overpass-api.de") }
        SkiMapRepository.resetForTest()
        SkiMapRepository.cacheFile(app).delete()
        Storage.coursesDir(app).deleteRecursively(); Storage.selectCourse(app, null)
    }

    @After fun tearDown() {
        SkiMapRepository.fetcher = { throw java.io.IOException("offline (test)") }
        LocationHub.resetForTest()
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

    private val summit get() = com.skigatehud.core.geo.GeoPoint(44.72316, -93.28736)
    private val base get() = com.skigatehud.core.geo.GeoPoint(44.72490, -93.28403)

    @Test fun mapLoadsBuiltInLidarAndGeneratesASlopeFollowingCourse() {
        val a = Robolectric.buildActivity(HillMapActivity::class.java).setup().get()
        waitFor("terrain") { a.terrain.loaded }
        assertTrue(a.terrain.status, a.terrain.status.contains("USGS 3DEP 1 m lidar"))
        assertTrue(a.terrain.last!!.builtIn)
        assertEquals(369.0, a.terrain.ground!!.elevationAt(a.proj.toLocal(summit))!!, 1.0)
        waitFor("mesh") { a.terrain.mesh != null }
        // Nothing downloaded: the OpenStreetMap extract built into the app is used, and says so.
        waitFor("built-in osm") { a.skiMap.runs.isNotEmpty() }
        var text = a.window.decorView.allText()
        assertTrue(text, text.contains("OpenStreetMap, built in"))

        a.setStart(a.proj.toLocal(summit))
        assertEquals(HillMapActivity.Mode.PICK_FINISH, a.mode)
        a.setFinish(a.proj.toLocal(base))
        waitFor("route") { !a.routing }
        assertTrue(a.route.size > 10)
        assertTrue(a.routeNote!!, a.routeNote!!.startsWith("Follows the terrain"))
        a.generate()
        assertEquals(12, a.course.gates.size)
        assertEquals(GateColor.RED, a.course.gates[0].color)
        assertTrue(a.course.gates.all { it.point.altM != null })
        text = a.window.decorView.allText()
        assertTrue(text, text.contains("Elevation change: 67."))
        assertTrue(text, text.contains("12 gates"))

        // Gate edits: delete, add (inserted in course order), move.
        a.select(3); a.deleteSelected()
        assertEquals(11, a.course.gates.size)
        val g2 = a.proj.toLocal(a.course.gates[2].point)
        a.addGateAt(com.skigatehud.core.geo.Enu(g2.east + 2, g2.north + 2))
        assertEquals(12, a.course.gates.size)
        assertEquals(3, a.selected)
        a.moveGate(0, a.proj.toLocal(a.course.gates[0].point).let { com.skigatehud.core.geo.Enu(it.east + 3, it.north) })
        assertNotNull(a.course.gates[0].point.altM)
        // Colours still alternate after edits.
        a.course.gates.forEachIndexed { i, g -> assertEquals(if (i % 2 == 0) GateColor.RED else GateColor.BLUE, g.color) }

        // Save, reopen in a new screen, delete.
        a.save("Buck test")
        assertTrue(!a.dirty)
        val file = Storage.listCourses(app).single()
        val saved = Storage.loadCourse(file)!!
        assertEquals("Buck test", saved.name); assertEquals(BuckHill.NAME, saved.hill)
        assertNotNull(saved.start); assertNotNull(saved.finish); assertTrue(saved.route.size > 10)
        val b = Robolectric.buildActivity(HillMapActivity::class.java,
            android.content.Intent(app, HillMapActivity::class.java).putExtra(HillMapActivity.EXTRA_COURSE_FILE, file.name)).setup().get()
        assertEquals(12, b.course.gates.size)
        assertEquals(saved.start!!.lat, b.proj.toGeo(b.start!!).lat, 1e-6)
        assertTrue(Storage.deleteCourse(app, file))
        assertTrue(Storage.listCourses(app).isEmpty())
        assertNull(Storage.selectedCourseFile(app))
    }

    @Test fun swappingDirectionWarnsAboutUphill() {
        val a = Robolectric.buildActivity(HillMapActivity::class.java).setup().get()
        waitFor("terrain") { a.terrain.loaded }
        a.setStart(a.proj.toLocal(base)); a.setFinish(a.proj.toLocal(summit))
        a.generate() // waits for the line, then generates
        waitFor("generated") { !a.routing && a.course.gates.isNotEmpty() }
        assertTrue(a.warnings.toString(), a.warnings.any { it.contains("higher than the start") })
        assertTrue(a.window.decorView.allText().contains("Goes uphill"))
        a.swapDirection()
        waitFor("regenerated") { !a.routing }
        assertTrue(a.warnings.toString(), a.warnings.none { it.contains("higher than the start") })
    }

    @Test fun runsAndLiftsComeFromOpenStreetMapAndAreCached() {
        // SYNTHETIC Overpass answer: names are test names, not Buck Hill's.
        SkiMapRepository.fetcher = { q ->
            assertTrue(q.contains("piste:type"))
            """{"osm3s":{"timestamp_osm_base":"2026-01-01T00:00:00Z"},"elements":[
              {"type":"way","id":1,"tags":{"piste:type":"downhill","piste:difficulty":"easy","name":"Test Run"},
               "geometry":[{"lat":44.72316,"lon":-93.28736},{"lat":44.7240,"lon":-93.2857},{"lat":44.72490,"lon":-93.28403}]},
              {"type":"way","id":2,"tags":{"aerialway":"chair_lift","name":"Test Lift"},
               "geometry":[{"lat":44.72490,"lon":-93.28403},{"lat":44.72330,"lon":-93.28720}]}]}"""
        }
        val a = Robolectric.buildActivity(HillMapActivity::class.java).setup().get()
        waitFor("terrain") { a.terrain.loaded }
        waitFor("built-in osm") { a.skiMap.runs.isNotEmpty() }
        a.window.decorView.allText().let { assertTrue(it, it.contains("OpenStreetMap, built in")) }
        a.findViewById<View>(R.id.btnMapStart) // exists
        a.findViewById<View>(R.id.btnMapDownload).performClick()
        waitFor("downloaded osm") { a.skiMap.runs.size == 1 } // replaces the built-in data
        assertEquals("Test Run", a.skiMap.runs[0].name)
        assertEquals(1, a.skiMap.lifts.size)
        assertTrue(SkiMapRepository.cacheFile(app).isFile)
        // Course along the mapped run.
        a.setStart(a.proj.toLocal(summit)); a.setFinish(a.proj.toLocal(base))
        waitFor("route") { !a.routing }
        assertTrue(a.routeNote!!, a.routeNote!!.contains("on mapped runs"))
        // A fresh screen offline reads the cache.
        SkiMapRepository.fetcher = { throw java.net.UnknownHostException("overpass-api.de") }
        SkiMapRepository.resetForTest()
        val b = Robolectric.buildActivity(HillMapActivity::class.java).setup().get()
        waitFor("cached osm") { b.skiMap.runs.size == 1 }
        assertTrue(b.window.decorView.allText().contains("1 runs, 1 lifts · OpenStreetMap"))
    }

    private fun View.findViewsWithText(s: String): List<View> {
        val out = ArrayList<View>(); findViewsWithText(out, s, View.FIND_VIEWS_WITH_TEXT); return out
    }
}
