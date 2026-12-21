package com.skigatehud.app

import android.app.Application
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.map.HillMapActivity
import com.skigatehud.app.map.MountainActivity
import com.skigatehud.app.map.SkiMapRepository
import com.skigatehud.app.terrain.TerrainRepository
import com.skigatehud.core.geo.BuckHill
import com.skigatehud.core.geo.BuckHillTrails.Rating
import com.skigatehud.core.geo.Polyline
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * v6.1 trail map on the built-in data: official names and ratings over the OSM lines, the
 * searchable run list, the selected-run card, map toggles, 2D/3D, and building a course on a run.
 * (Views and data only: the GL terrain itself is not drawn by Robolectric.)
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h400dp-land")
class TrailMapTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        LocationHub.resetForTest()
        AppPrefs.setLidar(app, BuckHill.Lidar.USGS_2022)
        TerrainRepository.clearMemoryForTest()
        TerrainRepository.fetcher = { throw java.io.IOException("offline (test)") }
        SkiMapRepository.fetcher = { throw java.net.UnknownHostException("overpass-api.de") }
        SkiMapRepository.resetForTest(); SkiMapRepository.cacheFile(app).delete()
        Storage.coursesDir(app).deleteRecursively(); Storage.selectCourse(app, null)
    }

    @After fun tearDown() { LocationHub.resetForTest() }

    /** Lets a button's 0.45 s camera glide finish (v7). */
    private fun glide() = repeat(50) { org.robolectric.shadows.ShadowLooper.idleMainLooper(16, java.util.concurrent.TimeUnit.MILLISECONDS) }

    private fun waitFor(what: String, cond: () -> Boolean) {
        repeat(600) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            if (cond()) return
            Thread.sleep(25)
        }
        throw AssertionError("timed out waiting for $what")
    }

    private fun text(a: android.app.Activity, id: Int) = a.findViewById<TextView>(id).text.toString()

    private fun rows(a: android.app.Activity): List<String> {
        val box = a.findViewById<LinearLayout>(R.id.trailList)
        return (0 until box.childCount).map { i -> box.getChildAt(i).let { v -> if (v is LinearLayout) (v.getChildAt(0) as TextView).text.toString() else (v as TextView).text.toString() } }
    }

    @Test fun officialNamesRatingsAndSearch() {
        val m = Robolectric.buildActivity(MountainActivity::class.java).setup().get()
        waitFor("trails") { m.trails.isNotEmpty() }
        val byName = m.trails.associateBy { it.name }
        assertEquals(Rating.BLACK, byName["Milk Run"]!!.rating)
        assertEquals(Rating.BLACK, byName["Crossroads"]!!.rating)
        assertEquals(Rating.BLUE, byName["Teacher's Pet"]!!.rating) // OSM says easy; the 2025–26 map says blue
        assertEquals(Rating.BLUE, byName["Redtail Ridge"]!!.rating)
        assertEquals(2, byName["Redtail Ridge"]!!.lines.size) // two OSM ways under one name
        assertNull(byName["Dash's Drop"]) // no OSM line: never drawn at a guessed position
        assertEquals(1, m.trails.count { it.name == null }) // the unnamed run stays unnamed
        assertEquals(10, m.lifts.size)

        // The list holds every run, including the two official runs without a mapped line.
        val all = rows(m)
        assertTrue(all.toString(), all.any { it.endsWith("Milk Run") } && all.any { it.endsWith("Dash's Drop") } && all.any { it.endsWith("Coyote Cutoff") })
        m.findViewById<EditText>(R.id.trailSearch).setText("milk")
        assertEquals(listOf("◆  Milk Run"), rows(m))
        m.findViewById<EditText>(R.id.trailSearch).setText("zzz")
        assertTrue(rows(m).single().startsWith("No run matches"))

        // An unmapped run can't be selected.
        m.findViewById<EditText>(R.id.trailSearch).setText("dash")
        (m.findViewById<LinearLayout>(R.id.trailList).getChildAt(0)).performClick()
        assertNull(m.selectedTrail)

        // Picking a run zooms to it, highlights it and shows its card.
        m.findViewById<EditText>(R.id.trailSearch).setText("milk")
        m.findViewById<LinearLayout>(R.id.trailList).getChildAt(0).performClick()
        glide()
        assertEquals("Milk Run", m.selectedTrail!!.name)
        assertTrue(m.camDist < 700)
        assertEquals(View.VISIBLE, m.findViewById<View>(R.id.runCard).visibility)
        assertEquals("Milk Run", text(m, R.id.runCardTitle))
        waitFor("terrain") { m.terrain.loaded && m.terrain.ground != null }
        m.selectTrail(m.selectedTrail) // refresh the card with the terrain loaded
        val body = text(m, R.id.runCardBody)
        assertTrue(body, body.contains("✓ No. 9 on the official 2025–26 map"))
        assertTrue(body, Regex("Length ≈ 3\\d\\d m · drop ≈ 7\\d m").containsMatchIn(body))
        assertTrue(body, body.contains("drop: lidar, no snow"))
        val facts = m.trailFacts(m.selectedTrail!!)
        assertTrue(facts, Regex("Length ≈ 3\\d\\d m along the mapped line").containsMatchIn(facts))
        assertTrue(facts, Regex("Vertical drop ≈ 7\\d m \\(lidar").containsMatchIn(facts))

        // Back to the full map.
        m.findViewById<View>(R.id.btnRunFullMap).performClick()
        assertNull(m.selectedTrail)
        assertEquals(View.GONE, m.findViewById<View>(R.id.runCard).visibility)
    }

    @Test fun tapOnARunLineSelectsIt() {
        val m = Robolectric.buildActivity(MountainActivity::class.java).setup().get()
        waitFor("trails and terrain") { m.trails.isNotEmpty() && m.terrain.ground != null }
        val t = m.trails.first { it.name == "Rail Yard" }
        m.selectTrail(t, zoom = true); m.selectTrail(null)
        val pts = t.lines.first()
        val mid = Polyline.at(pts, Polyline.length(pts) / 2).first
        val sm2 = m.screenMath()!!
        val p = sm2.project(mid.east.toFloat(), m.terrain.ground!!.heightAt(mid)!!.toFloat(), -mid.north.toFloat())
        assertNotNull(p)
        assertEquals("Rail Yard", m.trailAt(p!!.x, p.y)?.name)
    }

    @Test fun layerTogglesAnd2D() {
        val m = Robolectric.buildActivity(MountainActivity::class.java).setup().get()
        waitFor("trails") { m.trails.isNotEmpty() }
        assertTrue(m.showNames && m.showLifts && m.showContours && m.shading && m.showLegend)
        for (id in listOf(R.id.toggleNames, R.id.toggleLifts, R.id.toggleContours, R.id.toggleShading, R.id.toggleLegend)) m.findViewById<View>(id).performClick()
        assertFalse(m.showNames || m.showLifts || m.showContours || m.shading || m.showLegend)
        assertTrue(text(m, R.id.toggleNames), text(m, R.id.toggleNames) == "Trail names")
        m.findViewById<View>(R.id.toggleNames).performClick()
        assertEquals("✓ Trail names", text(m, R.id.toggleNames))

        assertEquals("2D", text(m, R.id.btnMap2D))
        m.findViewById<View>(R.id.btnMap2D).performClick()
        glide()
        assertTrue(m.view2D)
        assertEquals("3D", text(m, R.id.btnMap2D))
        // v7: the 2D map looks west, so the base area is at the bottom and the runs fill the width.
        assertEquals(HillMapActivity.MAP_2D_YAW, ((m.camYaw % 360) + 360) % 360, 1e-6)
        val pitch = m.camPitch
        m.tiltBy(20.0)
        assertEquals(pitch, m.camPitch, 1e-9) // tilt locked in 2D
        m.findViewById<View>(R.id.btnMap2D).performClick()
        assertFalse(m.view2D)
    }

    @Test fun buildACourseOnARunFromTheMountain() {
        val m = Robolectric.buildActivity(MountainActivity::class.java).setup().get()
        waitFor("trails") { m.trails.isNotEmpty() }
        assertTrue(m.selectTrailByName("Warner's Way"))
        m.findViewById<View>(R.id.btnRunBuild).performClick()
        val handOver = shadowOf(m).nextStartedActivity
        assertEquals(HillMapActivity::class.java.name, handOver.component!!.className)
        val key = handOver.getStringExtra(HillMapActivity.EXTRA_TRAIL)
        assertEquals("trail:Warner's Way", key)

        val a = Robolectric.buildActivity(HillMapActivity::class.java, handOver).setup().get()
        waitFor("course on the run") { a.course.gates.isNotEmpty() && !a.routing }
        assertEquals("Warner's Way", a.routeTrail!!.name)
        val g = a.terrain.ground!!
        assertTrue(g.elevationAt(a.start!!)!! > g.elevationAt(a.finish!!)!! + 40)
        // Every gate stays near that run's mapped line (course width included).
        val lines = a.routeTrail!!.lines
        for (gt in a.course.gates) {
            val d = lines.minOf { Polyline.distanceTo(a.proj.toLocal(gt.point), it) }
            assertTrue("gate ${gt.point} is $d m off Warner's Way", d < 25.0)
        }
        // Picking a spot by hand releases the run.
        a.setFinish(a.finish!!)
        assertNull(a.routeTrail)
    }
}
