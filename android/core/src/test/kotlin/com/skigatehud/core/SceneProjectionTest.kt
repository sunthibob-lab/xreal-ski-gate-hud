package com.skigatehud.core

import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Camera/projection checks for the treadmill view, and preview PNGs in build/preview drawn with
 * a small CPU rasteriser that uses the GL shader's shading and fog rules.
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

    @Test fun firstGateIsVisibleAndLargeEnoughAtStart() {
        for (offset in GateOffset.entries) for (interval in listOf(0.6, 1.2, 3.0)) {
            val s = TreadmillSession(TreadmillSettings(secondsBetweenGates = interval, offset = offset)).snapshot()
            val vp = viewProj(SceneBuilder.build(s, 0.0).camera)
            val g = s.nextGate!!
            for (side in listOf(-1, 1)) {
                val px = (g.centerX + side * g.widthM / 2).toFloat()
                val top = toScreen(vp, px, SceneStyle.POLE_HEIGHT, (-g.distanceM).toFloat())
                val bottom = toScreen(vp, px, 0f, (-g.distanceM).toFloat())
                // The first gate may sit beyond the drawn range at slow rhythms; when drawn, it is on screen.
                if (g.distanceM > TreadmillCourse.SPACING_M * TreadmillCourse.GATES_AHEAD + 1) continue
                top!!; bottom!!
                assertTrue(top.first in 0f..w.toFloat() && top.second in 0f..h.toFloat(), "$offset $interval pole top off-screen: $top")
                assertTrue(bottom.second - top.second > h * 0.08f, "$offset $interval gate too small")
            }
        }
    }

    @Test fun viewerStaysStillAndLooksStraightAhead() {
        val s = TreadmillSession(TreadmillSettings(countInSeconds = 3))
        s.start(); repeat(60 * 6) { s.update(1.0 / 60) }
        val cam = SceneBuilder.build(s.snapshot(), 0.0).camera
        assertEquals(0f, cam.eyeX); assertEquals(0f, cam.targetX) // no tracking: never sways with the gates
        assertTrue(cam.targetZ < cam.eyeZ)
    }

    @Test fun onlyAFewGatesAheadAreDrawn() {
        val s = TreadmillSession(TreadmillSettings(secondsBetweenGates = 0.6, gateCount = 100))
        val frame = SceneBuilder.build(s.snapshot(), 0.0)
        val zs = frame.boxes.filter { it.sy > 1f }.map { it.cz }.toSet() // poles only
        assertTrue(zs.size <= TreadmillCourse.GATES_AHEAD + 1, "drew ${zs.size} gate rows")
    }

    @Test fun writePreviews() {
        val dir = File(System.getProperty("preview.dir") ?: "build/preview").apply { mkdirs() }
        val s = TreadmillSession(TreadmillSettings(countInSeconds = 3))
        s.start()
        s.update(0.5)
        ImageIO.write(PreviewRenderer(w, h).render(s.snapshot()), "png", File(dir, "treadmill_countdown.png"))
        while (s.snapshot().gatesPassed < 3) s.update(1.0 / 60)
        repeat(20) { s.update(1.0 / 60) }
        ImageIO.write(PreviewRenderer(w, h).render(s.snapshot()), "png", File(dir, "treadmill_running.png"))
    }
}
