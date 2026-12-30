package com.skigatehud.core

import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GateHitTest {
    @Test fun knockTipsFastThenSpringsBackUpright() {
        assertEquals(0.0, GateHit.knockAngleDeg(-0.01))
        assertEquals(0.0, GateHit.knockAngleDeg(0.0), 1e-9)
        val samples = (0..150).map { it / 100.0 }.map { it to GateHit.knockAngleDeg(it) }
        val peak = samples.maxBy { it.second }
        assertTrue(peak.second in 40.0..60.0, "peak ${peak.second}")
        assertTrue(peak.first in 0.06..0.14, "peak at ${peak.first}")
        assertTrue(samples.any { it.second < -5 }, "springs past upright once")
        assertTrue(samples.filter { it.first >= 1.0 }.all { abs(it.second) < 1.0 }, "settled after 1 s")
    }

    @Test fun flashIsInTheGatesOwnColourAndFades() {
        assertEquals(1f, GateHit.flash(0.0))
        assertTrue(GateHit.flash(0.1) in 0.1f..0.9f)
        assertEquals(0f, GateHit.flash(GateHit.FLASH_S))
        val red = GateHit.flashColor(GateColor.RED, 1f); val blue = GateHit.flashColor(GateColor.BLUE, 1f)
        assertTrue(red[0] > red[2] && blue[2] > blue[0], "red stays red, blue stays blue")
        assertTrue(GateHit.flashColor(GateColor.RED, 0f).contentEquals(SceneStyle.RED))
    }

    @Test fun hingedPoleKeepsItsBaseOnTheHingeAndTipsAwayAndOutward() {
        val h = 2.4f
        for (outward in floatArrayOf(-1f, 1f)) {
            val b = SceneBuilder.hingedPole(-0.6f, -20f, h, 0.16f, 50.0, outward, SceneStyle.RED, 1f)
            val m = Mat4.boxModel(b)
            val base = Mat4.transform(m, 0f, -0.5f, 0f); val top = Mat4.transform(m, 0f, 0.5f, 0f)
            assertEquals(-0.6f, base[0], 1e-4f); assertEquals(0f, base[1], 1e-4f); assertEquals(-20f, base[2], 1e-4f)
            assertTrue(top[2] < -20f - 1f, "tips away from the eye")
            assertTrue((top[0] + 0.6f) * outward > 0.3f, "and outward")
            assertEquals(h * kotlin.math.cos(Math.toRadians(50.0)).toFloat(), top[1], 1e-3f)
        }
    }

    @Test fun hitHappensFiveMetresAheadAndCountsTheGate() {
        val s = TreadmillSession(TreadmillSettings(countInSeconds = 3))
        var hitAt: Double? = null
        s.onGatePassed = { if (hitAt == null) hitAt = s.distanceM }
        s.start(); while (s.status != TreadmillStatus.RUNNING) s.update(1.0 / 60)
        while (hitAt == null) s.update(1.0 / 60)
        val snap = s.snapshot()
        val frame = SceneBuilder.build(snap, 0.0)
        val g = s.course.gates[0]
        assertEquals(TreadmillCourse.HIT_ZONE_M, g.distanceM - (-frame.camera.eyeZ), 0.2, "hit line is 5 m in front of the eye")
        // The knocked pole and its panel are drawn with a tilt.
        assertTrue(frame.boxes.count { it.tiltRad != 0f && abs(it.cz + g.distanceM.toFloat()) < 1.5f } >= 1)
        // Shortly after, the panel's inside end has swung with the pole (both ends meet the poles).
        repeat(6) { s.update(1.0 / 60) }
        val f2 = SceneBuilder.build(s.snapshot(), 0.0)
        val panel = f2.boxes.single { it.sy == SceneStyle.PANEL_HEIGHT && it.tiltRad != 0f }
        val m = Mat4.boxModel(panel)
        val endA = Mat4.transform(m, -0.5f, 0f, 0f); val endB = Mat4.transform(m, 0.5f, 0f, 0f)
        val outerX = (g.centerX + kotlin.math.sign(g.centerX) * g.widthM / 2).toFloat()
        val nearOuter = listOf(endA, endB).minBy { abs(it[0] - outerX) }
        assertEquals(outerX, nearOuter[0], 0.12f); assertEquals(-g.distanceM.toFloat(), nearOuter[2], 0.12f)
        val other = if (nearOuter === endA) endB else endA
        assertTrue(other[2] < -g.distanceM.toFloat() - 0.3f, "inside end swung away with the pole")
        assertEquals(1, snap.gatesPassed)
    }

    @Test fun clackIsShortLoudAtTheStartAndQuietAtTheEnd() {
        val m = ClackSound.mono()
        assertEquals((ClackSound.LENGTH_S * ClackSound.SAMPLE_RATE).toInt(), m.size)
        assertEquals(0.9f, m.maxOf { abs(it) }, 1e-4f)
        val n = m.size
        fun rms(a: Int, b: Int) = kotlin.math.sqrt((a until b).sumOf { (m[it] * m[it]).toDouble() } / (b - a))
        assertTrue(rms(0, n / 10) > 10 * rms(n * 8 / 10, n), "decays")
        assertTrue(abs(m.last()) < 0.01f, "no click at the end")
        val l = ClackSound.stereo(-1f)
        val left = (0 until l.size / 2).sumOf { abs(l[2 * it].toInt()) }; val right = (0 until l.size / 2).sumOf { abs(l[2 * it + 1].toInt()) }
        assertTrue(left > 2 * right && right > 0, "red/left gate is louder on the left, never silent on the right")
    }

    @Test fun writeKnockFilmstripAndClackWav() {
        val dir = File(System.getProperty("preview.dir") ?: "build/preview").apply { mkdirs() }
        File(dir, "gate_clack.wav").writeBytes(ClackSound.wav(0f))
        File(dir, "gate_clack_left.wav").writeBytes(ClackSound.wav(-1f))
        val s = TreadmillSession(TreadmillSettings(secondsBetweenGates = 2.0, countInSeconds = 3))
        s.start(); while (s.status != TreadmillStatus.RUNNING) s.update(1.0 / 60)
        while (s.gatesPassed < 1) s.update(1.0 / 240)
        val hitT = s.elapsedSeconds
        val r = PreviewRenderer(1280, 720)
        val times = listOf(-0.15, 0.0, 0.05, 0.11, 0.2, 0.32, 0.5)
        val strip = java.awt.image.BufferedImage(640 * 4, 360 * 2, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g2 = strip.createGraphics()
        val session2 = TreadmillSession(TreadmillSettings(secondsBetweenGates = 2.0, countInSeconds = 3))
        session2.start(); while (session2.status != TreadmillStatus.RUNNING) session2.update(1.0 / 60)
        for ((i, dt) in times.withIndex()) {
            while (session2.elapsedSeconds < hitT + dt - 1e-9) session2.update(1.0 / 240)
            val img = r.render(session2.snapshot())
            ImageIO.write(img, "png", File(dir, "knock_$i.png"))
            g2.drawImage(img, (i % 4) * 640, (i / 4) * 360, 640, 360, null)
            g2.color = java.awt.Color.YELLOW; g2.font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 26)
            g2.drawString(String.format(java.util.Locale.US, "%+.2f s", dt), (i % 4) * 640 + 16, (i / 4) * 360 + 340)
        }
        g2.dispose()
        ImageIO.write(strip, "png", File(dir, "knock_filmstrip.png"))

        // The hit at the chosen 5 m, scene only (no HUD).
        val cmp = java.awt.image.BufferedImage(640 * 4, 360, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g3 = cmp.createGraphics()
        for ((row, zone) in listOf(5.0).withIndex()) {
            val s3 = TreadmillSession(TreadmillSettings(secondsBetweenGates = 2.0, countInSeconds = 3))
            s3.start(); while (s3.status != TreadmillStatus.RUNNING) s3.update(1.0 / 60)
            for ((i, dt) in listOf(-0.15, 0.05, 0.11, 0.32).withIndex()) {
                while (s3.elapsedSeconds < hitT + dt - 1e-9) s3.update(1.0 / 240)
                val img = r.renderFrame(SceneBuilder.build(s3.snapshot(), 0.0, zone))
                g3.drawImage(img, i * 640, row * 360, 640, 360, null)
                g3.color = java.awt.Color.YELLOW; g3.font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 24)
                g3.drawString(String.format(java.util.Locale.US, "%.0f m · %+.2f s", zone, dt), i * 640 + 16, row * 360 + 340)
            }
        }
        g3.dispose()
        ImageIO.write(cmp, "png", File(dir, "knock_5m.png"))
    }
}
