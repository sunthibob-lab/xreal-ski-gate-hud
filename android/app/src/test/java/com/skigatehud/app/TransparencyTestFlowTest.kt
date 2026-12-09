package com.skigatehud.app

import android.app.Application
import android.content.Intent
import android.view.View
import android.widget.TextView
import com.skigatehud.app.glasses.ArPreviewActivity
import com.skigatehud.app.glasses.CanvasSceneView
import com.skigatehud.app.glasses.TransparencyTestActivity
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.map.HillMapActivity
import com.skigatehud.app.map.SkiMapRepository
import com.skigatehud.app.terrain.TerrainRepository
import com.skigatehud.core.GateColor
import com.skigatehud.core.TransparencyTest.Method
import com.skigatehud.core.geo.BuckHill
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.GeoGate
import com.skigatehud.core.geo.GeoPoint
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/**
 * The minimal transparency test's flow (no glasses: Robolectric has no presentation display and
 * no GL). It checks the frame the Canvas method produces is pure black around the two poles, that
 * answers are stored as the user's, and that the AR Preview switches method only after a "yes".
 * Whether the room is visible can only be decided by looking through the real glasses.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h400dp-land")
class TransparencyTestFlowTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        LocationHub.resetForTest()
        AppPrefs.setLidar(app, BuckHill.Lidar.USGS_2022); AppPrefs.setSideBySide(app, false)
        AppPrefs.setTransparencyResults(app, emptyMap()); AppPrefs.setGlassesMethod(app, Method.GL_BLACK)
        TerrainRepository.clearMemoryForTest(); TerrainRepository.fetcher = { throw java.io.IOException("offline (test)") }
        SkiMapRepository.fetcher = { throw java.net.UnknownHostException("overpass-api.de") }
        SkiMapRepository.resetForTest(); SkiMapRepository.cacheFile(app).delete()
        Storage.coursesDir(app).deleteRecursively(); Storage.selectCourse(app, null)
    }

    @After fun tearDown() { AppPrefs.setGlassesMethod(app, Method.GL_BLACK); AppPrefs.setTransparencyResults(app, emptyMap()); LocationHub.resetForTest() }

    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(800))

    @Test fun canvasMethodRendersTwoPolesOnPureBlackAndNeedsYourYesBeforeTheArPreviewUsesIt() {
        val t = Robolectric.buildActivity(TransparencyTestActivity::class.java).setup().get()
        assertEquals(null, t.glassesDisplay) // no separate display here: mirror mode
        t.findViewById<View>(R.id.btnTtCanvas).performClick()
        assertTrue(t.showingTest); assertEquals(Method.CANVAS_BLACK, t.method)
        idle()
        val r = t.lastReport!!
        assertTrue(r.describe(), r.backgroundClean)                // nothing but black around the poles
        assertTrue(r.describe(), r.red > 100 && r.blue > 100)       // both poles drawn
        assertTrue(r.describe(), r.blackShare > 0.95)
        assertTrue(AppPrefs.transparencyResults(app)["CANVAS_BLACK.pixels"]!!.contains("background clean"))

        // Tap: controls come back; the poles are removed from the mirrored screen meanwhile.
        t.showControls()
        assertFalse(t.showingTest)
        assertFalse(t.confirmed(Method.CANVAS_BLACK))
        t.useInArPreview(Method.CANVAS_BLACK)
        assertEquals(Method.GL_BLACK, AppPrefs.glassesMethod) // not without your answers
        t.answer(Method.CANVAS_BLACK, "room", "yes")
        assertFalse(t.confirmed(Method.CANVAS_BLACK))
        t.answer(Method.CANVAS_BLACK, "poles", "yes")
        assertTrue(t.confirmed(Method.CANVAS_BLACK))
        t.findViewById<View>(R.id.btnTtUse).performClick()
        assertEquals(Method.CANVAS_BLACK, AppPrefs.glassesMethod)
        assertTrue(t.findViewById<TextView>(R.id.ttStatus).text.contains("room visible yes"))

        // The AR Preview now draws with the Canvas method, full screen (mirror mode: no grey panel).
        val gates = (0 until 6).map { i -> GeoGate(GeoPoint(44.72316 + i * 0.0002, -93.28736 + i * 0.0004), if (i % 2 == 0) GateColor.RED else GateColor.BLUE) }
        val f = Storage.saveCourse(app, GeoCourse("Transparency", gates, start = GeoPoint(44.72300, -93.28760)))
        val ar = Robolectric.buildActivity(ArPreviewActivity::class.java,
            Intent(app, ArPreviewActivity::class.java).putExtra(HillMapActivity.EXTRA_COURSE_FILE, f.name)).setup().get()
        assertEquals(Method.CANVAS_BLACK, ar.method)
        assertTrue(ar.fullScreen)
        val stage = ar.findViewById<TextView>(R.id.arModeText).parent as android.view.ViewGroup
        assertTrue((0 until stage.childCount).any { stage.getChildAt(it) is CanvasSceneView })
    }

    @Test fun aNoAnswerKeepsTheDefaultAndTheArPreviewStartsFullScreenInMirrorMode() {
        val t = Robolectric.buildActivity(TransparencyTestActivity::class.java).setup().get()
        t.findViewById<View>(R.id.btnTtGlAlpha).performClick()
        assertEquals(Method.GL_ALPHA, t.method)
        t.showControls()
        t.answer(Method.GL_ALPHA, "room", "no"); t.answer(Method.GL_ALPHA, "poles", "yes")
        assertFalse(t.confirmed(Method.GL_ALPHA))
        assertFalse(t.findViewById<View>(R.id.btnTtUse).isEnabled)
        assertEquals(Method.GL_BLACK, AppPrefs.glassesMethod)
        assertEquals("no", AppPrefs.transparencyResults(app)["GL_ALPHA.room"])
    }
}
