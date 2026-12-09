package com.skigatehud.core.geo

import com.skigatehud.core.GateColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v5.3 course creator: presets, target length, ski-terrain check and the preview summary, on the real Buck Hill lidar. */
class CourseCreatorTest {
    private val proj = BuckHillTest.proj
    private val ground = BuckHillTest.ground
    private val route by lazy { SlopeRouter.route(ground, proj.toLocal(BuckHillTest.SUMMIT), proj.toLocal(BuckHillTest.BASE)) }

    @Test fun trimToKeepsTheFirstMetres() {
        val line = listOf(Enu(0.0, 0.0), Enu(0.0, 10.0), Enu(10.0, 10.0))
        val t = Polyline.trimTo(line, 15.0)
        assertEquals(15.0, Polyline.length(t), 1e-9)
        assertEquals(Enu(5.0, 10.0), t.last())
        assertTrue(Polyline.trimTo(line, 50.0) === line)
    }

    @Test fun difficultyPresetSetsSpacingAndWidth() {
        val d = CourseGenerator.Difficulty.GIANT_SLALOM
        val r = CourseGenerator.alongRoute(route, proj, CourseGenerator.Settings(gateCount = null, spacingM = d.spacingM, courseWidthM = d.courseWidthM, difficulty = d), ground)
        assertEquals(CourseGenerator.countFor(route.lengthM, d.spacingM), r.course.gates.size)
        assertEquals(12.0, r.courseWidthM, 1e-9)
        assertTrue(r.spacingM in 20.0..30.0)
        // Buck Hill's main face is steeper than the Easy preset's warning angle.
        val easy = CourseGenerator.alongRoute(route, proj, CourseGenerator.Settings(difficulty = CourseGenerator.Difficulty.EASY), ground)
        assertTrue(easy.warnings.toString(), easy.warnings.any { "steep for the “Easy” preset" in it })
    }

    @Test fun targetLengthShortensTheCourse() {
        val r = CourseGenerator.alongRoute(route, proj, CourseGenerator.Settings(gateCount = 6, lengthM = 120.0), ground)
        assertEquals(120.0, r.lineLengthM, 0.5)
        assertEquals(120.0 / 7, r.spacingM, 0.1)
        assertEquals(proj.toLocal(r.course.finish!!).let { Polyline.length(listOf(proj.toLocal(r.course.start!!), it)) } <= 120.5, true)
        val long = CourseGenerator.alongRoute(route, proj, CourseGenerator.Settings(gateCount = 6, lengthM = 5000.0), ground)
        assertEquals(route.lengthM, long.lineLengthM, 1e-6)
        assertTrue(long.warnings.any { "asked for 5000 m" in it })
    }

    @Test fun gatesArePulledOntoMappedTerrainOrReported() {
        // A pretend "run" 3 m either side of the course line: gates offset 6 m are pulled in.
        val narrow = { e: Enu -> Polyline.distanceTo(e, route.points) <= 3.0 }
        val r = CourseGenerator.alongRoute(route, proj, CourseGenerator.Settings(gateCount = 8, courseWidthM = 12.0), ground, onSkiTerrain = narrow)
        assertTrue(r.terrainCheck.checked)
        assertTrue(r.terrainCheck.ok)
        assertEquals(8, r.terrainCheck.pulledIn.size)
        r.course.gates.forEach { assertTrue(Polyline.distanceTo(proj.toLocal(it.point), route.points) <= 3.0 + 1e-6) }
        // Nothing mapped at all: every gate is reported, none is moved or dropped.
        val none = CourseGenerator.alongRoute(route, proj, CourseGenerator.Settings(gateCount = 5), ground, onSkiTerrain = { false })
        assertEquals(listOf(0, 1, 2, 3, 4), none.terrainCheck.outside)
        assertEquals(5, none.course.gates.size)
        assertTrue(none.warnings.any { "off mapped runs" in it })
        // No run data: the check is "not done", never "passed".
        val unchecked = CourseGenerator.alongRoute(route, proj, CourseGenerator.Settings(gateCount = 5), ground)
        assertFalse(unchecked.terrainCheck.checked); assertFalse(unchecked.terrainCheck.ok)
        assertTrue("not done" in unchecked.terrainCheck.describe())
    }

    @Test fun summaryListsEveryGateWithCoordinatesAndElevation() {
        val r = CourseGenerator.alongRoute(route, proj, CourseGenerator.Settings(gateCount = 10, courseWidthM = 8.0), ground)
        val s = CoursePreview.of(r.course)
        assertEquals(10, s.rows.size)
        s.rows.forEachIndexed { i, row ->
            assertEquals(if (i % 2 == 0) GateColor.RED else GateColor.BLUE, row.gate.color)
            assertNotNull(row.gate.point.altM); assertNotNull(row.fromPrevM); assertNotNull(row.dropFromPrevM)
        }
        assertEquals(r.dropM!!, s.dropM!!, 1e-6)
        assertTrue(s.lengthM > r.lineLengthM * 0.9)
        assertTrue(s.spacingMinM!! <= s.spacingAvgM!! && s.spacingAvgM!! <= s.spacingMaxM!!)
        assertTrue(s.steepestDeg!! in 5.0..45.0)
        assertTrue(s.formatRow(s.rows[0]).contains("red"))
        // Without terrain nothing is invented.
        val flat = CoursePreview.of(GeoCourse("x", r.course.gates.map { it.copy(point = it.point.copy(altM = null)) }))
        assertNull(flat.dropM); assertNull(flat.steepestDeg); assertNull(flat.rows[1].dropFromPrevM)
    }

    @Test fun contoursFollowTheRealElevation() {
        val lines = Contours.build(ground, Enu(0.0, 0.0), 300.0, cellM = 4.0, intervalM = 5.0)
        val levels = lines.map { it.elevationM }.toSortedSet()
        assertTrue("levels $levels", levels.size >= 10)
        assertTrue(levels.all { it % 5.0 == 0.0 })
        // Linear interpolation across 4 m cells: within about a metre on steep ground, much less on average.
        val errs = lines.flatMap { l -> l.points.map { kotlin.math.abs(ground.elevationAt(it)!! - l.elevationM) } }
        assertTrue("max ${errs.max()}", errs.max() < 1.5)
        assertTrue("mean ${errs.average()}", errs.average() < 0.15)
        assertTrue(lines.any { it.points.size > 50 }) // joined into long polylines, not loose segments
    }
}
