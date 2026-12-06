package com.skigatehud.core.geo

import com.skigatehud.core.GateColor
import com.skigatehud.core.gps.FakeGps
import com.skigatehud.core.gps.RunRecorder
import com.skigatehud.core.gps.RunStats
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GeoTest {
    private val start = GeoPoint(47.13, 10.265)

    @Test fun haversineKnownDistance() {
        // One degree of latitude is ~111.2 km on the mean sphere.
        assertEquals(111_195.0, Geo.distanceM(GeoPoint(0.0, 0.0), GeoPoint(1.0, 0.0)), 1.0)
    }

    @Test fun destinationAndBearingRoundTrip() {
        for (b in listOf(0.0, 45.0, 160.0, 270.0)) {
            val p = Geo.destination(start, b, 250.0)
            assertEquals(250.0, Geo.distanceM(start, p), 0.01)
            val diff = (Geo.bearingDeg(start, p) - b + 540.0) % 360.0 - 180.0
            assertEquals(0.0, diff, 0.01)
        }
    }

    @Test fun localProjectionMatchesGreatCircle() {
        val proj = LocalProjection(start)
        val p = Geo.destination(start, 30.0, 800.0)
        val e = proj.toLocal(p)
        assertEquals(800.0, kotlin.math.hypot(e.east, e.north), 1.5)
        assertEquals(800.0 * kotlin.math.sin(Math.toRadians(30.0)), e.east, 1.5)
        val back = proj.toGeo(e)
        assertTrue(Geo.distanceM(back, p) < 0.01)
    }

    @Test fun generatedCourseAlternatesAndIsSpaced() {
        val c = GeoCourse.generate("GS", start, 180.0, 10, spacingM = 25.0, offsetM = 3.0, widthM = 5.0)
        assertEquals(10, c.gates.size)
        c.gates.forEachIndexed { i, g -> assertEquals(if (i % 2 == 0) GateColor.RED else GateColor.BLUE, g.color) }
        val proj = LocalProjection(start) // fall line through the start point
        val local = c.gates.map { proj.toLocal(it.point) }
        // Heading south: north decreases 25 m per gate; RED is on the skier's left (east when facing south).
        local.zipWithNext().forEach { (a, b) -> assertEquals(-25.0, b.north - a.north, 0.2) }
        local.forEachIndexed { i, e -> assertEquals(if (i % 2 == 0) 3.0 else -3.0, e.east, 0.05) }
        (0 until 10).forEach { assertEquals(180.0, c.directionDeg(it), 0.5) }
        assertFailsWith<IllegalArgumentException> { GeoCourse.generate("x", start, 0.0, 0, 10.0, 0.0) }
    }

    @Test fun addGateKeepsAlternation() {
        var c = GeoCourse("drop", emptyList())
        repeat(5) { i -> c = c.withGate(Geo.destination(start, 180.0, i * 20.0)) }
        assertEquals(listOf(GateColor.RED, GateColor.BLUE, GateColor.RED, GateColor.BLUE, GateColor.RED), c.gates.map { it.color })
        assertEquals(80.0, c.lengthM, 0.1)
        assertEquals(4, c.withoutLastGate().gates.size)
    }

    @Test fun averagerRejectsPoorFixes() {
        val a = PositionAverager(maxAccuracyM = 10.0)
        assertTrue(!a.add(1.0, 1.0, 30.0))
        repeat(4) { assertTrue(a.add(47.0 + it * 1e-6, 10.0, 5.0)) }
        assertNull(a.result(5))
        a.add(47.0, 10.0, 5.0)
        val (p, acc) = assertNotNull(a.result(5))
        assertEquals(47.0000012, p.lat, 1e-7); assertEquals(5.0, acc, 1e-9)
    }

    @Test fun gpxCourseRoundTrip() {
        val c = GeoCourse.generate("Test & <course>", start, 200.0, 6, 20.0, 2.5, 4.5)
        val back = Gpx.read(Gpx.writeCourse(c).byteInputStream()).course!!
        assertEquals(c.name, back.name)
        assertEquals(c.gates.size, back.gates.size)
        c.gates.zip(back.gates).forEach { (a, b) ->
            assertTrue(Geo.distanceM(a.point, b.point) < 0.02); assertEquals(a.color, b.color); assertEquals(a.widthM, b.widthM, 1e-9)
        }
    }

    @Test fun gpxRunRoundTripPreservesStats() {
        val r = RunRecorder()
        val fixes = FakeGps.descent(40, 11.0, noiseM = 1.0)
        r.start(fixes.first().elapsedNanos, fixes.first().timeMs)
        fixes.take(20).forEach { r.onFix(it) }
        r.pause(fixes[19].elapsedNanos); r.resume(fixes[20].elapsedNanos)
        fixes.drop(20).forEach { r.onFix(it) }
        val run = r.stop(fixes.last().elapsedNanos, "Run 1", courseName = "GS")
        val course = GeoCourse.generate("GS", start, 160.0, 4, 20.0, 2.0)
        val content = Gpx.read(Gpx.writeRun(run, course).byteInputStream())
        val back = content.run!!
        assertEquals(run.points.size, back.points.size)
        assertEquals("GS", back.courseName); assertEquals(4, content.course!!.gates.size)
        assertEquals(setOf(0, 1), back.points.map { it.segment }.toSet())
        val a = RunStats.of(run); val b = RunStats.of(back)
        assertEquals(a.distanceM, b.distanceM, 0.5)
        assertEquals(a.durationSeconds, b.durationSeconds, 0.01)
        assertEquals(a.maxSpeedKmh!!, b.maxSpeedKmh!!, 0.05)
    }

    @Test fun gpxFromOtherAppsWithoutExtensions() {
        val xml = """<?xml version="1.0"?><gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1"><trk><trkseg>
            <trkpt lat="47.0" lon="10.0"><ele>2000</ele><time>2024-01-01T10:00:00Z</time></trkpt>
            <trkpt lat="47.0001" lon="10.0"><ele>1998</ele><time>2024-01-01T10:00:01Z</time></trkpt>
            </trkseg></trk></gpx>"""
        val run = Gpx.read(xml.byteInputStream(), "other").run!!
        assertEquals(2, run.points.size); assertEquals("other", run.name)
        assertNull(run.points[0].fix.accuracyM) // unknown accuracy: statistics will say so
        assertTrue(RunStats.of(run).lowConfidence)
    }

    @Test fun gpxRejectsDoctype() {
        val evil = """<?xml version="1.0"?><!DOCTYPE gpx [<!ENTITY x SYSTEM "file:///etc/passwd">]><gpx>&x;</gpx>"""
        assertFailsWith<Exception> { Gpx.read(evil.byteInputStream()) }
    }

    @Test fun replayInterpolatesAndSkipsPauses() {
        val r = RunRecorder()
        val fixes = FakeGps.descent(30, 10.0, bearing = 90.0)
        r.start(fixes.first().elapsedNanos, 0L)
        fixes.forEach { r.onFix(it) }
        val run = r.stop(fixes.last().elapsedNanos, "replay")
        val replay = ReplayTrack(run, LocalProjection(fixes.first().point))
        assertEquals(30.0, replay.durationS, 1e-9)
        val mid = replay.at(12.5)
        assertEquals(125.0, mid.pos.east, 0.5)
        assertEquals(90.0, mid.headingDeg, 1.0)
        assertEquals(36.0, mid.speedKmh!!, 0.01)
        assertEquals(300.0, replay.at(999.0).pos.east, 0.5)
    }

    @Test fun replayHeadingAngleWraps() {
        assertTrue(abs(Geo.normalizeDeg(-10.0) - 350.0) < 1e-9)
    }
}

class DemoDataTest {
    @Test fun demoRunIsLabelledAndFollowsCourse() {
        val c = DemoData.course()
        val run = DemoData.run(c, 0L)
        assertTrue(run.name.startsWith("DEMO") && c.name.startsWith("DEMO"))
        assertTrue(run.points.all { it.fix.source == com.skigatehud.core.gps.FixSource.SIMULATED })
        val s = RunStats.of(run)
        assertTrue(s.distanceM in 300.0..450.0, "distance ${s.distanceM}")
        assertTrue(s.maxSpeedKmh!! in 40.0..46.0)
        // The skier passes close to every gate.
        val proj = c.projection()!!
        c.gates.forEach { g ->
            val ge = proj.toLocal(g.point)
            val nearest = run.points.minOf { val e = proj.toLocal(it.fix.point); kotlin.math.hypot(e.east - ge.east, e.north - ge.north) }
            assertTrue(nearest < 8.0, "gate too far from track: $nearest m")
        }
    }
}
