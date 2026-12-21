package com.skigatehud.app

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.map.HillMapActivity
import com.skigatehud.app.map.MountainActivity
import com.skigatehud.app.map.SkiMapRepository
import com.skigatehud.app.terrain.TerrainRepository
import com.skigatehud.core.geo.BuckHill
import org.junit.After
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * Map v7: the 2D trail map (drawn entirely on the CPU, so these screenshots are the app's real
 * output), run selection and search in 2D, mode switching. Beam Pro landscape size.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w914dp-h411dp-land-420dpi")
class MapV7Test {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val out = File("build/screenshots").apply { mkdirs() }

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

    @After fun tearDown() = LocationHub.resetForTest()

    private fun settle(a: Activity, ms: Int = 400) {
        repeat(ms / 16) { Thread.sleep(2); ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS) }
        a.window.decorView.apply {
            measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            layout(0, 0, width, height)
        }
    }

    private fun <T : HillMapActivity> open(cls: Class<T>): T {
        val a = Robolectric.buildActivity(cls).setup().get()
        settle(a, 900)
        repeat(300) { if (a.terrain.ground == null || a.trails.isEmpty()) settle(a, 50) }
        settle(a, 300)
        return a
    }

    private fun to2D(a: HillMapActivity) {
        a.set2D(true); a.resetCamera()
        repeat(400) { if (a.liftEnds.isEmpty()) settle(a, 50) }
        settle(a, 300)
    }

    private fun shot(a: Activity, name: String) {
        settle(a, 200)
        val root = a.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        FileOutputStream(File(out, "v7_$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun trailMap2D() {
        val a = open(MountainActivity::class.java)
        to2D(a)
        assertTrue(a.view2D)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.mapBase2D).visibility)
        shot(a, "2d_full")
        assertTrue(a.selectTrailByName("Milk Run"))
        settle(a, 400)
        shot(a, "2d_milk_run")
        a.backToFullMap(); settle(a)
        a.set2D(false); settle(a)
        assertEquals(View.GONE, a.findViewById<View>(R.id.mapBase2D).visibility)
    }

    private fun text(a: Activity, id: Int) = a.findViewById<TextView>(id).text.toString()

    /** Share of the run's line points that are on screen in the current view. */
    private fun onScreen(a: HillMapActivity, t: com.skigatehud.app.map.DrawnTrail): Double {
        val sm = a.screenMath()!!; val ov = a.findViewById<View>(R.id.mapBase2D)
        val pts = t.lines.flatten()
        return pts.count { p -> sm.project(p.east.toFloat(), 0f, (-p.north).toFloat())?.let { it.x in 0f..ov.width.toFloat() && it.y in 0f..ov.height.toFloat() } == true }.toDouble() / pts.size
    }

    @Test fun everyRunCanBeSelectedIn2D() {
        val a = open(MountainActivity::class.java)
        to2D(a)
        assertTrue(a.trails.size >= 15)
        for (t in a.trails) {
            a.animated { a.selectTrail(t) }
            settle(a, 600) // the 0.45 s glide finishes
            assertEquals(t.key, a.selectedTrail!!.key)
            assertTrue(a.view2D)
            assertEquals(View.VISIBLE, a.findViewById<View>(R.id.runCard).visibility)
            if (t.name != null) assertEquals(t.name, text(a, R.id.runCardTitle))
            val where = text(a, R.id.runCardWhere)
            assertTrue("${t.name}: $where", where.contains("side of the ski area") || where.startsWith("Centre of the ski area"))
            assertTrue("${t.name}: $where", where.contains("above sea level"))
            val share = onScreen(a, t)
            assertTrue("${t.name ?: t.key} only ${(share * 100).toInt()} % on screen", share > 0.95)
        }
        a.backToFullMap(); settle(a)
        assertEquals(null, a.selectedTrail)
    }

    @Test fun searchAndListWorkIn2D() {
        val a = open(MountainActivity::class.java)
        to2D(a)
        if (!a.panelOpen) { a.findViewById<View>(R.id.btnMapPanel).performClick(); settle(a) }
        a.findViewById<EditText>(R.id.trailSearch).setText("milk"); settle(a)
        val list = a.findViewById<LinearLayout>(R.id.trailList)
        assertEquals(1, list.childCount)
        val before = a.camDist
        list.getChildAt(0).performClick(); settle(a, 700)
        assertEquals("Milk Run", a.selectedTrail!!.name)
        assertTrue("zoomed in: ${a.camDist} < $before", a.camDist < before)
        assertTrue(a.view2D)
        assertTrue(onScreen(a, a.selectedTrail!!) > 0.95)
        shot(a, "2d_search_milk_run")
        a.findViewById<EditText>(R.id.trailSearch).setText("")
    }

    @Test fun zoomRotateAndResetGlideIn2D() {
        val a = open(MountainActivity::class.java)
        to2D(a)
        val d0 = a.camDist; val y0 = a.camYaw
        a.findViewById<View>(R.id.btnMapZoomIn).performClick()
        settle(a, 100)
        assertTrue("mid-glide", a.camDist < d0 && a.camDist > d0 * 0.75 + 0.5)
        settle(a, 600)
        assertEquals(d0 * 0.75, a.camDist, 0.5)
        a.findViewById<View>(R.id.btnMapRotateRight).performClick(); settle(a, 700)
        assertEquals(y0 + 20, a.camYaw, 0.01)
        shot(a, "2d_rotated")
        a.findViewById<View>(R.id.btnMapReset).performClick(); settle(a, 700)
        assertEquals(HillMapActivity.MAP_2D_YAW, ((a.camYaw % 360) + 360) % 360, 0.01)
        assertEquals(d0, a.camDist, 1.0)
        // 2D <-> 3D keeps working.
        a.findViewById<View>(R.id.btnMap2D).performClick(); settle(a, 700)
        assertFalse(a.view2D)
        assertEquals(View.GONE, a.findViewById<View>(R.id.mapBase2D).visibility)
        a.findViewById<View>(R.id.btnMap2D).performClick(); settle(a, 700)
        assertTrue(a.view2D)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.mapBase2D).visibility)
    }

    @Test fun offlineDataStatusSaysWhatIsOnTheDevice() {
        val a = open(MountainActivity::class.java)
        to2D(a)
        a.findViewById<View>(R.id.btnMapLayers).performClick(); settle(a)
        val s = text(a, R.id.mapOfflineStatus)
        assertTrue(s, s.contains("Terrain: built into the app"))
        assertTrue(s, s.contains("Runs & lifts: built into the app"))
        assertTrue(s, s.contains("OpenStreetMap data as of 2026-12-"))
        assertTrue(s, s.contains("2D map: drawn on the device"))
        assertTrue(s, s.contains("Saved courses: 0 on this device"))
        assertTrue(s, s.contains("Updates: not checked yet"))
        shot(a, "2d_offline_status")
        // Offline: the check fails politely and nothing is lost.
        val runs = a.trails.size
        a.findViewById<View>(R.id.btnMapCheckUpdates).performClick()
        repeat(100) { if (SkiMapRepository.state.loading) settle(a, 50) }
        settle(a)
        val after = text(a, R.id.mapOfflineStatus)
        assertTrue(after, after.contains("Update check failed: no internet connection"))
        assertEquals(runs, a.trails.size)
        assertNotNull(a.selectTrailByName("Milk Run"))
    }

    @Test fun courseOnARunIn2D() {
        val a = open(HillMapActivity::class.java)
        to2D(a)
        assertTrue(a.selectTrailByName("Crossroads"))
        a.buildOnTrail(a.selectedTrail!!)
        repeat(200) { if (a.course.gates.isEmpty() || a.routing) settle(a, 50) }
        assertTrue(a.course.gates.isNotEmpty())
        assertEquals("Crossroads", a.routeTrail!!.name)
        assertTrue(a.view2D)
        assertEquals("Crossroads", a.selectedTrail!!.name) // still highlighted under the course
        assertEquals(View.GONE, a.findViewById<View>(R.id.runCard).visibility) // card closed for the course
        a.resetCamera(); settle(a, 300)
        shot(a, "2d_course_on_crossroads")
        a.save("Crossroads v7 test"); settle(a)
        assertEquals(1, Storage.listCourses(app).size)
    }
}
