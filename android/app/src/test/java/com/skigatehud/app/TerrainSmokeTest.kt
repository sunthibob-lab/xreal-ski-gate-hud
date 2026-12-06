package com.skigatehud.app

import android.app.Application
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.terrain.TerrainRepository
import com.skigatehud.core.geo.DemoData
import com.skigatehud.core.geo.Enu
import com.skigatehud.core.geo.HillModel
import com.skigatehud.core.geo.TileId
import com.skigatehud.core.geo.TileMath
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
import java.io.ByteArrayOutputStream
import java.time.Duration
import kotlin.math.floor

/**
 * Terrain in the course editor, with synthetic Terrarium tiles (a plane rising 20° to the east)
 * served by a fake fetcher: no network in tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h400dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TerrainSmokeTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val x0 = TileMath.pixelX(DemoData.SAMPLE_START.lon, 15)
    private val risePerPixel = TileMath.metersPerPixel(DemoData.SAMPLE_START.lat, 15) * kotlin.math.tan(Math.toRadians(20.0))
    private var fetched = 0

    /** Encodes elevation = 2000 m + rise toward the east, Terrarium style. */
    private fun syntheticTile(id: TileId): ByteArray {
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val px = IntArray(256 * 256)
        for (y in 0 until 256) for (x in 0 until 256) {
            val gx = id.x * 256.0 + x + 0.5
            val v = 2000.0 + (gx - x0) * risePerPixel + 32768.0
            val r = floor(v / 256).toInt(); val g = floor(v).toInt() % 256; val b = ((v - floor(v)) * 256).toInt()
            px[y * 256 + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        bmp.setPixels(px, 0, 256, 0, 0, 256, 256)
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    @Before fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        LocationHub.resetForTest()
        TerrainRepository.clearMemoryForTest()
        java.io.File(app.filesDir, "terrain").deleteRecursively()
        Storage.coursesDir(app).deleteRecursively(); Storage.selectCourse(app, null)
        fetched = 0
    }

    @After fun tearDown() {
        TerrainRepository.fetcher = { throw java.io.IOException("offline (test)") }
        LocationHub.resetForTest()
    }

    /** The loader runs on its own thread and reports on the main looper. */
    private fun waitFor(what: String, cond: () -> Boolean) {
        repeat(400) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            if (cond()) return
            Thread.sleep(25)
        }
        val dump = Thread.getAllStackTraces().filterKeys { it.name == "terrain" }.map { (t, st) -> t.state.toString() + "\n" + st.take(25).joinToString("\n") }
        throw AssertionError("timed out waiting for $what\n$dump")
    }

    private fun View.allText(): String = when (this) {
        is TextView -> text.toString()
        is ViewGroup -> (0 until childCount).joinToString("\n") { getChildAt(it).allText() }
        else -> ""
    }

    @Test fun editorUsesRealTerrainAndCachesIt() {
        TerrainRepository.fetcher = { id -> fetched++; syntheticTile(id) }
        val a = Robolectric.buildActivity(CourseSetupActivity::class.java).setup().get()
        waitFor("terrain") { if (a.terrain.last != null && !a.terrain.loaded) throw AssertionError("${a.terrain.last} ${a.terrain.status}"); a.terrain.loaded }
        assertTrue(a.terrain.status, a.terrain.status.startsWith("Real terrain · AWS Terrain Tiles"))
        assertTrue(a.ground.isTerrain)
        waitFor("mesh") { a.terrain.mesh != null }
        assertNotNull(a.terrain.mesh)
        // Rises 20° to the east: 100 m east is ~36 m higher than the start.
        assertEquals(36.4, a.ground.heightAt(Enu(100.0, 0.0))!!, 1.0)
        a.addGateAt(Enu(0.0, 0.0)); a.addGateAt(Enu(-100.0, 0.0))
        val text = a.window.decorView.allText()
        assertTrue(text, text.contains("Elevation drop: 36 m (terrain data)"))
        assertTrue(text, text.contains("20° average (terrain)"))
        // The slope buttons don't override real terrain.
        a.changeSlope(2.0)
        assertNull(a.course.slopeDeg)
        assertTrue(fetched > 0)
        val files = java.io.File(app.filesDir, "terrain/15").walk().count { it.isFile && it.name.endsWith(".png") }
        assertEquals(fetched, files)

        // Offline afterwards: the cache is enough.
        TerrainRepository.clearMemoryForTest()
        TerrainRepository.fetcher = { throw java.io.IOException("offline (test)") }
        val b = Robolectric.buildActivity(CourseSetupActivity::class.java).setup().get()
        waitFor("cached terrain") { b.terrain.last != null }
        assertTrue(b.terrain.status, b.terrain.status.startsWith("Real terrain"))
    }

    @Test fun offlineWithoutCacheSaysSoAndFallsBackToTheLabelledPlane() {
        TerrainRepository.fetcher = { throw java.net.UnknownHostException("s3.amazonaws.com") }
        val a = Robolectric.buildActivity(CourseSetupActivity::class.java).setup().get()
        waitFor("terrain result") { a.terrain.last != null }
        assertTrue(!a.terrain.loaded)
        assertEquals("Terrain not loaded (no internet connection) · flat plane shown, estimated", a.terrain.status)
        assertTrue(a.ground is HillModel)
        assertNull(a.terrain.mesh)
        val text = a.window.decorView.allText()
        assertTrue(text, text.contains("Terrain not loaded (no internet connection)"))
    }
}
