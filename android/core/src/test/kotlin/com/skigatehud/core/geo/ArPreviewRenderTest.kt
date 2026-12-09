package com.skigatehud.core.geo

import com.skigatehud.core.Mat4
import com.skigatehud.core.SceneFrame
import com.skigatehud.core.SceneStyle
import org.junit.Assert.assertTrue
import com.skigatehud.core.ArCalibration
import com.skigatehud.core.CalibrationScene
import org.junit.Assert.assertEquals
import org.junit.Test
import java.awt.Color
import java.awt.Polygon
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Software render (flat-shaded boxes, painter's order) of the exact SceneFrame the AR preview
 * sends to the glasses, from the start of a course generated on the real Buck Hill lidar.
 * It checks what the frame contains (black background, red and blue gates where expected);
 * it is not the GPU path and says nothing about how the glasses display it.
 */
class ArPreviewRenderTest {
    private val proj = BuckHillTest.proj
    private val ground = BuckHillTest.ground

    private fun render(frame: SceneFrame, w: Int, h: Int, x0: Int = 0, img: BufferedImage = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), eyeW: Int = w,
                       c: com.skigatehud.core.CameraPose = frame.camera, eye: Int = 0): BufferedImage {
        // Same matrices as the GL renderer (GateRenderer uses FrameProjection too).
        val vp = Mat4.multiply(com.skigatehud.core.FrameProjection.projection(frame, eyeW.toFloat() / h, eye),
            com.skigatehud.core.FrameProjection.view(frame, c))
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.clip = java.awt.Rectangle(x0, 0, eyeW, h)
        data class Face(val poly: Polygon, val depth: Double, val color: Color)
        val faces = ArrayList<Face>()
        val quads = arrayOf(intArrayOf(0, 1, 3, 2), intArrayOf(4, 5, 7, 6), intArrayOf(0, 1, 5, 4), intArrayOf(2, 3, 7, 6), intArrayOf(0, 2, 6, 4), intArrayOf(1, 3, 7, 5))
        val shade = floatArrayOf(0.8f, 0.8f, 1f, 0.6f, 0.9f, 0.9f)
        for (b in frame.boxes) {
            val m = Mat4.multiply(vp, Mat4.boxModel(b))
            val pts = (0 until 8).map { k -> Mat4.transform(m, if (k and 4 != 0) 0.5f else -0.5f, if (k and 2 != 0) 0.5f else -0.5f, if (k and 1 != 0) 0.5f else -0.5f) }
            if (pts.any { it[3] <= 0.05f }) continue
            val sx = pts.map { x0 + (it[0] / it[3] + 1) / 2 * eyeW }; val sy = pts.map { (1 - it[1] / it[3]) / 2 * h }
            val dist = Math.hypot((b.cx - c.eyeX).toDouble(), (b.cz - c.eyeZ).toDouble())
            val fog = (1 - ((dist - frame.fogStart) / (frame.fogEnd - frame.fogStart)).coerceIn(0.0, 1.0)).toFloat()
            quads.forEachIndexed { qi, q ->
                val k = b.intensity * shade[qi] * fog
                faces += Face(Polygon(q.map { sx[it].toInt() }.toIntArray(), q.map { sy[it].toInt() }.toIntArray(), 4), -q.map { pts[it][3].toDouble() }.average(),
                    Color((b.r * k).coerceIn(0f, 1f), (b.g * k).coerceIn(0f, 1f), (b.b * k).coerceIn(0f, 1f)))
            }
        }
        for (f in faces.sortedBy { it.depth }) { g.color = f.color; g.fillPolygon(f.poly); g.drawPolygon(f.poly) }
        g.dispose()
        return img
    }

    @Test fun startViewOfABuckHillCourseIsGatesOnBlack() {
        val r = SlopeRouter.route(ground, proj.toLocal(BuckHillTest.SUMMIT), proj.toLocal(BuckHillTest.BASE))
        val course = CourseGenerator.alongRoute(r, proj, CourseGenerator.Settings(gateCount = null, spacingM = 12.0, courseWidthM = 8.0), ground, "Buck Hill slalom").course
        val vp = ArPreview.viewpoints(course, proj).first()
        val fovY = ArPreview.verticalFovDeg(46.0, 1920, 1080).toFloat()
        val res = ArPreview.build(course, proj, ground, vp.pos, 1.7, vp.headingDeg, -10.0, fovY, 16f / 9f)
        val img = render(res.frame, 960, 540)
        val out = File("build/ar-preview").apply { mkdirs() }
        ImageIO.write(img, "png", File(out, "ar_preview_start.png"))
        var black = 0; var red = 0; var blue = 0; var redX = 0.0
        for (y in 0 until img.height) for (x in 0 until img.width) {
            val p = img.getRGB(x, y); val rr = p shr 16 and 255; val gg = p shr 8 and 255; val bb = p and 255
            if (rr == 0 && gg == 0 && bb == 0) black++
            if (rr > 120 && gg < 60 && bb < 60) { red++; redX += x }
            if (bb > 120 && rr < 60) blue++
        }
        val n = img.width * img.height
        res.gates.forEach { println("  " + ArPreview.describe(it) + String.format(java.util.Locale.US, " rel %.0f° el %.1f°", it.relBearingDeg, it.elevationDeg)) }
        println("AR start view: ${res.gates.count { it.inView && !it.hiddenBySlope }} gates in view, black ${100.0 * black / n}%, red px $red, blue px $blue")
        assertTrue("black share ${black.toDouble() / n}", black > n * 0.95) // transparent on the glasses
        assertTrue(red > 30 && blue > 30)
        // Several gates in view, red and blue roughly centred.
        assertTrue(res.gates.count { it.inView && !it.hiddenBySlope } >= 8)
        assertTrue(redX / red in img.width * 0.2..img.width * 0.8)

        // Side-by-side variant: the same scene for each eye, 63 mm apart.
        val sbs = ArPreview.build(course, proj, ground, vp.pos, 1.7, vp.headingDeg, -10.0, fovY, 16f / 9f, 0.063f).frame
        val both = BufferedImage(1920, 540, BufferedImage.TYPE_INT_RGB)
        for ((k, e) in com.skigatehud.core.FrameProjection.eyes(sbs).withIndex()) render(sbs, 960, 540, k * 960, both, 960, e.second, e.first)
        ImageIO.write(both, "png", File(out, "ar_preview_start_sbs.png"))
    }

    /** Centre (x, y) of the pixels matching [pick] in columns [x0] until [x1], or null. */
    private fun centroid(img: BufferedImage, x0: Int = 0, x1: Int = img.width, pick: (Int, Int, Int) -> Boolean): Pair<Double, Double>? {
        var n = 0; var sx = 0.0; var sy = 0.0
        for (y in 0 until img.height) for (x in x0 until x1) {
            val p = img.getRGB(x, y)
            if (pick(p shr 16 and 255, p shr 8 and 255, p and 255)) { n++; sx += x; sy += y }
        }
        return if (n == 0) null else sx / n to sy / n
    }

    private val isRed = { r: Int, g: Int, b: Int -> r > 120 && g < 60 && b < 60 }
    private val isWhite = { r: Int, g: Int, b: Int -> r > 120 && g > 120 && b > 120 }
    private val isYellow = { r: Int, g: Int, b: Int -> r > 150 && g > 120 && b < 60 }

    @Test fun transparencyTestSceneIsTwoPolesOnPureBlack() {
        val frame = com.skigatehud.core.TransparencyTest.scene(23.5f)
        assertEquals(2, frame.boxes.size)
        val img = render(frame, 960, 540)
        ImageIO.write(img, "png", File(File("build/ar-preview").apply { mkdirs() }, "transparency_test.png"))
        val px = IntArray(960 * 540).also { img.getRGB(0, 0, 960, 540, it, 0, 960) }
        val r = com.skigatehud.core.TransparencyTest.analyze(px)
        println("transparency test frame: " + r.describe())
        assertTrue(r.describe(), r.backgroundClean)
        assertTrue(r.red > 500 && r.blue > 500)
        assertTrue(r.blackShare > 0.95)
        // Red left, blue right of centre.
        assertTrue(centroid(img, pick = isRed)!!.first < 480 && centroid(img, pick = { rr, gg, bb -> bb > 120 && rr < 60 })!!.first > 480)
    }

    @Test fun pixelClassifierSeparatesBlackDimGlowAndGateColours() {
        val t = com.skigatehud.core.TransparencyTest
        val black = 0xFF000000.toInt(); val clear = 0x00000000; val grey = 0xFF161B21.toInt() // the app's panel colour
        val r = t.analyze(intArrayOf(black, black, clear, 0xFFFF1A14.toInt(), 0xFF1A6BFF.toInt(), grey))
        assertEquals(3, r.pureBlack); assertEquals(1, r.transparent); assertEquals(1, r.red); assertEquals(1, r.blue); assertEquals(1, r.dimGlow)
        assertTrue(!r.backgroundClean)
        assertTrue(t.analyze(intArrayOf(black, clear, 0xFFFF1A14.toInt())).backgroundClean)
    }

    @Test fun calibrationPatternAndItsAdjustmentsMoveThePixels() {
        val fov = 23.5f
        val base = render(CalibrationScene.build(ArCalibration.DEFAULT, fov), 960, 540)
        ImageIO.write(base, "png", File(File("build/ar-preview").apply { mkdirs() }, "calibration_pattern.png"))
        // Uncalibrated: the cross sits in the centre and the horizon on the middle row.
        val cross = centroid(base, pick = isYellow)!!
        assertEquals(480.0, cross.first, 3.0); assertEquals(270.0, cross.second, 3.0)
        val horizonL = centroid(base, 0, 300, isWhite)!!; val horizonR = centroid(base, 660, 960, isWhite)!!
        assertEquals(270.0, horizonL.second, 3.0); assertEquals(270.0, horizonR.second, 3.0)
        var black = 0
        for (y in 0 until 540) for (x in 0 until 960) if (base.getRGB(x, y) and 0xFFFFFF == 0) black++
        assertTrue("mostly black (transparent)", black > 960 * 540 * 0.95)

        // Centre shift: +0.2 NDC = 10 % of the width to the right, +0.1 = 5 % of the height up.
        val shifted = render(CalibrationScene.build(ArCalibration(centerX = 0.2f, centerY = 0.1f), fov), 960, 540)
        val c2 = centroid(shifted, pick = isYellow)!!
        assertEquals(480.0 + 96, c2.first, 3.0); assertEquals(270.0 - 27, c2.second, 3.0)

        // Horizon roll +4°: the image turns clockwise, so the right end of the horizon is lower.
        val rolled = render(CalibrationScene.build(ArCalibration(rollDeg = 4f), fov), 960, 540)
        val l = centroid(rolled, 0, 300, isWhite)!!; val r = centroid(rolled, 660, 960, isWhite)!!
        val px = 540 / (2 * kotlin.math.tan(Math.toRadians(fov / 2.0)))  // pixels per unit tan
        val expected = kotlin.math.tan(Math.toRadians(4.0)) * (r.first - l.first)
        assertEquals(expected, r.second - l.second, 3.0)
        assertTrue(px > 0)

        // Size ×1.5: the gate is 1.5× as wide on screen.
        fun gateWidth(img: BufferedImage): Int {
            var minX = Int.MAX_VALUE; var maxX = -1
            for (y in 0 until img.height) for (x in 0 until img.width) { val p = img.getRGB(x, y); if (isRed(p shr 16 and 255, p shr 8 and 255, p and 255)) { minX = minOf(minX, x); maxX = maxOf(maxX, x) } }
            return maxX - minX
        }
        val w1 = gateWidth(base); val w15 = gateWidth(render(CalibrationScene.build(ArCalibration(sizeScale = 1.5f), fov), 960, 540))
        assertEquals(1.5, w15.toDouble() / w1, 0.06)
        // Distance +10 m: the 10 m gate now stands 20 m away, half as wide.
        val wFar = gateWidth(render(CalibrationScene.build(ArCalibration(distanceOffsetM = 10f), fov), 960, 540))
        assertEquals(0.5, wFar.toDouble() / w1, 0.05)

        // Side by side with eye offset: the left cross moves left, the right one moves right.
        val cal = ArCalibration(eyeShift = 0.05f)
        val frame = CalibrationScene.build(cal, fov, 0.063f)
        val sbs = BufferedImage(1920, 540, BufferedImage.TYPE_INT_RGB)
        for ((k, e) in com.skigatehud.core.FrameProjection.eyes(frame).withIndex()) render(frame, 960, 540, k * 960, sbs, 960, e.second, e.first)
        ImageIO.write(sbs, "png", File("build/ar-preview/calibration_pattern_sbs.png"))
        val lc = centroid(sbs, 0, 960, isYellow)!!; val rc = centroid(sbs, 960, 1920, isYellow)!!
        // −0.05 NDC = −24 px, plus parallax: each eye is 31.5 mm off-centre and the cross 6 m away.
        val parallax = (0.0315 / CalibrationScene.CROSS_M) / (kotlin.math.tan(Math.toRadians(fov / 2.0)) * 960 / 540) * 480
        assertEquals(480.0 - 24 + parallax, lc.first, 2.0)
        assertEquals(960 + 480.0 + 24 - parallax, rc.first, 2.0)
    }
}
