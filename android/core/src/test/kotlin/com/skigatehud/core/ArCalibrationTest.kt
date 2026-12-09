package com.skigatehud.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArCalibrationTest {
    @Test fun encodeDecodeRoundTripAndBadInputGivesDefaults() {
        val c = ArCalibration(0.12f, -0.05f, 0.03f, -2.5f, 1.25f, 4.5f)
        val d = ArCalibration.decode(c.encode())
        assertEquals(c.centerX, d.centerX, 1e-4f); assertEquals(c.centerY, d.centerY, 1e-4f)
        assertEquals(c.eyeShift, d.eyeShift, 1e-4f); assertEquals(c.rollDeg, d.rollDeg, 1e-3f)
        assertEquals(c.sizeScale, d.sizeScale, 1e-4f); assertEquals(c.distanceOffsetM, d.distanceOffsetM, 1e-2f)
        listOf(null, "", "v1;1;2", "v2;0;0;0;0;1;0", "v1;a;0;0;0;1;0", "v1;0;0;0;0;0;0").forEach { assertTrue(ArCalibration.decode(it).isDefault) }
        // Out-of-range values are clamped to what the screen offers.
        val big = ArCalibration.decode("v1;5;-5;1;90;9;100")
        assertEquals(ArCalibration.MAX_CENTER, big.centerX); assertEquals(-ArCalibration.MAX_CENTER, big.centerY)
        assertEquals(ArCalibration.MAX_ROLL, big.rollDeg); assertEquals(ArCalibration.MAX_SIZE, big.sizeScale); assertEquals(ArCalibration.MAX_DIST, big.distanceOffsetM)
        assertTrue(ArCalibration.DEFAULT.describe().startsWith("Not calibrated"))
    }

    @Test fun sizeScaleNarrowsTheFieldOfView() {
        assertEquals(23.5f, ArCalibration.DEFAULT.scaledFovYDeg(23.5f), 1e-4f)
        val f = ArCalibration(sizeScale = 2f).scaledFovYDeg(23.5f)
        assertEquals(Math.tan(Math.toRadians(23.5 / 2)) / 2, Math.tan(Math.toRadians(f / 2.0)), 1e-6)
    }

    @Test fun rolledUpStaysPerpendicularToForward() {
        val up = ArCalibration(rollDeg = 7f).rolledUp(0.3f, -0.1f, -1f)
        val dot = up[0] * 0.3f + up[1] * -0.1f + up[2] * -1f
        assertEquals(0f, dot, 0.12f) // lookAt re-orthogonalises; the roll is about forward
        val level = ArCalibration(rollDeg = 7f).rolledUp(0f, 0f, -1f)
        assertEquals(Math.cos(Math.toRadians(7.0)), level[1].toDouble(), 1e-6)
        assertEquals(1f, kotlin.math.sqrt(level[0] * level[0] + level[1] * level[1] + level[2] * level[2]), 1e-5f)
    }

    @Test fun stereoEyesAreLeftThenRightAlongTheCameraRight() {
        val f = SceneFrame(CameraPose(0f, 1.7f, 0f, 0f, 1.7f, -10f), emptyList(), stereoIpdM = 0.064f)
        val e = FrameProjection.eyes(f)
        assertEquals(listOf(-1, 1), e.map { it.first })
        assertEquals(-0.032f, e[0].second.eyeX, 1e-6f); assertEquals(0.032f, e[1].second.eyeX, 1e-6f)
        assertEquals(1, FrameProjection.eyes(f.copy(stereoIpdM = 0f)).size)
    }
}
