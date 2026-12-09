package com.skigatehud.core.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArPreviewTest {
    private val proj = BuckHillTest.proj
    private val ground = BuckHillTest.ground
    private val course by lazy {
        val r = SlopeRouter.route(ground, proj.toLocal(BuckHillTest.SUMMIT), proj.toLocal(BuckHillTest.BASE))
        CourseGenerator.alongRoute(r, proj, CourseGenerator.Settings(gateCount = 10, courseWidthM = 8.0), ground).course
    }

    @Test fun viewpointsAreStartEachGateAndFinish() {
        val v = ArPreview.viewpoints(course, proj)
        assertEquals(course.gates.size + 2, v.size)
        assertEquals("Start", v.first().label)
        assertTrue(v.last().label.startsWith("Finish"))
        // The start looks down the course: towards the middle of the first four gates.
        val ahead = course.gates.take(4).map { proj.toLocal(it.point) }
        val c = Enu(ahead.sumOf { it.east } / 4, ahead.sumOf { it.north } / 4)
        val b = (Math.toDegrees(kotlin.math.atan2(c.east - v[0].pos.east, c.north - v[0].pos.north)) + 360) % 360
        assertEquals(b, v[0].headingDeg, 1e-9)
    }

    @Test fun sceneHasOnlyGatesOnBlackAndReportsVisibility() {
        val vp = ArPreview.viewpoints(course, proj).first()
        val r = ArPreview.build(course, proj, ground, vp.pos, 1.7, vp.headingDeg, -8.0, 23.5f, 16f / 9f)
        assertEquals(course.gates.size, r.gates.size)
        assertTrue(r.frame.terrain == null)
        assertTrue(r.frame.boxes.isNotEmpty())
        // No grey grid or arrow: every box is a gate colour, white trim or the dark hinge.
        r.frame.boxes.forEach { b ->
            val red = b.r > 0.6f && b.g < 0.4f; val blue = b.b > 0.6f && b.r < 0.4f
            val white = b.r > 0.85f && b.g > 0.85f && b.b > 0.85f; val hinge = b.r < 0.2f && b.g < 0.2f && b.b < 0.2f
            assertTrue("unexpected box colour ${b.r},${b.g},${b.b}", red || blue || white || hinge)
        }
        // Facing down the course from the start, most of the first gates are in the 46° view.
        assertTrue(r.gates.take(6).count { it.inView && !it.hiddenBySlope } >= 4)
        assertTrue(r.gates.zipWithNext().all { (a, b) -> a.distanceM < b.distanceM + 15 })
        assertEquals(0f, r.frame.stereoIpdM)
        assertEquals(0.063f, ArPreview.build(course, proj, ground, vp.pos, 1.7, vp.headingDeg, -8.0, 23.5f, 16f / 9f, 0.063f).frame.stereoIpdM)
    }

    @Test fun aRidgeHidesWhatIsBehindIt() {
        val ridge = object : Ground {
            override fun heightAt(e: Enu) = if (e.north in 40.0..45.0) 5.0 else 0.0
            override val description = "test ridge"
        }
        assertTrue(ArPreview.blocked(ridge, Enu(0.0, 0.0), 1.7, Enu(0.0, 100.0), 1.8))
        assertFalse(ArPreview.blocked(ridge, Enu(0.0, 0.0), 1.7, Enu(0.0, 30.0), 1.8))
        val c = GeoCourse("r", listOf(GeoGate(proj.toGeo(Enu(0.0, 20.0)), com.skigatehud.core.GateColor.RED),
            GeoGate(proj.toGeo(Enu(0.0, 100.0)), com.skigatehud.core.GateColor.BLUE)))
        val r = ArPreview.build(c, proj, ridge, Enu(0.0, 0.0), 1.7, 0.0, 0.0, 23.5f, 1.7f)
        assertFalse(r.gates[0].hiddenBySlope); assertTrue(r.gates[1].hiddenBySlope)
    }

    @Test fun air2VerticalFieldOfView() {
        assertEquals(23.5, ArPreview.verticalFovDeg(46.0, 1920, 1080), 0.1)
        assertTrue("not world-locked" in ArPreview.Tracking.HEAD_RELATIVE.label)
        ArPreview.Tracking.values().forEach { assertTrue(it.label.contains("not world-locked")) }
    }
}
