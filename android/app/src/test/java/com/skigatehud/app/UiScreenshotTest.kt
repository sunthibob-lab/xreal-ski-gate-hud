package com.skigatehud.app

import android.Manifest
import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.core.geo.DemoData
import org.junit.After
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
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * Renders every main screen at a Beam Pro-like landscape size (891 × 411 dp) into
 * build/screenshots/v6_*.png so the layout can be reviewed. Views only: OpenGL content (terrain,
 * gates) is not drawn on the JVM, so these say nothing about the glasses or the 3D scenes.
 * The runs are the app's own labelled simulated demo runs.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w891dp-h411dp-land-xhdpi")
class UiScreenshotTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val out = File("build/screenshots").apply { mkdirs() }

    @Before fun setUp() {
        com.skigatehud.app.terrain.TerrainRepository.fetcher = { throw java.io.IOException("offline (test)") }
        com.skigatehud.app.terrain.TerrainRepository.clearMemoryForTest()
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        LocationHub.resetForTest()
        HomeActivity.safetyShown = true
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        Storage.runsDir(app).deleteRecursively(); Storage.coursesDir(app).deleteRecursively(); Storage.selectCourse(app, null)
        Storage.setHillName(app, null)
    }

    @After fun tearDown() = LocationHub.resetForTest()

    private fun settle(a: Activity, ms: Int = 600) {
        repeat(ms / 16) { Thread.sleep(2); ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS) }
        a.window.decorView.apply { measure(android.view.View.MeasureSpec.makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(height, android.view.View.MeasureSpec.EXACTLY)); layout(0, 0, width, height) }
    }

    private fun shot(a: Activity, name: String) {
        val root = a.window.decorView
        val bmp = Bitmap.createBitmap(root.width.coerceAtLeast(1), root.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        FileOutputStream(File(out, "v6_$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun withDemoData() {
        val course = DemoData.course()
        Storage.selectCourse(app, Storage.saveCourse(app, course))
        val t0 = System.currentTimeMillis() - 3 * 86_400_000L
        for (i in 0 until 4) Storage.saveRun(app, DemoData.run(course, t0 + i * 7_200_000L, seed = (i + 1).toLong()), course)
    }

    @Test fun captureMainScreens() {
        withDemoData()
        val screens = listOf<Pair<String, Class<out Activity>>>(
            "home" to HomeActivity::class.java,
            "history" to RunsActivity::class.java,
            "creator" to com.skigatehud.app.map.HillMapActivity::class.java,
            "mountain" to com.skigatehud.app.map.MountainActivity::class.java,
            "ar" to com.skigatehud.app.glasses.ArPreviewActivity::class.java,
            "settings" to SettingsActivity::class.java,
        )
        for ((name, cls) in screens) {
            val a = Robolectric.buildActivity(cls).setup().get()
            settle(a, 900)
            shot(a, name)
            when (a) {
                is com.skigatehud.app.glasses.ArPreviewActivity -> { a.setFullScreen(false); settle(a, 200); shot(a, "ar_controls") }
                is com.skigatehud.app.map.MountainActivity -> {
                    a.set2D(true); a.resetCamera(); settle(a, 300); shot(a, "mountain_2d")
                    a.selectTrailByName("Milk Run"); settle(a, 300); shot(a, "mountain_run_selected")
                    a.findViewById<android.widget.EditText>(R.id.trailSearch).setText("re"); settle(a, 200)
                    scrollTo(a, R.id.trailSearch); shot(a, "mountain_search")
                }
                is com.skigatehud.app.map.HillMapActivity -> {
                    a.setStart(com.skigatehud.core.geo.Enu(-60.0, 120.0)); a.setFinish(com.skigatehud.core.geo.Enu(80.0, -150.0))
                    settle(a, 400); a.generate(); settle(a, 1500)
                    scrollTo(a, R.id.sliderSpacing); shot(a, "creator_sliders")
                    a.findViewById<android.view.View>(R.id.mapAdvanced).performClick(); settle(a, 300)
                    scrollTo(a, R.id.mapAdvanced); shot(a, "creator_advanced")
                    scrollTo(a, R.id.courseSummaryCard); shot(a, "creator_summary")
                }
                else -> {}
            }
        }
    }

    private fun scrollTo(a: Activity, id: Int) {
        val v = a.findViewById<android.view.View>(id)
        var p = v.parent
        var y = v.top
        var child: android.view.View = v
        while (p != null && p !is android.widget.ScrollView) { child = p as android.view.View; y += child.top; p = p.parent }
        (p as? android.widget.ScrollView)?.scrollTo(0, (y - 20).coerceAtLeast(0))
        settle(a, 100)
    }

    @Test fun captureEmptyHome() {
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        settle(a)
        shot(a, "home_empty")
    }
}
