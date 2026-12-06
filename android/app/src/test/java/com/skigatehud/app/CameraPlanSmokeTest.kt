package com.skigatehud.app

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import com.skigatehud.app.cam.CameraPlanActivity
import com.skigatehud.app.cam.PlanOverlayView
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.core.GateColor
import com.skigatehud.core.cam.CameraCourseFormat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * Camera planner editing on the JVM. Robolectric has no camera, and the camera permission is not
 * granted here, so the activity runs its "no camera" path: the editor must still work, and the
 * camera state must say why there is no picture.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h400dp-land")
class CameraPlanSmokeTest {

    @Before fun setUp() {
        LocationHub.resetForTest()
        File(RuntimeEnvironment.getApplication().filesDir, "camcourses").deleteRecursively()
    }
    @After fun tearDown() = LocationHub.resetForTest()

    private fun View.find(pred: (View) -> Boolean): View? = when {
        pred(this) -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).find(pred) }
        else -> null
    }

    private fun CameraPlanActivity.button(label: String) =
        window.decorView.find { it is Button && it.text.toString().equals(label, true) } as? Button ?: error("no button $label")

    private fun CameraPlanActivity.overlay() = window.decorView.find { it is PlanOverlayView } as PlanOverlayView

    private fun tap(v: View, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, x, y, 0))
    }

    @Test fun editAndSaveWithoutCamera() {
        val ctl = Robolectric.buildActivity(CameraPlanActivity::class.java).setup()
        val a = ctl.get()
        ShadowLooper.idleMainLooper()
        assertTrue(a.cameraState, a.cameraState.contains("permission"))

        val ov = a.overlay()
        assertTrue(ov.width > 0 && ov.height > 0)
        // Default pose without a sensor reading looks north, 12 degrees down: the lower half is snow.
        tap(ov, ov.width * 0.3f, ov.height * 0.75f)
        tap(ov, ov.width * 0.6f, ov.height * 0.65f)
        tap(ov, ov.width * 0.4f, ov.height * 0.58f)
        assertEquals(3, a.course.gates.size)
        assertEquals(listOf(GateColor.RED, GateColor.BLUE, GateColor.RED), a.course.gates.map { it.color })
        assertTrue("near gate first", a.course.gates[0].distanceM < a.course.gates[2].distanceM)

        // Tapping above the horizon (sky) adds nothing.
        tap(ov, ov.width * 0.5f, ov.height * 0.05f)
        assertEquals(3, a.course.gates.size)

        // Tap an existing gate's base: selects it instead of adding.
        tap(ov, ov.width * 0.3f, ov.height * 0.75f)
        assertEquals(3, a.course.gates.size); assertEquals(0, a.selectedIndex)

        // Drag gate 1 sideways.
        val t = SystemClock.uptimeMillis(); val e0 = a.course.gates[0].east
        ov.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, ov.width * 0.3f, ov.height * 0.75f, 0))
        ov.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_MOVE, ov.width * 0.45f, ov.height * 0.75f, 0))
        ov.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, ov.width * 0.45f, ov.height * 0.75f, 0))
        assertTrue(a.course.gates[0].east > e0 + 0.5)

        // Reorder, recolour, delete through the panel buttons.
        val firstNorth = a.course.gates[0].north
        a.button("▼ LATER").performClick()
        assertEquals(firstNorth, a.course.gates[1].north, 0.0); assertEquals(1, a.selectedIndex)
        a.button("COLOUR").performClick()
        assertEquals(GateColor.BLUE, a.course.gates[1].color)
        a.button("DELETE").performClick()
        assertEquals(2, a.course.gates.size); assertNull(a.selectedIndex)

        // Ground model buttons.
        a.button("SLOPE +").performClick(); a.button("SLOPE +").performClick()
        assertEquals(4.0, a.course.ground.slopeDeg, 1e-9)

        // Save and load round trip.
        val f = a.save("Test plan")
        assertTrue(f.exists())
        assertEquals(a.course.gates, CameraCourseFormat.read(f.readText()).gates)
        a.button("NEW").performClick()
        assertEquals(0, a.course.gates.size)
        a.load(f)
        assertEquals(2, a.course.gates.size); assertEquals("Test plan", a.course.name)
        assertEquals(listOf(f), a.savedFiles())

        // Glasses view hides the editor; tapping the picture no longer edits.
        a.button(a.getString(R.string.cam_glasses)).performClick()
        assertTrue(a.glasses)
        tap(ov, ov.width * 0.5f, ov.height * 0.8f)
        assertEquals(2, a.course.gates.size)
        a.button(a.getString(R.string.cam_exit_glasses)).performClick()
        assertTrue(!a.glasses)
        ctl.pause().stop().destroy()
    }

    @Test fun homeOpensThePlanner() {
        HomeActivity.safetyShown = true
        val home = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        home.findViewById<Button>(R.id.btnCamera).performClick()
        val next = org.robolectric.Shadows.shadowOf(home).nextStartedActivity
        assertEquals(CameraPlanActivity::class.java.name, next.component?.className)
        assertTrue(home.deviceReport().contains("ARCore"))
    }
}
