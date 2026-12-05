package com.skigatehud.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Polygon
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Verifies camera/projection math and writes preview PNGs to build/preview
 * using a tiny painter's-algorithm rasteriser with the same shading/fog rules
 * as the GLSL shader in the app.
 */
class SceneProjectionTest {
    private val w = 1280; private val h = 720

    private fun viewProj(cam: CameraPose): FloatArray {
        val p = Mat4.perspective(SceneStyle.FOV_Y_DEG, w.toFloat() / h, SceneStyle.NEAR, SceneStyle.FAR)
        val v = Mat4.lookAt(cam.eyeX, cam.eyeY, cam.eyeZ, cam.targetX, cam.targetY, cam.targetZ, 0f, 1f, 0f)
        return Mat4.multiply(p, v)
    }

    private fun toScreen(vp: FloatArray, x: Float, y: Float, z: Float): Triple<Float, Float, Float>? {
        val c = Mat4.transform(vp, x, y, z)
        if (c[3] <= SceneStyle.NEAR) return null
        return Triple((c[0] / c[3] + 1) / 2 * w, (1 - c[1] / c[3]) / 2 * h, c[3])
    }

    @Test fun nextGateIsVisibleAtStart() {
        for (level in CourseLevel.entries) {
            val s = RunSession(level).snapshot()
            val frame = SceneBuilder.build(s, 0.0)
            val vp = viewProj(frame.camera)
            val g = s.nextGate!!
            for (side in listOf(-1, 1)) {
                val px = (g.centerX + side * g.widthM / 2).toFloat()
                val top = toScreen(vp, px, SceneStyle.POLE_HEIGHT, (-g.distanceM).toFloat())!!
                val bottom = toScreen(vp, px, 0f, (-g.distanceM).toFloat())!!
                assertTrue(top.first in 0f..w.toFloat() && top.second in 0f..h.toFloat(), "$level pole top off-screen: $top")
                assertTrue(bottom.second in 0f..h.toFloat(), "$level pole base off-screen: $bottom")
                // Large enough to see: pole at least 8% of the frame height.
                assertTrue(bottom.second - top.second > h * 0.08f, "$level gate too small: ${bottom.second - top.second}px")
            }
        }
    }

    @Test fun cameraFollowsRacingLine() {
        val s = RunSession(CourseLevel.ADVANCED)
        s.start()
        repeat(60 * 8) { s.update(1.0 / 60) }
        val snap = s.snapshot()
        val cam = SceneBuilder.build(snap, 0.0).camera
        assertTrue(kotlin.math.abs(cam.eyeX - snap.lateralM.toFloat()) < 1e-4)
        assertTrue(cam.targetZ < cam.eyeZ, "camera must look downhill (-Z)")
    }

    @Test fun writePreviews() {
        val dir = File(System.getProperty("preview.dir") ?: "build/preview").apply { mkdirs() }
        for (level in CourseLevel.entries) {
            val s = RunSession(level)
            s.start()
            for ((i, t) in listOf(0.0, 4.0, 12.0).withIndex()) {
                while (s.elapsedSeconds < t) s.update(1.0 / 60)
                ImageIO.write(render(s.snapshot()), "png", File(dir, "${level.name.lowercase()}_$i.png"))
            }
        }
    }

    private fun render(s: RunSnapshot): BufferedImage {
        val frame = SceneBuilder.build(s, s.elapsedSeconds)
        val vp = viewProj(frame.camera)
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g2 = img.createGraphics()
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.color = Color.BLACK; g2.fillRect(0, 0, w, h)

        data class Face(val poly: Polygon, val depth: Float, val color: Color)
        val faces = mutableListOf<Face>()
        // Unit cube faces: normal + 4 corners.
        val cube = listOf(
            floatArrayOf(0f, 0f, 1f) to listOf(-1, -1, 1, 1, -1, 1, 1, 1, 1, -1, 1, 1),
            floatArrayOf(0f, 0f, -1f) to listOf(-1, -1, -1, -1, 1, -1, 1, 1, -1, 1, -1, -1),
            floatArrayOf(1f, 0f, 0f) to listOf(1, -1, -1, 1, 1, -1, 1, 1, 1, 1, -1, 1),
            floatArrayOf(-1f, 0f, 0f) to listOf(-1, -1, -1, -1, -1, 1, -1, 1, 1, -1, 1, -1),
            floatArrayOf(0f, 1f, 0f) to listOf(-1, 1, -1, -1, 1, 1, 1, 1, 1, 1, 1, -1),
            floatArrayOf(0f, -1f, 0f) to listOf(-1, -1, -1, 1, -1, -1, 1, -1, 1, -1, -1, 1),
        )
        val cam = frame.camera
        for (b in frame.boxes) {
            for ((n, v) in cube) {
                val pts = (0 until 4).map { k ->
                    toScreen(vp, b.cx + v[k * 3] * b.sx / 2, b.cy + v[k * 3 + 1] * b.sy / 2, b.cz + v[k * 3 + 2] * b.sz / 2)
                }
                if (pts.any { it == null }) continue
                // Back-face cull using direction to camera.
                val fx = b.cx + n[0] * b.sx / 2 - cam.eyeX
                val fy = b.cy + n[1] * b.sy / 2 - cam.eyeY
                val fz = b.cz + n[2] * b.sz / 2 - cam.eyeZ
                if (fx * n[0] + fy * n[1] + fz * n[2] >= 0) continue
                val depth = pts.maxOf { it!!.third }
                val shade = SceneShading.shade(n[0], n[1], n[2], depth, b.intensity)
                val col = Color(clamp(b.r * shade), clamp(b.g * shade), clamp(b.b * shade))
                faces += Face(Polygon(pts.map { it!!.first.toInt() }.toIntArray(), pts.map { it!!.second.toInt() }.toIntArray(), 4), depth, col)
            }
        }
        faces.sortedByDescending { it.depth }.forEach { g2.color = it.color; g2.fillPolygon(it.poly) }

        // Rough HUD mock for composition review (the app uses Android Views).
        g2.color = Color(230, 230, 230)
        g2.font = Font(Font.MONOSPACED, Font.BOLD, 56)
        val speed = HudFormat.speed(s.speedKmh) + " km/h"
        g2.drawString(speed, w / 2 - g2.fontMetrics.stringWidth(speed) / 2, 70)
        g2.font = Font(Font.MONOSPACED, Font.BOLD, 28)
        g2.drawString(HudFormat.time(s.elapsedSeconds), 40, 50)
        val gates = "GATES " + HudFormat.gates(s.gatesPassed, s.totalGates)
        g2.drawString(gates, w - 40 - g2.fontMetrics.stringWidth(gates), 50)
        val next = "NEXT " + HudFormat.gateColor(s.currentGateColor) + "  |  " + s.status.label
        g2.drawString(next, w / 2 - g2.fontMetrics.stringWidth(next) / 2, h - 40)
        g2.stroke = BasicStroke(1f)
        g2.dispose()
        return img
    }

    private fun clamp(v: Float) = max(0f, minOf(1f, v))
}
