package com.skigatehud.app

import android.app.Application
import android.content.Intent
import android.view.View
import android.widget.TextView
import com.skigatehud.app.glasses.ArPreviewActivity
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.map.HillMapActivity
import com.skigatehud.app.map.MountainActivity
import com.skigatehud.app.map.SkiMapRepository
import com.skigatehud.app.terrain.TerrainRepository
import com.skigatehud.core.GateColor
import com.skigatehud.core.geo.BuckHill
import com.skigatehud.core.geo.CourseGenerator
import com.skigatehud.core.geo.GeoPoint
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/**
 * v5.3 workflow on the real built-in Buck Hill data: 3D Mountain → pick start → Course Creator →
 * finish → preset → generate → preview → save → reload → AR preview; and the terrain-source setting.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h400dp-land")
class CourseGeneratorWorkflowTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val summit = GeoPoint(44.72316, -93.28736)
    private val base = GeoPoint(44.72490, -93.28403)

    @Before fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        LocationHub.resetForTest()
        AppPrefs.setLidar(app, BuckHill.Lidar.USGS_2022); AppPrefs.setSideBySide(app, false)
        TerrainRepository.clearMemoryForTest()
        TerrainRepository.fetcher = { throw java.io.IOException("offline (test)") }
        SkiMapRepository.fetcher = { throw java.net.UnknownHostException("overpass-api.de") }
        SkiMapRepository.resetForTest(); SkiMapRepository.cacheFile(app).delete()
        Storage.coursesDir(app).deleteRecursively(); Storage.selectCourse(app, null)
    }

    @After fun tearDown() { AppPrefs.setLidar(app, BuckHill.Lidar.USGS_2022); AppPrefs.setSideBySide(app, false); LocationHub.resetForTest() }

    private fun waitFor(what: String, cond: () -> Boolean) {
        repeat(600) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            if (cond()) return
            Thread.sleep(25)
        }
        throw AssertionError("timed out waiting for $what")
    }

    private fun text(a: android.app.Activity, id: Int) = a.findViewById<TextView>(id).text.toString()

    @Test fun mountainToCreatorToPreviewToSaveToArPreview() {
        // 1. 3D Mountain: read the summit, hand it to the Course Creator as the start.
        val m = Robolectric.buildActivity(MountainActivity::class.java).setup().get()
        assertTrue(m.explore)
        waitFor("terrain") { m.terrain.loaded }
        waitFor("contours") { m.showContours && m.terrain.mesh != null }
        m.setProbe(m.proj.toLocal(summit))
        val probe = text(m, R.id.probeText)
        assertTrue(probe, probe.contains("44.72316") && probe.contains("Elevation 369") && probe.contains("Slope"))
        // Built-in OpenStreetMap lines under the official trail-map name and rating.
        assertTrue(probe, probe.contains("Nearest run: Milk Run (expert)") && probe.contains("(mapped line)"))
        m.findViewById<View>(R.id.btnUseAsStart).performClick()
        val handOver = shadowOf(m).nextStartedActivity
        assertEquals(HillMapActivity::class.java.name, handOver.component!!.className)
        assertEquals(summit.lat, handOver.getDoubleExtra(HillMapActivity.EXTRA_START_LAT, 0.0), 1e-6)

        // 2. Course Creator receives the start; set the finish, choose the Slalom preset, generate.
        val a = Robolectric.buildActivity(HillMapActivity::class.java, handOver).setup().get()
        waitFor("terrain") { a.terrain.loaded }
        assertNotNull(a.start)
        a.setFinish(a.proj.toLocal(base))
        a.applyDifficulty(CourseGenerator.Difficulty.SLALOM)
        a.generate()
        waitFor("gates") { a.course.gates.isNotEmpty() && !a.routing }
        val gates = a.course.gates
        assertTrue("${gates.size} gates", gates.size >= 10)
        gates.forEachIndexed { i, g ->
            assertEquals(if (i % 2 == 0) GateColor.RED else GateColor.BLUE, g.color)
            assertTrue(BuckHill.contains(g.point)); assertNotNull(g.point.altM)
        }
        assertTrue(gates.first().point.altM!! > gates.last().point.altM!! + 40)
        assertTrue(text(a, R.id.terrainCheckText), text(a, R.id.terrainCheckText).contains("Ski-terrain check"))
        // Gate width and a shorter course.
        a.stepGateWidth(1.0)
        assertEquals(5.0, a.course.gates.first().widthM, 1e-9)
        a.stepLength(-1)
        waitFor("shorter course") { a.lengthTarget != null && a.course.gates.isNotEmpty() }

        // 3. Preview before saving: every gate with coordinates, start, finish, drop, spacing.
        a.findViewById<View>(R.id.btnMapSave).performClick()
        assertTrue(a.previewing && a.orbit)
        val table = text(a, R.id.previewTable)
        assertEquals(a.course.gates.size + 2, table.lines().size)
        assertTrue(table, table.contains(" S  start 44.7") && table.contains(" F  finish 44.72"))
        assertNotNull(a.findViewById<View>(R.id.btnConfirmSave))
        a.closePreview()
        a.save("Workflow test")
        val file = Storage.selectedCourseFile(app)!!
        val loaded = Storage.loadCourse(file)!!
        assertEquals(a.course.gates.size, loaded.gates.size)
        assertEquals(a.course.gates[3].point.lat, loaded.gates[3].point.lat, 1e-7)
        assertEquals(5.0, loaded.gates[0].widthM, 1e-9)

        // 4. AR preview: head-relative, gates from the start viewpoint, black background only.
        val ar = Robolectric.buildActivity(ArPreviewActivity::class.java,
            Intent(app, ArPreviewActivity::class.java).putExtra(HillMapActivity.EXTRA_COURSE_FILE, file.name)).setup().get()
        waitFor("terrain") { ar.terrain.loaded }
        ar.rebuild()
        assertEquals(loaded.gates.size + 2, ar.viewpoints.size)
        assertEquals("Start", ar.viewpoint!!.label)
        val r = ar.result!!
        assertTrue(r.frame.boxes.isNotEmpty())
        assertEquals(null, r.frame.terrain)
        // The line now follows the mapped run (built-in OSM data): from the summit the convex
        // rollover hides most gates below, and the preview says so instead of drawing them.
        assertTrue(r.gates.joinToString { "${it.inView}/${it.hiddenBySlope}" }, r.gates.count { it.inView } >= 3)
        assertTrue(r.gates.count { it.inView && !it.hiddenBySlope } >= 1)
        assertTrue(text(ar, R.id.arModeText).contains("HEAD-RELATIVE"))
        assertEquals(ArPreviewActivity::class.java.getDeclaredMethod("getTracking").invoke(ar).toString(), "HEAD_RELATIVE")
        ar.stepViewpoint(1)
        assertEquals("Gate 1", ar.viewpoint!!.label)
        // Optional side-by-side stereo.
        AppPrefs.setSideBySide(app, true); ar.rebuild()
        assertEquals(ArPreviewActivity.IPD_M, ar.result!!.frame.stereoIpdM)
    }

    @Test fun settingsSwitchesTheTerrainToTheDnrLidar() {
        val s = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        val row = s.findViewById<android.widget.LinearLayout>(R.id.settingsLidar)
        row.getChildAt(1).performClick()
        assertEquals(BuckHill.Lidar.DNR_2011, TerrainRepository.buckHillLidar)
        assertEquals("DNR_2011", app.getSharedPreferences("settings", 0).getString("buckhill_lidar", null))
        TerrainRepository.clearMemoryForTest()
        val a = Robolectric.buildActivity(HillMapActivity::class.java).setup().get()
        waitFor("terrain") { a.terrain.loaded }
        assertTrue(a.terrain.status, a.terrain.status.contains("MN DNR 2011"))
        val top = (a.terrain.ground as com.skigatehud.core.geo.TerrainGround).dem.elevationAt(summit)!!
        assertEquals(369.0, top, 1.0)
    }
}
