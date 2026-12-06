package com.skigatehud.core.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkiMapTest {

    /**
     * SYNTHETIC test input in the Overpass `out geom` format. The names and coordinates are made
     * up for the parser test and are not Buck Hill data.
     */
    private val sample = """
        {"version":0.6,"osm3s":{"timestamp_osm_base":"2026-01-01T00:00:00Z","copyright":"ODbL"},
         "elements":[
          {"type":"way","id":1,"tags":{"piste:type":"downhill","piste:difficulty":"intermediate","name":"Test Run A","piste:grooming":"classic"},
           "geometry":[{"lat":44.725,"lon":-93.287},{"lat":44.7245,"lon":-93.286},{"lat":44.7248,"lon":-93.285}]},
          {"type":"way","id":2,"tags":{"piste:type":"downhill","area":"yes"},
           "geometry":[{"lat":44.72,"lon":-93.28},{"lat":44.721,"lon":-93.28},{"lat":44.721,"lon":-93.281},{"lat":44.72,"lon":-93.28}]},
          {"type":"way","id":3,"tags":{"aerialway":"chair_lift","name":"Test Chair \"1\"","aerialway:occupancy":"4"},
           "geometry":[{"lat":44.7249,"lon":-93.2841},{"lat":44.7232,"lon":-93.2872}]},
          {"type":"way","id":4,"tags":{"aerialway":"pylon"},"geometry":[{"lat":44.7,"lon":-93.2},{"lat":44.7,"lon":-93.2}]},
          {"type":"way","id":5,"tags":{"landuse":"winter_sports","name":"Test Ski Area"},
           "geometry":[{"lat":44.71,"lon":-93.29},{"lat":44.73,"lon":-93.29},{"lat":44.73,"lon":-93.27},{"lat":44.71,"lon":-93.29}]},
          {"type":"relation","id":6,"tags":{"type":"route","route":"piste","piste:type":"downhill","piste:difficulty":"easy","piste:name":"Test Route B"},
           "members":[{"type":"way","ref":7,"role":"","geometry":[{"lat":44.726,"lon":-93.288},{"lat":44.7255,"lon":-93.2865}]},
                      {"type":"node","ref":8,"role":"","lat":44.7,"lon":-93.2}]},
          {"type":"node","id":9,"lat":44.72,"lon":-93.28,"tags":{"aerialway":"station"}}
         ]}
    """.trimIndent()

    @Test fun parsesRunsLiftsAndAreasFromOverpassJson() {
        val m = OverpassParser.parse(sample)
        assertEquals("2026-01-01T00:00:00Z", m.timestamp)
        assertEquals(3, m.runs.size)
        val a = m.runs.first { it.osmId == "way/1" }
        assertEquals("Test Run A", a.name); assertEquals(RunDifficulty.INTERMEDIATE, a.difficulty)
        assertFalse(a.isArea); assertEquals(3, a.points.size); assertEquals("classic", a.grooming)
        val area = m.runs.first { it.osmId == "way/2" }
        assertTrue(area.isArea); assertNull(area.name); assertEquals("Unnamed run", area.label)
        val rel = m.runs.first { it.osmId == "relation/6" }
        assertEquals("Test Route B", rel.name); assertEquals(RunDifficulty.EASY, rel.difficulty)
        // Pylons and stations are not lifts.
        assertEquals(1, m.lifts.size)
        assertEquals("Test Chair \"1\"", m.lifts[0].name); assertEquals("Chair lift", m.lifts[0].typeLabel)
        assertEquals(1, m.areas.size); assertEquals("Test Ski Area", m.areas[0].name)
        val p = LocalProjection(GeoPoint(44.725, -93.287))
        assertEquals("way/1", m.nearestRun(p.toLocal(GeoPoint(44.72502, -93.287)), p)?.osmId)
        assertNull(m.nearestRun(p.toLocal(GeoPoint(44.74, -93.30)), p))
    }

    @Test fun emptyAndBrokenResponses() {
        assertTrue(OverpassParser.parse("""{"elements":[]}""").isEmpty)
        assertTrue(runCatching { OverpassParser.parse("<html>rate limited</html>") }.isFailure)
        val q = OverpassParser.query(44.718, -93.293, 44.729, -93.278)
        assertTrue(q.contains("(44.71800,-93.29300,44.72900,-93.27800)"))
        assertTrue(q.contains("piste:type") && q.contains("aerialway") && q.endsWith("out tags geom;"))
    }

    @Test fun miniJsonHandlesTheJsonGrammar() {
        val v = MiniJson.parse("""{"a":[1,-2.5e2,true,false,null],"s":"x\"\\\/\né","o":{}}""") as Map<*, *>
        assertEquals(listOf(1.0, -250.0, true, false, null), v["a"])
        assertEquals("x\"\\/\né", v["s"])
        assertEquals(emptyMap<String, Any>(), v["o"])
        for (bad in listOf("", "{", "[1,]", "{\"a\" 1}", "tru", "[1] x", "\"abc")) assertTrue(bad, runCatching { MiniJson.parse(bad) }.isFailure)
    }

    @Test fun polylineHelpers() {
        val l = listOf(Enu(0.0, 0.0), Enu(10.0, 0.0), Enu(10.0, 10.0))
        assertEquals(20.0, Polyline.length(l), 1e-9)
        val (p, d) = Polyline.at(l, 15.0)
        assertEquals(Enu(10.0, 5.0), p); assertEquals(0.0, d.first, 1e-9); assertEquals(1.0, d.second, 1e-9)
        assertEquals(3.0, Polyline.distanceTo(Enu(5.0, 3.0), l), 1e-9)
        assertEquals(5, Polyline.resample(l, 5.0).size)
        val s = Polyline.smooth(l)
        assertEquals(l.first(), s.first()); assertEquals(l.last(), s.last())
    }

    @Test fun courseWithStartFinishAndRouteRoundTripsThroughGpx() {
        val c = GeoCourse("Two point", listOf(GeoGate(GeoPoint(44.7240, -93.2860, 330.5), com.skigatehud.core.GateColor.BLUE),
            GeoGate(GeoPoint(44.7242, -93.2855), com.skigatehud.core.GateColor.RED)), hill = "Buck Hill",
            start = GeoPoint(44.7232, -93.2874, 369.2), finish = GeoPoint(44.7249, -93.2840, 301.6),
            route = listOf(GeoPoint(44.7232, -93.2874), GeoPoint(44.7240, -93.2858, 331.0), GeoPoint(44.7249, -93.2840)), firstBlue = true)
        val back = Gpx.read(Gpx.writeCourse(c).byteInputStream()).course!!
        assertEquals(c.start, back.start); assertEquals(c.finish, back.finish)
        assertEquals(c.route, back.route); assertTrue(back.firstBlue)
        assertEquals(c.gates.map { it.color }, back.gates.map { it.color })
        assertEquals(330.5, back.gates[0].point.altM!!, 1e-9)
        // Insert keeps the alternation.
        val ins = back.withGateAt(1, GeoPoint(44.7241, -93.2858))
        assertEquals(listOf(com.skigatehud.core.GateColor.BLUE, com.skigatehud.core.GateColor.RED, com.skigatehud.core.GateColor.BLUE), ins.gates.map { it.color })
    }
}
