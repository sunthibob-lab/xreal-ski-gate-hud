package com.skigatehud.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.skigatehud.app.glasses.SeeThroughTestActivity
import com.skigatehud.app.ui.Style
import com.skigatehud.core.glasses.SeeThroughSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The native see-through test frame, rendered with Robolectric's real graphics: everything that
 * is not a pole must be exactly black (0,0,0), which the Air 2 shows as transparent.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-mdpi") // 960 × 540 px frame
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SeeThroughTestScreenTest {
    @Test fun mirrorModeIsPolesOnPureBlack() {
        val a = Robolectric.buildActivity(SeeThroughTestActivity::class.java).setup().get()
        assertNull(a.presentation) // no presentation display in the test: mirror mode
        val v = a.poles
        v.measure(View.MeasureSpec.makeMeasureSpec(960, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(540, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 960, 540)

        val check = v.pixelCheck()
        assertTrue(check.toString(), check.passed)
        assertTrue(check.toString(), check.blackShare > 0.98)

        // Sample the frame: corners and the space between the poles are black; pole centres are red and blue.
        v.hint = null
        val bmp = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888); v.draw(Canvas(bmp))
        for ((x, y) in listOf(0 to 0, 959 to 0, 0 to 539, 959 to 539, 480 to 270, 480 to 100)) assertEquals("($x,$y)", 0, bmp.getPixel(x, y) and 0xFFFFFF)
        val rects = v.poleRects(960, 540)
        assertEquals(2, rects.size)
        val red = bmp.getPixel(rects[0].second.centerX().toInt(), 270)
        val blue = bmp.getPixel(rects[1].second.centerX().toInt(), 270)
        assertTrue(Integer.toHexString(red), Color.red(red) > 150 && Color.blue(red) < 100)
        assertTrue(Integer.toHexString(blue), Color.blue(blue) > 150 && Color.red(blue) < 100)
        assertEquals(Style.GATE_RED, rects[0].first)
        // 27 mm at 5 m on a frame filling 46°: ~7 px here (960 × 540 → 23.9 px/°).
        assertEquals(SeeThroughSpec.angularSizeDeg(0.027, 5.0) * SeeThroughSpec.pixelsPerDegree(960, 540), rects[0].second.width().toDouble(), 0.01)

        // Blank frame: 100 % black.
        a.change(0, true); a.change(0, true); a.change(0, true)
        assertEquals(SeeThroughSpec.Visible.NONE, v.visible)
        val blank = v.pixelCheck()
        assertEquals(blank.total, blank.pureBlack)
        // Distance cycles in mirror mode (tap).
        v.performClick()
        assertEquals(2, v.distanceIndex)
        assertTrue(a.report.text.toString(), a.report.text.contains("same image to both eyes"))
    }
}
