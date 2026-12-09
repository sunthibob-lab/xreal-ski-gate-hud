package com.skigatehud.core.geo

import com.skigatehud.core.cam.GeoArPreview
import com.skigatehud.core.gps.FixSource
import com.skigatehud.core.gps.GpsFix
import com.skigatehud.core.gps.RecordedRun
import com.skigatehud.core.gps.SpeedSource
import com.skigatehud.core.gps.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Real-gate mapping: survey records, provenance through edits and GPX, track comparison and the
 * camera sighting. All positions here are SYNTHETIC test data, not measurements.
 */
class RealGateTest {
    private val origin = GeoPoint(44.7232, -93.2870)

    private fun fix(p: GeoPoint, acc: Double?, n: Long, src: FixSource = FixSource.GPS, speed: Double? = 0.0) =
        GpsFix(1_700_000_000_000L + n * 1000, n * 1_000_000_000L, p.lat, p.lon, null, acc, null, speed, null, null, src)

    @Test fun surveyAveragesStationaryGpsAndRejectsTheRest() {
        val s = GateSurveyor()
        // Scatter of ±1.5 m around a point 10 m east of the origin.
        val truth = Geo.destination(origin, 90.0, 10.0)
        repeat(GateSurveyor.MIN_SAMPLES) { i ->
            val p = Geo.destination(truth, i * 360.0 / GateSurveyor.MIN_SAMPLES, 1.5)
            assertEquals(GateSurveyor.Outcome.ACCEPTED, s.add(fix(p, 3.0 + (i % 3), i.toLong())))
        }
        assertEquals(GateSurveyor.Outcome.DUPLICATE, s.add(fix(truth, 3.0, 0)))
        assertEquals(GateSurveyor.Outcome.NOT_GPS, s.add(fix(truth, 3.0, 100, FixSource.NETWORK)))
        assertEquals(GateSurveyor.Outcome.TOO_INACCURATE, s.add(fix(truth, 30.0, 101)))
        assertEquals(GateSurveyor.Outcome.NO_ACCURACY, s.add(fix(truth, null, 102)))
        assertEquals(GateSurveyor.Outcome.MOVING, s.add(fix(truth, 3.0, 103), speedMps = 2.0))
        assertEquals(4, s.rejected)
        val (p, survey) = s.result()!!
        assertTrue(Geo.distanceM(p, truth) < 0.3)
        assertEquals(1.5, survey.spreadM, 0.05)
        assertEquals(4.0, survey.accuracyM, 1e-9)      // median of 3,4,5,...
        assertEquals(4.0, survey.uncertaintyM, 1e-9)   // max(4.0, 2 × 1.5)
        assertTrue(survey.verified)
        assertEquals(19.0, survey.durationS, 1e-9)
        // A bad sky: big scatter makes it "low accuracy", never verified.
        assertFalse(GateSurvey(20, 4.0, 3.5, 0, 20.0).verified)
        assertNull(GateSurveyor().apply { add(fix(truth, 3.0, 1)) }.result())
    }

    private fun mixedCourse(): GeoCourse {
        val sv = GateSurvey(25, 2.8, 0.9, 1_700_000_000_000L, 31.0)
        return GeoCourse("Real", emptyList())
            .withGate(Geo.destination(origin, 180.0, 20.0), source = GateSource.SURVEYED, survey = sv)
            .withGate(Geo.destination(origin, 180.0, 40.0), source = GateSource.MAP_ESTIMATE)
            .withGate(Geo.destination(origin, 180.0, 60.0))
    }

    @Test fun provenanceSurvivesGpxAndHandEditsDowngradeSurveys() {
        val c = mixedCourse()
        assertEquals(listOf(GateStatus.VERIFIED, GateStatus.MAP_ESTIMATE, GateStatus.PLANNED), c.gates.map { it.status })
        val xml = Gpx.writeCourse(c)
        assertTrue(xml, xml.contains("<cmt>Verified on site ±2.8 m</cmt>"))
        val back = Gpx.read(xml.byteInputStream()).course!!
        assertEquals(c.gates.map { it.source }, back.gates.map { it.source })
        assertEquals(c.gates[0].survey!!.samples, back.gates[0].survey!!.samples)
        assertEquals(2.8, back.gates[0].uncertaintyM!!, 1e-9)
        // Old files (no source) stay planned; a "SURVEYED" tag without its record cannot show accuracy.
        val old = xml.replace(Regex("<sgh:source>[A-Z_]+</sgh:source>"), "")
        assertTrue(Gpx.read(old.byteInputStream()).course!!.gates.all { it.source == GateSource.PLANNED })
        val noRecord = xml.replace(Regex("<sgh:survey [^>]*/>"), "")
        assertEquals(GateSource.MAP_ESTIMATE, Gpx.read(noRecord.byteInputStream()).course!!.gates[0].source)
        // Dragging a surveyed gate: no longer a survey.
        val moved = c.movedGate(0, Geo.destination(origin, 180.0, 21.0), null)
        assertEquals(GateStatus.MAP_ESTIMATE, moved.gates[0].status); assertNull(moved.gates[0].survey)
        // Moving a planned gate keeps it planned; re-surveying replaces position and record.
        assertEquals(GateSource.PLANNED, c.movedGate(2, origin, null).gates[2].source)
        val re = moved.surveyedGate(0, origin, GateSurvey(20, 3.0, 1.0, 0, 20.0))
        assertEquals(GateStatus.VERIFIED, re.gates[0].status)
        assertEquals(GateSource.MAP_ESTIMATE, c.withSource(2, GateSource.MAP_ESTIMATE).gates[2].source)
        assertEquals(1, c.statusCounts()[GateStatus.VERIFIED])
    }

    private fun run(points: List<Pair<GeoPoint, Double>>) = RecordedRun("synthetic", 0L,
        points.mapIndexed { i, (p, acc) -> TrackPoint(fix(p, acc, i.toLong(), speed = 5.0), 0, 5.0, SpeedSource.DOPPLER) }, null)

    @Test fun trackComparisonReportsDistanceSideAndUncertaintyNeverPassOrMiss() {
        val c = mixedCourse() // gates due south of the origin, course heading 180°
        // SYNTHETIC track: straight line 9 m west of the gates (west = right when facing south), ±3 m fixes,
        // plus one terrible fix that must be ignored.
        val line = (0..40).map { i -> Geo.destination(Geo.destination(origin, 180.0, i * 2.0), 270.0, 9.0) to 3.0 } +
            listOf(Geo.destination(origin, 180.0, 40.0) to 50.0)
        val r = CourseTrackComparison.compare(c, run(line))
        assertEquals(41, r.usedFixes); assertEquals(1, r.droppedFixes)
        assertTrue(r.inOrder)
        val g0 = r.gates[0]
        assertEquals(9.0, g0.closestM!!, 0.05)
        assertEquals(CourseTrackComparison.Side.RIGHT, g0.side)
        assertEquals(Math.sqrt(3.0 * 3.0 + 2.8 * 2.8), g0.combinedM!!, 1e-6)
        assertTrue(g0.sideClear) // 9 m > 2 × 4.1 m
        assertTrue(g0.describe(), g0.describe().contains("side clear"))
        // Map estimate: error unknown, side never claimed.
        assertNull(r.gates[1].combinedM); assertFalse(r.gates[1].sideClear)
        assertTrue(r.gates[1].describe().contains("error unknown"))
        // Track 2 m away with ±3 m fixes: within error.
        val close = run((0..40).map { i -> Geo.destination(Geo.destination(origin, 180.0, i * 2.0), 90.0, 2.0) to 3.0 })
        val rc = CourseTrackComparison.compare(c, close)
        assertEquals(CourseTrackComparison.Side.LEFT, rc.gates[0].side)
        assertFalse(rc.gates[0].sideClear)
        assertTrue(rc.gates[0].describe().contains("side not certain"))
        // A track far away never "reaches" the gates.
        val far = run(listOf(Geo.destination(origin, 0.0, 500.0) to 3.0, Geo.destination(origin, 0.0, 520.0) to 3.0))
        assertEquals(0, CourseTrackComparison.compare(c, far).reached)
        assertTrue(r.summary().contains("3 of 3 gates"))
    }

    @Test fun sightingOnASurveyedGateReplacesTheAssumedCompassError() {
        val c = mixedCourse()
        val viewer = origin
        // Sensors say the camera faces 170°; the surveyed gate is due south (180°): correction +10°.
        val s = GeoArPreview.sight(viewer, 3.0, c, 0, 170.0)!!
        assertEquals(10.0, s.trimDeg, 0.01)
        assertEquals(20.0, s.distanceM, 0.05)
        // Residual: atan(sqrt(3² + 2.8²) / 20) + 1° ≈ 12.7°: at 20 m the GPS errors dominate. Honest, not small.
        assertEquals(Math.toDegrees(Math.atan(Math.sqrt(9 + 2.8 * 2.8) / 20)) + 1, s.headingErrorDeg, 1e-6)
        // Wrap-around and refusals: only surveyed gates, not too close.
        assertEquals(-20.0, GeoArPreview.sight(viewer, 3.0, c, 0, 200.0)!!.trimDeg, 0.01)
        assertNull(GeoArPreview.sight(viewer, 3.0, c, 1, 170.0))
        assertNull(GeoArPreview.sight(Geo.destination(origin, 180.0, 10.0), 3.0, c, 0, 170.0))
        assertEquals(5.0, GeoArPreview.gateErrorM(c.gates[1]), 0.0)
        assertEquals(0.0, GeoArPreview.gateErrorM(c.gates[2]), 0.0)
        assertTrue(abs(GeoArPreview.positionErrorM(3.0, 4.0) - 5.0) < 1e-9)
    }

    @Test fun courseTimeOnlyWhenEveryGateIsReachedInOrder() {
        val proj = LocalProjection(GeoPoint(44.7240, -93.2855))
        val gates = (0 until 4).map { i -> GeoGate(proj.toGeo(Enu(if (i % 2 == 0) -3.0 else 3.0, -20.0 * (i + 1))), if (i % 2 == 0) com.skigatehud.core.GateColor.RED else com.skigatehud.core.GateColor.BLUE, source = GateSource.PLANNED) }
        val c = GeoCourse("t", gates)
        // Straight down the line, 1 fix per second, 5 m per fix: gate 1 at t=4 s, gate 4 at t=16 s.
        val down = run((0..20).map { proj.toGeo(Enu(0.0, -5.0 * it)) to 4.0 })
        val r = CourseTrackComparison.compare(c, down)
        assertEquals(12.0, r.courseTimeS!!, 0.01)
        assertEquals(1.0, r.fixIntervalS!!, 1e-9)
        // Up the hill (reverse order): no time.
        assertEquals(null, CourseTrackComparison.compare(c, run((0..20).map { proj.toGeo(Enu(0.0, -100.0 + 5.0 * it)) to 4.0 })).courseTimeS)
        // Stops halfway: no time.
        assertEquals(null, CourseTrackComparison.compare(c, run((0..8).map { proj.toGeo(Enu(0.0, -5.0 * it)) to 4.0 })).courseTimeS)
        val best = CourseTimes.of(c, listOf("a" to down, "b" to run((0..20).map { proj.toGeo(Enu(0.0, -6.0 * it)) to 4.0 })))
        assertEquals(listOf("b", "a"), best.map { it.runId })
        assertEquals("10.0 s ±1.0 s", best.first().describe())
    }
}
