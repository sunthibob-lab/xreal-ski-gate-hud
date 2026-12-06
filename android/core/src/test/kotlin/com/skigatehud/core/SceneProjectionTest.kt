package com.skigatehud.core

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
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
        repeat(60 * 3) { s.update(1.0 / 60) }
        s.steer = 0.6
        repeat(30) { s.update(1.0 / 60) }
        val snap = s.snapshot()
        val cam = SceneBuilder.build(snap, 0.0).camera
        assertTrue(kotlin.math.abs(cam.eyeX - snap.lateralM.toFloat()) < 1e-4)
        assertTrue(cam.targetZ < cam.eyeZ, "camera must look downhill (-Z)")
        assertTrue(cam.targetX > cam.eyeX, "camera looks the way the skier is heading")
    }

    @Test fun writePreviews() {
        val dir = File(System.getProperty("preview.dir") ?: "build/preview").apply { mkdirs() }
        for (level in CourseLevel.entries) {
            val s = RunSession(level)
            s.autoSteer = true
            s.start()
            for ((i, t) in listOf(0.0, 4.0, 12.0).withIndex()) {
                while (s.elapsedSeconds < t) s.update(1.0 / 60)
                ImageIO.write(render(s.snapshot()), "png", File(dir, "${level.name.lowercase()}_$i.png"))
            }
        }
    }

    private fun render(s: RunSnapshot): BufferedImage = PreviewRenderer(w, h).render(s)
}
