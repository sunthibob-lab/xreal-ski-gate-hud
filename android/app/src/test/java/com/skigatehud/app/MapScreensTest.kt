package com.skigatehud.app

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.map.HillMapActivity
import com.skigatehud.app.map.MountainActivity
import com.skigatehud.app.map.SkiMapRepository
import com.skigatehud.app.map.TrailLayer
import com.skigatehud.app.terrain.TerrainRepository
import com.skigatehud.core.geo.BuckHill
import com.skigatehud.core.geo.BuckHillTrails
import com.skigatehud.core.geo.Enu
import com.skigatehud.core.geo.Polyline
import org.junit.After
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
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The map screens at the Beam Pro's screen size (2400 × 1080 px, landscape; 420 dpi assumed):
 * layout, label placement at several zooms, and screenshots.
 *
 * Robolectric cannot run OpenGL, so the terrain in the screenshots is a SOFTWARE APPROXIMATION of
 * the app's terrain shader (same lighting and contour rules, computed per 4 px block from the same
 * lidar), painted under the app's real views. Everything else (runs, labels, lifts, legend,
 * buttons, cards, panels) is the app's own drawing. Each image says so in its corner.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w914dp-h411dp-land-420dpi")
class MapScreensTest {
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
        repeat(300) { if (a.terrain.ground == null || a.trails.isEmpty() || a.terrain.mesh == null) settle(a, 50) }
        settle(a, 300)
        return a
    }

    private fun overlayOf(v: View): View? =
        if (v.contentDescription == "3D map of Buck Hill") v else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { overlayOf(g.getChildAt(it)) } }

    /** Draws the screen (terrain approximation under the real views). Also runs the overlay's label layout. */
    private fun render(a: HillMapActivity, name: String?): Bitmap {
        settle(a, 200)
        val root = a.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val ov = overlayOf(root)!!
        val loc = IntArray(2); ov.getLocationInWindow(loc)
        if (name != null) {
            c.save(); c.translate(loc[0].toFloat(), loc[1].toFloat()); terrain(a, c, ov.width, ov.height, a.showContours, a.shading); c.restore()
        }
        // The views over it: make the window and section backgrounds clear where the map is.
        val content = (root as ViewGroup).getChildAt(0)
        val saved = root.background
        root.background = null
        clearBackgrounds(root, ov)
        root.draw(c)
        root.background = saved
        if (name != null) {
            val note = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 230, 80); textSize = 11f * a.resources.displayMetrics.density }
            val bg = Paint().apply { color = Color.argb(170, 0, 0, 0) }
            val txt = "Terrain: software approximation of the GL shader · runs, labels, controls: app drawing · ${root.width}×${root.height} px"
            c.drawRect(loc[0].toFloat(), loc[1].toFloat(), loc[0] + note.measureText(txt) + 16f, loc[1] + note.textSize * 1.6f, bg)
            c.drawText(txt, loc[0] + 8f, loc[1] + note.textSize * 1.2f, note)
            FileOutputStream(File(out, "v62_$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        assertTrue(content != null)
        return bmp
    }

    /** Clears backgrounds on the path from the root down to the map (the panels keep theirs). */
    private fun clearBackgrounds(root: View, target: View) {
        var v: View? = target.parent as? View
        while (v != null && v !== root) { v.background = null; v = v.parent as? View }
    }

    /** Same formula as GateRenderer's terrain shader, evaluated on the CPU. */
    private fun terrain(a: HillMapActivity, c: Canvas, w: Int, h: Int, contours: Boolean, shade: Boolean) {
        val g = a.terrain.ground!!
        val sky = HillMapActivity.MAP_SKY
        val step = 4
        val cols = w / step + 1; val rows = h / step + 1
        val elev = Array(rows) { DoubleArray(cols) { Double.NaN } }
        val pts = Array(rows) { arrayOfNulls<Enu>(cols) }
        for (j in 0 until rows) for (i in 0 until cols) {
            val e = a.groundAt((i * step).toFloat(), (j * step).toFloat()) ?: continue
            val z = g.elevationAt(e) ?: continue
            elev[j][i] = z; pts[j][i] = e
        }
        val p = Paint()
        fun mix(x: Double, y: Double, t: Double) = x + (y - x) * t
        fun smooth(e0: Double, e1: Double, x: Double): Double { val t = ((x - e0) / (e1 - e0)).coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }
        for (j in 0 until rows) for (i in 0 until cols) {
            val e = pts[j][i]
            var r: Double; var gg: Double; var b: Double
            if (e == null) { r = sky[0].toDouble(); gg = sky[1].toDouble(); b = sky[2].toDouble() } else {
                val h0 = g.elevationAt(e)!!
                val gx = ((g.elevationAt(Enu(e.east + 1.5, e.north)) ?: h0) - (g.elevationAt(Enu(e.east - 1.5, e.north)) ?: h0)) / 3.0
                val gn = ((g.elevationAt(Enu(e.east, e.north + 1.5)) ?: h0) - (g.elevationAt(Enu(e.east, e.north - 1.5)) ?: h0)) / 3.0
                val l = sqrt(gx * gx + 1 + gn * gn)
                val nx = -gx / l; val ny = 1 / l; val nz = gn / l
                val steep = 1 - ny
                val d1 = max(0.0, (-0.5 * nx + 0.707 * ny - 0.5 * nz) / sqrt(0.25 + 0.5 + 0.25))
                val l2 = sqrt(0.35 * 0.35 + 0.81 + 0.0625)
                val d2 = max(0.0, (0.35 * nx + 0.9 * ny + 0.25 * nz) / l2)
                val lit = (d1 / 0.707 * 0.78 + d2 * 0.22).coerceIn(0.0, 1.15)
                val k = smooth(0.15, 1.0, lit); val m = 0.92 + 0.08 * lit
                r = mix(0.50, 0.96, k) * m; gg = mix(0.58, 0.97, k) * m; b = mix(0.72, 0.99, k) * m
                val st = smooth(0.06, 0.32, steep)
                r = mix(r, r * 0.82, st); gg = mix(gg, gg * 0.88, st); b = mix(b, b * 0.97, st)
                if (!shade) { r = 0.96 * 0.93; gg = 0.97 * 0.93; b = 0.99 * 0.93 }
                if (contours) {
                    val right = elev[j].getOrNull(i + 1) ?: Double.NaN; val down = elev.getOrNull(j + 1)?.get(i) ?: Double.NaN
                    fun crosses(o: Double, iv: Double) = !o.isNaN() && floor(h0 / iv) != floor(o / iv)
                    val ink = when { crosses(right, 25.0) || crosses(down, 25.0) -> 0.62; crosses(right, 5.0) || crosses(down, 5.0) -> 0.30; else -> 0.0 }
                    r = mix(r, 0.36, ink); gg = mix(gg, 0.33, ink); b = mix(b, 0.36, ink)
                }
            }
            p.color = Color.rgb((r * 255).toInt().coerceIn(0, 255), (gg * 255).toInt().coerceIn(0, 255), (b * 255).toInt().coerceIn(0, 255))
            c.drawRect((i * step).toFloat(), (j * step).toFloat(), ((i + 1) * step).toFloat(), ((j + 1) * step).toFloat(), p)
        }
    }

    /**
     * Every label: on screen, not overlapping another, attached to its own run (on the line, or a
     * leader line to it); every named run with a visible line has one.
     */
    private fun checkLabels(a: HillMapActivity, what: String, requireAll: Boolean = true): TrailLayer.LabelLayout {
        render(a, null)
        val l = a.lastLabels!!
        val d = a.resources.displayMetrics.density
        for (i in l.placed.indices) for (j in i + 1 until l.placed.size)
            assertFalse("$what: '${l.placed[i].text}' overlaps '${l.placed[j].text}'", l.placed[i].intersects(l.placed[j], 0f))
        val byKey = a.trails.associateBy { it.key }
        val sm = a.screenMath()!!
        for (b in l.placed.filter { !it.lift }) {
            val t = byKey[b.key]!!
            val ax = if (b.hasLeader) b.anchorX else b.cx; val ay = if (b.hasLeader) b.anchorY else b.cy
            val dist = t.lines.flatMap { Polyline.resample(it, 3.0) }.mapNotNull { e -> sm.project(e.east.toFloat(), (a.terrain.ground!!.heightAt(e) ?: 0.0).toFloat() + 0.3f, -e.north.toFloat()) }
                .minOf { hypot((it.x - ax).toDouble(), (it.y - ay).toDouble()) }
            assertTrue("$what: label '${b.text}' is ${dist / d} dp from its run", dist < 14 * d + if (b.hasLeader) 0f else b.h)
        }
        if (requireAll && l.missing.isNotEmpty()) render(a, "FAIL_" + what.replace(' ', '_'))
        if (requireAll) assertTrue("$what: no place for ${l.missing}", l.missing.isEmpty())
        return l
    }

    @Test fun mountainFullViewLabelsEveryRunAndUsesTheScreen() {
        val a = open(MountainActivity::class.java)
        // The map fills the screen: no side panel until the run browser is opened.
        assertFalse(a.panelOpen)
        val ov = overlayOf(a.window.decorView)!!
        assertEquals(a.window.decorView.width, ov.width)
        assertTrue("map ${ov.height} of ${a.window.decorView.height}", ov.height > a.window.decorView.height * 0.8)
        // The camera is over the lidar terrain (no view of the data from outside it).
        assertTrue(a.camDist < 900)

        val named = a.trails.filter { it.name != null }
        val l3 = checkLabels(a, "3D full view")
        assertEquals(named.map { it.label }.sorted(), l3.placed.filter { !it.lift }.map { a.trails.first { t -> t.key == it.key }.label }.sorted())
        render(a, "mountain_3d_full")

        a.set2D(true); a.resetCamera(); settle(a)
        val l2 = checkLabels(a, "2D full view")
        assertEquals(named.size, l2.placed.count { !it.lift })
        render(a, "mountain_2d_full")

        // Zoomed in and out.
        a.zoomBy(0.55); settle(a); checkLabels(a, "2D zoomed in"); render(a, "mountain_2d_zoom")
        a.set2D(false); a.resetCamera(); a.zoomBy(1.3); settle(a); checkLabels(a, "3D zoomed out")
        a.resetCamera(); a.rotateBy(60.0); settle(a); checkLabels(a, "3D rotated")
    }

    @Test fun everyRunCloseUpIsHighlightedAndLabelled() {
        val a = open(MountainActivity::class.java)
        for (t in a.trails.filter { it.name != null }) {
            a.selectTrail(t, zoom = true); settle(a)
            val l = checkLabels(a, "close-up ${t.label}", requireAll = false)
            assertTrue("${t.label}: selected label missing", l.placed.any { it.key == t.key })
            assertEquals(View.VISIBLE, a.findViewById<View>(R.id.runCard).visibility)
        }
        a.selectTrailByName("Milk Run"); settle(a); render(a, "mountain_closeup_milk_run")
        a.selectTrailByName("Little Jibber"); settle(a); render(a, "mountain_closeup_little_jibber")
        a.backToFullMap(); settle(a)
        assertEquals(null, a.selectedTrail)
    }

    @Test fun browserFullScreenAndControls() {
        val a = open(MountainActivity::class.java)
        // Run browser beside the map.
        a.findViewById<View>(R.id.btnMapPanel).performClick(); settle(a)
        assertTrue(a.panelOpen)
        a.findViewById<android.widget.EditText>(R.id.trailSearch).setText("way"); settle(a)
        a.selectTrailByName("Warner's Way"); settle(a)
        checkLabels(a, "browser open", requireAll = false)
        render(a, "mountain_browser")
        a.findViewById<android.widget.EditText>(R.id.trailSearch).setText("")
        a.findViewById<View>(R.id.btnMapPanel).performClick(); a.backToFullMap(); settle(a)
        assertFalse(a.panelOpen)
        // Layers card and toggles.
        a.findViewById<View>(R.id.btnMapLayers).performClick(); settle(a)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.mapLayersCard).visibility)
        checkLabels(a, "layers card open")
        render(a, "mountain_layers")
        a.findViewById<View>(R.id.btnMapLayers).performClick()
        // Full screen: navigation bar and panel gone, the map gets the whole display.
        a.findViewById<View>(R.id.btnMapFullscreen).performClick(); settle(a)
        assertTrue(a.fullScreenMap)
        val ov = overlayOf(a.window.decorView)!!
        assertEquals(a.window.decorView.height, ov.height)
        a.resetCamera(); settle(a)
        checkLabels(a, "full screen")
        render(a, "mountain_fullscreen")
        a.findViewById<View>(R.id.btnMapFullscreen).performClick(); settle(a)
        assertFalse(a.fullScreenMap)
        // GPS: no position → a short status, the map still works.
        val gps = a.findViewById<android.widget.TextView>(R.id.mapGpsChip).text.toString()
        assertTrue(gps, gps.startsWith("○") && gps.length < 45)
    }

    @Test fun courseCreatorKeepsItsPanelAndShowsTheTrailMap() {
        val a = open(HillMapActivity::class.java)
        assertTrue(a.panelOpen)
        checkLabels(a, "creator with panel")
        render(a, "creator_panel")
        a.findViewById<View>(R.id.btnMapPanel).performClick(); settle(a)
        assertFalse(a.panelOpen)
        a.resetCamera(); settle(a)
        checkLabels(a, "creator panel folded")
        a.selectTrailByName("Crossroads"); a.buildOnTrail(a.selectedTrail!!)
        repeat(200) { if (a.course.gates.isEmpty() || a.routing) settle(a, 50) }
        assertTrue(a.course.gates.isNotEmpty())
        settle(a)
        render(a, "creator_course_on_crossroads")
    }

    @Test @Config(qualifiers = "w411dp-h914dp-port-420dpi")
    fun portraitStacksTheMapAboveThePanel() {
        val a = open(HillMapActivity::class.java)
        val ov = overlayOf(a.window.decorView)!!
        // Full width; the panel goes below instead of squeezing the map into a narrow strip.
        assertEquals(a.window.decorView.width, ov.width)
        assertTrue(ov.height > a.window.decorView.height * 0.45)
        checkLabels(a, "portrait creator", requireAll = false)
        render(a, "creator_portrait")
        val m = open(MountainActivity::class.java)
        checkLabels(m, "portrait mountain")
        render(m, "mountain_portrait")
    }

    @Test fun catalogueNamesAreWhatTheLabelsSay() {
        val a = open(MountainActivity::class.java)
        val l = checkLabels(a, "names")
        for (b in l.placed.filter { !it.lift }) {
            val t = a.trails.first { it.key == b.key }
            t.trail?.let { assertTrue(b.text, b.text.endsWith(it.name)) }
            if (t.rating == BuckHillTrails.Rating.BLACK) assertTrue(b.text.startsWith("◆"))
        }
    }
}
