package com.skigatehud.core.redesign

import com.skigatehud.core.BoxItem
import com.skigatehud.core.CameraPose
import com.skigatehud.core.Mat4
import com.skigatehud.core.ScreenMath
import com.skigatehud.core.geo.CourseProgress
import com.skigatehud.core.geo.CourseSummary
import com.skigatehud.core.geo.Enu
import com.skigatehud.core.geo.Geo
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.GeoPoint
import com.skigatehud.core.geo.Gpx
import com.skigatehud.core.geo.HillModel
import com.skigatehud.core.geo.HillSource
import com.skigatehud.core.geo.LocalProjection
import com.skigatehud.core.GateColor
import com.skigatehud.core.gps.DescentAccumulator
import com.skigatehud.core.gps.FakeGps
import com.skigatehud.core.gps.PersonalBests
import com.skigatehud.core.gps.RunDelta
import com.skigatehud.core.gps.RunRecorder
import com.skigatehud.core.gps.RunStats
import com.skigatehud.core.gps.RunSummary
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RedesignCoreTest {
    private val start = GeoPoint(47.13, 10.265)

    private fun line(n: Int, bearing: Double = 180.0, spacing: Double = 12.0, slope: Double? = null): GeoCourse {
        var c = GeoCourse("T", emptyList(), hill = "Test Hill", slopeDeg = slope)
        for (i in 0 until n) c = c.withGate(Geo.destination(start, bearing, spacing * i))
        return c
    }

    @Test fun descentIgnoresNoiseAndCountsDrops() {
        val d = DescentAccumulator()
        assertNull(d.totalM)
        listOf(100.0, 102.0, 99.0, 101.0).forEach { d.add(it) }
        assertEquals(0.0, d.totalM!!, 1e-9)
        listOf(90.0, 80.0, 84.0, 70.0).forEach { d.add(it) }
        assertEquals(30.0, d.totalM!!, 1.0)
    }

    @Test fun userSlopeFallsAlongCourse() {
        val c = line(5, bearing = 180.0, slope = 20.0)
        val proj = c.projection()!!
        val hill = HillModel.of(c, proj)
        assertEquals(HillSource.USER_SLOPE, hill.source)
        assertEquals(20.0, hill.slopeDeg, 1e-6)
        assertEquals(180.0, hill.fallLineDeg!!, 1e-6)
        val s = CourseSummary.of(c)
        assertEquals(5, s.gateCount)
        assertEquals(48.0, s.lengthM, 0.1)
        assertEquals(48.0 * kotlin.math.tan(Math.toRadians(20.0)), s.dropM!!, 0.1)
        assertTrue(!s.dropSource.measured)
    }

    @Test fun gpsAltitudePlaneFit() {
        val proj = LocalProjection(start)
        // True plane: falls 0.3 m per m toward the south, plus a zig-zag so gates aren't collinear.
        val gates = (0 until 6).map { i ->
            val e = Enu(if (i % 2 == 0) -4.0 else 4.0, -12.0 * i)
            proj.toGeo(e, altM = 2000.0 + 0.3 * e.north)
        }
        var c = GeoCourse("fit", emptyList())
        gates.forEach { c = c.copy(gates = c.gates + com.skigatehud.core.geo.GeoGate(it, GateColor.RED)) }
        val hill = HillModel.of(c, c.projection()!!)
        assertEquals(HillSource.GPS_ALTITUDE, hill.source)
        assertEquals(0.3, hill.gradNorth, 1e-3)
        assertEquals(0.0, hill.gradEast, 1e-3)
        assertEquals(60.0 * 0.3, CourseSummary.of(c).dropM!!, 0.1)
        // Collinear gates: no plane, drawn flat and drop unknown.
        val flat = line(4).let { l -> l.copy(gates = l.gates.map { it.copy(point = it.point.copy(altM = 2000.0)) }) }
        assertEquals(HillSource.NONE, HillModel.of(flat, flat.projection()!!).source)
        assertNull(CourseSummary.of(flat).dropM)
    }

    @Test fun courseProgressAlongLine() {
        val c = line(5)
        val mid = Geo.destination(Geo.destination(start, 180.0, 30.0), 90.0, 3.0)
        val p = assertNotNull(CourseProgress.of(c, mid))
        assertEquals(30.0, p.alongM, 0.2)
        assertEquals(3.0, p.offsetM, 0.2)
        assertEquals(3, p.gatesPassed)
        assertEquals(0.625, p.fraction, 0.01)
        assertNull(CourseProgress.of(c, Geo.destination(start, 90.0, 200.0)))
        assertNull(CourseProgress.of(line(1), start))
    }

    @Test fun editOperationsKeepColoursAndShape() {
        val c = line(4)
        val d = c.withoutGate(1)
        assertEquals(3, d.gates.size)
        assertEquals(listOf(GateColor.RED, GateColor.BLUE, GateColor.RED), d.gates.map { it.color })
        val target = Geo.destination(start, 90.0, 5.0)
        val m = c.movedGate(2, target.copy(altM = 1999.0))
        assertTrue(Geo.distanceM(m.gates[2].point, target) < 0.01)
        assertNull(m.gates[2].point.altM)
        val r = c.rotated(90.0)
        assertEquals(270.0, r.bearingDeg!!, 0.1) // south turned clockwise by 90 = west
        assertEquals(c.lengthM, r.lengthM, 0.05)
        assertEquals(c.gates[0].point, r.gates[0].point)
    }

    @Test fun gpxKeepsHillAndSlope() {
        val c = line(3, slope = 18.5)
        val back = Gpx.read(Gpx.writeCourse(c).byteInputStream()).course!!
        assertEquals("Test Hill", back.hill)
        assertEquals(18.5, back.slopeDeg!!, 1e-6)
        val rec = RunRecorder()
        val fixes = FakeGps.descent(20, 10.0)
        rec.start(fixes.first().elapsedNanos, fixes.first().timeMs)
        fixes.forEach { rec.onFix(it) }
        val run = rec.stop(fixes.last().elapsedNanos, "r", "T", hill = "Test Hill")
        assertEquals("Test Hill", Gpx.read(Gpx.writeRun(run).byteInputStream()).run!!.hill)
    }

    @Test fun liveStatsAverageAndDescent() {
        val rec = RunRecorder()
        val fixes = FakeGps.descent(30, 10.0, dropPerM = 0.25)
        rec.start(fixes.first().elapsedNanos, fixes.first().timeMs)
        fixes.forEach { rec.onFix(it) }
        val live = rec.live(fixes.last().elapsedNanos)
        assertEquals(10.0, live.avgSpeedMps!!, 0.5)
        assertEquals(75.0, live.descentM!!, 6.0)
        assertNotNull(live.altitudeM)
    }

    @Test fun screenMathRoundTripOnHill() {
        val cam = CameraPose(10f, 40f, 60f, 0f, 0f, -20f)
        val sm = ScreenMath(cam, 50f, 1600f, 800f)
        val gx = 0.1; val gz = 0.35 // hill in scene coordinates: y = gx·x + gz·z
        for ((x, z) in listOf(0.0 to 0.0, 15.0 to -30.0, -12.0 to -60.0)) {
            val y = gx * x + gz * z
            val p = assertNotNull(sm.project(x.toFloat(), y.toFloat(), z.toFloat()))
            val (hx, hz) = assertNotNull(sm.hitPlane(p.x, p.y, gx, gz))
            assertTrue(hypot(hx - x, hz - z) < 0.05, "($x,$z) -> ($hx,$hz)")
        }
        // Pointing at the sky misses the ground.
        assertNull(ScreenMath(CameraPose(0f, 2f, 0f, 0f, 2f, -10f), 50f, 1600f, 800f).hitPlane(800f, 10f))
    }

    @Test fun sceneSitsOnHill() {
        val c = line(5, slope = 25.0)
        val proj = c.projection()!!
        val hill = HillModel.of(c, proj)
        val cam = com.skigatehud.core.geo.GeoCameras.orbit(Enu(0.0, -24.0), 120.0, 0.0, 35.0)
        val flat = com.skigatehud.core.geo.GeoSceneBuilder.build(c, proj, cam)
        val onHill = com.skigatehud.core.geo.GeoSceneBuilder.build(c, proj, cam, hill = hill)
        assertEquals(flat.boxes.size, onHill.boxes.size)
        // Every box is raised by the hill height at its centre (last gate is 48 m down the course).
        val drop = 48.0 * kotlin.math.tan(Math.toRadians(25.0))
        val lowest = onHill.boxes.filter { abs(it.cz - 48f) < 3f }.minOf { it.cy }
        assertTrue(lowest < -drop + 1.0, "lowest=$lowest")
        assertTrue(onHill.boxes.any { it.tiltRad != 0f }, "ground lines tilted")
    }

    @Test fun boxTiltRaisesLocalX() {
        val tilt = Math.toRadians(30.0).toFloat()
        val b = BoxItem(0f, 0f, 0f, 2f, 1f, 1f, 1f, 1f, 1f, 1f, yawRad = (Math.PI / 2).toFloat(), tiltRad = tilt)
        val m = Mat4.boxModel(b)
        // Local +X end (0.5, 0, 0) of the box: north (−Z) and up.
        val p = Mat4.transform(m, 0.5f, 0f, 0f)
        assertEquals(0f, p[0], 1e-4f)
        assertEquals(kotlin.math.sin(tilt), p[1], 1e-4f)
        assertEquals(-kotlin.math.cos(tilt), p[2], 1e-4f)
    }

    @Test fun comparisonAndBests() {
        fun runOf(speed: Double, acc: Double, t0: Long): RunSummary {
            val rec = RunRecorder()
            val fixes = FakeGps.descent(40, speed, accuracyM = acc).map { it.copy(timeMs = it.timeMs + t0) }
            rec.start(fixes.first().elapsedNanos, fixes.first().timeMs)
            fixes.forEach { rec.onFix(it) }
            return RunSummary.of("$speed", rec.stop(fixes.last().elapsedNanos, "r$speed"))
        }
        val slow = runOf(8.0, 4.0, 0); val fast = runOf(12.0, 4.0, 86_400_000); val bad = runOf(20.0, 30.0, 2 * 86_400_000L)
        val d = RunDelta.of(slow.stats, fast.stats)
        assertEquals(4.0 * 3.6, d.maxSpeedKmh!!, 1.0)
        assertTrue(d.distanceM > 100)
        assertTrue(!d.lowConfidence)
        assertTrue(RunDelta.of(slow.stats, bad.stats).lowConfidence)
        val pb = PersonalBests.of(listOf(slow, fast, bad))
        assertEquals(fast, pb.maxSpeed)
        assertEquals(1, pb.excluded)
        val s = PersonalBests.series(listOf(fast, bad, slow), RunStats::maxSpeedKmh)
        assertEquals(2, s.size)
        assertTrue(s[0].second < s[1].second)
    }
}
