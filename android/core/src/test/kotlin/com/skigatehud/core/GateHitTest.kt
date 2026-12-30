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
        val samples = (0..150).map { it / 100.0 }.map { it to GateHit.knockAngleDeg(it, 50.0) }
        val peak = samples.maxBy { it.second }
        assertEquals(50.0, peak.second, 1.0)
        assertTrue(peak.first in 0.06..0.14, "peak at ${peak.first}")
        assertTrue(samples.any { it.second < -5 }, "springs past upright once")
        assertTrue(samples.filter { it.first >= 1.0 }.all { abs(it.second) < 1.0 }, "settled after 1 s")
    }

    @Test fun flashIsInTheGatesOwnColourAndFades() {
        assertEquals(1f, GateHit.flash(0.0))
        assertEquals(1f, GateHit.flash(0.05))           // held at full brightness briefly
        assertTrue(GateHit.flash(0.25) in 0.1f..0.9f)
        assertTrue(GateHit.flash(0.39) < 0.01f)
        assertEquals(0f, GateHit.flash(GateHit.FLASH_S))
        val red = GateHit.flashColor(GateColor.RED, 1f); val blue = GateHit.flashColor(GateColor.BLUE, 1f)
        assertTrue(red[0] > red[2] && blue[2] > blue[0], "red stays red, blue stays blue")
        // Even at full flash the lit colour (colour × brightness, clipped at 1) keeps its hue.
        val k = 0.82f + GateHit.FLASH_BOOST
        val litR = red.map { minOf(1f, it * k) }; val litB = blue.map { minOf(1f, it * k) }
        assertTrue(litR[1] < 0.65f * litR[0] && litB[0] < 0.65f * litB[2], "not washed out to white: $litR $litB")
        assertTrue(GateHit.flashColor(GateColor.RED, 0f).contentEquals(SceneStyle.RED))
    }

    @Test fun eachGateHasItsOwnKnockStrengthBetween30And70Degrees() {
        val peaks = (0 until 200).map { GateHit.peakDegFor(it) }
        assertTrue(peaks.all { it in 30.0..70.0 })
        assertTrue(peaks.min() < 35 && peaks.max() > 65, "uses the whole range")
        assertTrue(peaks.zipWithNext().count { abs(it.first - it.second) < 1.0 } < 25, "neighbours differ")
        assertEquals(GateHit.peakDegFor(7), GateHit.peakDegFor(7)) // the same set looks the same every time
        for (i in 0 until 20) {
            val p = GateHit.peakDegFor(i)
            val measured = (0..300).maxOf { GateHit.knockAngleDeg(it / 1000.0, p) }
            assertEquals(p, measured, 0.5)
        }
    }

    @Test fun panelFlutterIsFastSmallAndDiesOut() {
        val xs = (0..1500).map { GateHit.flutterM(it / 1000.0) }
        assertTrue(xs.maxOf { abs(it) } in 0.05..GateHit.FLUTTER_M)
        val crossings = xs.subList(0, 600).zipWithNext().count { (a, b) -> a * b < 0 }
        assertTrue(crossings >= 6, "flutters several times in 0.6 s ($crossings)")
        assertTrue(xs.subList(1000, 1501).all { abs(it) < 0.005 }, "settled after 1 s")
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
        // The panel is two halves (for the flutter) that meet in the middle; its outer end stays on
        // the outside pole and its inner end has swung away with the knocked pole.
        val halves = f2.boxes.filter { it.sy == SceneStyle.PANEL_HEIGHT && abs(it.cz + g.distanceM.toFloat()) < 2.5f }
        assertEquals(2, halves.size)
        val ends = halves.flatMap { h -> val m = Mat4.boxModel(h); listOf(Mat4.transform(m, -0.5f, 0f, 0f), Mat4.transform(m, 0.5f, 0f, 0f)) }
        val outerX = (g.centerX + kotlin.math.sign(g.centerX) * g.widthM / 2).toFloat()
        val nearOuter = ends.minBy { abs(it[0] - outerX) }
        assertEquals(outerX, nearOuter[0], 0.12f); assertEquals(-g.distanceM.toFloat(), nearOuter[2], 0.12f)
        assertTrue(ends.minOf { it[2] } < -g.distanceM.toFloat() - 0.3f, "inside end swung away with the pole")
        // The two halves overlap in the middle: no gap.
        val outerHalf = halves.minBy { abs(it.cx - outerX) }; val innerHalf = halves.maxBy { abs(it.cx - outerX) }
        fun ends(b: BoxItem) = Mat4.boxModel(b).let { m -> listOf(Mat4.transform(m, -0.5f, 0f, 0f), Mat4.transform(m, 0.5f, 0f, 0f)) }
        val outerTip = ends(outerHalf).maxBy { abs(it[0] - outerX) }
        val innerTip = ends(innerHalf).minBy { abs(it[0] - outerX) }
        assertTrue(abs(innerTip[0] - outerX) < abs(outerTip[0] - outerX), "halves overlap")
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
        val times = listOf(-0.15, 0.0, 0.05, 0.11, 0.2, 0.32, 0.5, 0.8)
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

        // Six consecutive gates, each at its peak (0.1 s after its hit): the knock differs per gate.
        val peaks = java.awt.image.BufferedImage(640 * 3, 360 * 2, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g4 = peaks.createGraphics()
        val s4 = TreadmillSession(TreadmillSettings(secondsBetweenGates = 2.0, countInSeconds = 3, gateCount = 10))
        s4.start(); while (s4.status != TreadmillStatus.RUNNING) s4.update(1.0 / 60)
        for (k in 0 until 6) {
            while (s4.gatesPassed < k + 1) s4.update(1.0 / 240)
            val t0 = s4.elapsedSeconds
            while (s4.elapsedSeconds < t0 + 0.1) s4.update(1.0 / 240)
            g4.drawImage(r.renderFrame(SceneBuilder.build(s4.snapshot(), 0.0)), (k % 3) * 640, (k / 3) * 360, 640, 360, null)
            g4.color = java.awt.Color.YELLOW; g4.font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 24)
            g4.drawString(String.format(java.util.Locale.US, "gate %d · peak %.0f°", k + 1, GateHit.peakDegFor(k)), (k % 3) * 640 + 16, (k / 3) * 360 + 340)
        }
        g4.dispose()
        ImageIO.write(peaks, "png", File(dir, "knock_per_gate.png"))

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
