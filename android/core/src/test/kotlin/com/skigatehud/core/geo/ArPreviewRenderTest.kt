package com.skigatehud.core.geo

import com.skigatehud.core.Mat4
import com.skigatehud.core.SceneFrame
import com.skigatehud.core.SceneStyle
import org.junit.Assert.assertTrue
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

    private fun render(frame: SceneFrame, w: Int, h: Int, x0: Int = 0, img: BufferedImage = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), eyeW: Int = w): BufferedImage {
        val c = frame.camera
        val vp = Mat4.multiply(Mat4.perspective(frame.fovYDeg, eyeW.toFloat() / h, SceneStyle.NEAR, frame.far),
            Mat4.lookAt(c.eyeX, c.eyeY, c.eyeZ, c.targetX, c.targetY, c.targetZ, c.upX, c.upY, c.upZ))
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
        val c = sbs.camera
        var rx = c.targetZ - c.eyeZ; var rz = -(c.targetX - c.eyeX)
        val len = kotlin.math.sqrt(rx * rx + rz * rz); rx = -rx / len; rz = -rz / len
        val both = BufferedImage(1920, 540, BufferedImage.TYPE_INT_RGB)
        for ((k, side) in floatArrayOf(-0.5f, 0.5f).withIndex()) {
            val d = 0.063f * side
            render(sbs.copy(camera = c.copy(eyeX = c.eyeX + rx * d, eyeZ = c.eyeZ + rz * d, targetX = c.targetX + rx * d, targetZ = c.targetZ + rz * d)), 960, 540, k * 960, both, 960)
        }
        ImageIO.write(both, "png", File(out, "ar_preview_start_sbs.png"))
    }
}
