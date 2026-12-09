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

    @Test fun partlyHiddenGatesForeshorteningAndSuggestedPitch() {
        // A low rise 40-45 m out hides the foot of a gate at 100 m but not its pole tops.
        val rise = object : Ground {
            override fun heightAt(e: Enu) = if (e.north in 40.0..45.0) 1.2 else 0.0
            override val description = "test rise"
        }
        val g = { e: Enu, c: com.skigatehud.core.GateColor -> GeoGate(proj.toGeo(e), c, widthM = 4.0) }
        val c = GeoCourse("r", listOf(g(Enu(0.0, 20.0), com.skigatehud.core.GateColor.RED), g(Enu(0.0, 100.0), com.skigatehud.core.GateColor.BLUE)))
        val r = ArPreview.build(c, proj, rise, Enu(0.0, 0.0), 1.7, 0.0, 0.0, 23.5f, 1.7f)
        assertFalse(r.gates[1].hiddenBySlope); assertTrue(r.gates[1].baseHidden); assertFalse(r.gates[0].baseHidden)
        // Seen straight down the course: full width, 2·atan(2/20).
        assertEquals(Math.toDegrees(2 * kotlin.math.atan(2.0 / 20)), r.gates[0].angularWidthDeg, 0.05)
        // Seen from the side the gate is foreshortened to almost nothing.
        val side = ArPreview.build(c, proj, rise, Enu(-30.0, 20.0), 1.7, 90.0, 0.0, 23.5f, 1.7f)
        assertTrue(side.gates[0].angularWidthDeg < 0.5)
        // Suggested pitch: gates ahead below the eye give a downward pitch; none ahead gives the fallback.
        val flat = object : Ground { override fun heightAt(e: Enu) = -0.1 * e.north; override val description = "slope" }
        val down = ArPreview.build(c, proj, flat, Enu(0.0, 0.0), 1.7, 0.0, 0.0, 23.5f, 1.7f)
        assertTrue(ArPreview.suggestedPitchDeg(down.gates) < -2.0)
        assertEquals(-6.0, ArPreview.suggestedPitchDeg(emptyList()), 0.0)
        // The calibration's distance offset moves the eye back along the view direction.
        val back = ArPreview.build(c, proj, rise, Enu(0.0, 0.0), 1.7, 0.0, 0.0, 23.5f, 1.7f, calibration = com.skigatehud.core.ArCalibration(distanceOffsetM = 5f))
        assertEquals(-5.0, back.eye.north, 1e-9); assertEquals(25.0, back.gates[0].distanceM, 1e-6)
        assertTrue(back.frame.calibration != null); assertTrue(r.frame.calibration == null)
    }

    @Test fun inspectionCamerasAndOffRunGates() {
        val local = course.gates.map { proj.toLocal(it.point) }
        val s = course.start?.let(proj::toLocal); val f = course.finish?.let(proj::toLocal)
        CourseInspection.View.values().forEach { v -> assertTrue(v.name, CourseInspection.camera(v, local, s, f, 3) != null) }
        val gate = CourseInspection.camera(CourseInspection.View.GATE, local, s, f, 3)!!
        assertEquals(local[3].east, gate.center.east, 1e-9)
        val toNext = (Math.toDegrees(kotlin.math.atan2(local[4].east - local[3].east, local[4].north - local[3].north)) + 360) % 360
        assertEquals(toNext, gate.yawDeg, 1e-9)
        val fromStart = CourseInspection.camera(CourseInspection.View.FROM_START, local, s, f)!!
        val fromFinish = CourseInspection.camera(CourseInspection.View.FROM_FINISH, local, s, f)!!
        assertEquals(180.0, ((fromFinish.yawDeg - fromStart.yawDeg) % 360 + 360) % 360, 1e-9)
        // Off-run: everything east of the course centre "off the run".
        val cx = local.sumOf { it.east } / local.size
        val off = CourseInspection.offRun(local) { it.east <= cx }
        assertEquals(local.indices.filter { local[it].east > cx }, off)
        val lines = CourseInspection.lines(course, local, off.toSet())
        assertEquals(course.gates.size, lines.size)
        assertTrue(lines[0].isRed && !lines[1].isRed)
        assertTrue(lines.filter { it.offRun == true }.all { "OFF RUN" in it.format() })
        assertTrue(lines.drop(1).all { it.fromPrevM != null && it.elevationM != null })
        assertEquals(null, CourseInspection.camera(CourseInspection.View.OVERVIEW, emptyList(), null, null))
    }

    @Test fun air2VerticalFieldOfView() {
        assertEquals(23.5, ArPreview.verticalFovDeg(46.0, 1920, 1080), 0.1)
        assertTrue("not world-locked" in ArPreview.Tracking.HEAD_RELATIVE.label)
        ArPreview.Tracking.values().forEach { assertTrue(it.label.contains("not world-locked")) }
    }
}
