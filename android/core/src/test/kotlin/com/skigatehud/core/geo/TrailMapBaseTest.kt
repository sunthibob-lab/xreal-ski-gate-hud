package com.skigatehud.core.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v7 2D trail map base: relief, lift loading ends, run positions, and the base-area OSM features (real Buck Hill data). */
class TrailMapBaseTest {
    private val map: SkiMap by lazy { OverpassParser.parse(File("../app/src/main/assets/osm/buckhill_osm.json").readText()) }
    private val proj = BuckHillTest.proj
    private val ground get() = BuckHillTest.ground

    @Test fun reliefCoversTheLidarAndLeavesUnknownGroundTransparent() {
        val r = TrailMapBase.relief(ground, Enu(0.0, 0.0), 300.0, resM = 3.0)
        assertEquals(200, r.width); assertEquals(200, r.height)
        assertTrue("coverage ${r.coverage}", r.coverage > 0.99) // the ski area is inside the built-in lidar
        // Real Buck Hill elevations (summit ~369 m, base ~290 m).
        assertTrue("${r.minElevM}..${r.maxElevM}", r.minElevM in 270.0..300.0 && r.maxElevM in 355.0..375.0)
        // Far outside the built-in tiles: nothing is drawn rather than guessed.
        val far = TrailMapBase.relief(ground, Enu(5000.0, 5000.0), 100.0, resM = 10.0)
        assertEquals(0.0, far.coverage, 0.0)
        assertTrue(far.minElevM.isNaN())
    }

    @Test fun liftLoadingEndIsTheLowerEndOnTheLidar() {
        val lifts = map.lifts.map { it to it.points.map(proj::toLocal) }
        var told = 0
        for ((l, pts) in lifts) {
            val e = TrailMapBase.liftEnds(pts, ground) ?: continue
            told++
            assertTrue("${l.name}: rise ${e.riseM}", e.riseM >= 1.0)
            assertTrue(e.bottom == pts.first() || e.bottom == pts.last())
            assertEquals(e.bottomElevM, ground.elevationAt(e.bottom)!!, 1e-9)
        }
        // Every chairlift climbs the hill clearly enough to tell its loading end.
        for ((l, pts) in lifts.filter { it.first.type == "chair_lift" }) assertNotNull(l.name, TrailMapBase.liftEnds(pts, ground))
        assertTrue(told >= 7)
        // A flat line (both ends at the same height) can't be told apart.
        val flat = listOf(Enu(0.0, 0.0), Enu(0.0, 0.0))
        assertNull(TrailMapBase.liftEnds(flat, ground))
        assertNull(TrailMapBase.liftEnds(listOf(Enu(0.0, 0.0)), ground))
    }

    @Test fun lowestPointIsTheFootOfARun() {
        val line = listOf(Enu(0.0, 0.0), Enu(100.0, 0.0))
        val foot = TrailMapBase.lowestPoint(listOf(line), 10.0) { e -> 300.0 - e.east * 0.1 }!!
        assertEquals(100.0, foot.east, 1e-6)
        assertNull(TrailMapBase.lowestPoint(listOf(line), 10.0) { null })
    }

    @Test fun sideOfHillInWords() {
        val c = Enu(0.0, 0.0)
        assertEquals("centre of the ski area", TrailMapBase.sideOfHill(Enu(30.0, 20.0), c))
        assertEquals("north side of the ski area", TrailMapBase.sideOfHill(Enu(0.0, 200.0), c))
        assertEquals("east side of the ski area", TrailMapBase.sideOfHill(Enu(200.0, 0.0), c))
        assertEquals("south-west side of the ski area", TrailMapBase.sideOfHill(Enu(-150.0, -150.0), c))
        assertEquals("west side of the ski area", TrailMapBase.sideOfHill(Enu(-200.0, 10.0), c))
        assertEquals(90.0, TrailMapBase.bearing(c, Enu(10.0, 0.0)), 1e-9)
        assertEquals(Enu(1.0, 1.0), TrailMapBase.centroid(listOf(Enu(0.0, 0.0), Enu(2.0, 0.0), Enu(2.0, 2.0), Enu(0.0, 2.0))))
    }

    @Test fun builtInDataHasTheBaseAreaFeatures() {
        val byKind = map.features.groupBy { it.kind }
        val names = map.features.mapNotNull { it.name }
        assertTrue(names.toString(), "Main Chalet" in names)
        assertTrue((byKind[FeatureKind.WOOD]?.size ?: 0) >= 10)
        assertTrue((byKind[FeatureKind.PARKING]?.size ?: 0) >= 1)
        assertTrue((byKind[FeatureKind.BUILDING]?.size ?: 0) >= 7)
        assertTrue(map.places.count { it.kind == PlaceKind.PYLON } >= 10)
        // Everything kept lies inside the built-in area (the parser drops features outside it).
        for (f in map.features) for (p in f.points) assertTrue("${f.osmId} $p", BuckHill.contains(p) || f.kind == FeatureKind.WOOD)
    }
}
