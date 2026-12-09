package com.skigatehud.core.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Buck Hill trail catalogue against the OpenStreetMap extract built into the app
 * (app/src/main/assets/osm/buckhill_osm.json) and the built-in lidar.
 */
class BuckHillTrailsTest {
    private val map: SkiMap by lazy { OverpassParser.parse(File("../app/src/main/assets/osm/buckhill_osm.json").readText()) }
    private val proj = BuckHillTest.proj

    private fun norm(s: String) = s.lowercase().replace("’", "'")

    @Test fun everyCataloguedLineIsInTheBuiltInDataWithTheSameName() {
        val runs = map.runs.associateBy { it.osmId }
        for (t in BuckHillTrails.TRAILS) for (id in t.osmIds) {
            val r = runs[id]; assertNotNull("${t.name}: $id missing", r)
            if (t.status == BuckHillTrails.Status.UNNAMED) assertEquals(null, r!!.name)
            else assertEquals(t.name, norm(t.name), norm(r!!.name!!))
        }
        val lifts = map.lifts.associateBy { it.osmId }
        for (l in BuckHillTrails.LIFTS) for (id in l.osmIds) assertEquals(l.osmName, lifts[id]?.name)
    }

    @Test fun nothingInTheDataIsLeftUncatalogued() {
        for (r in map.runs) assertNotNull("run ${r.osmId} ${r.name}", BuckHillTrails.trailFor(r.osmId))
        for (l in map.lifts) assertNotNull("lift ${l.osmId} ${l.name}", BuckHillTrails.liftFor(l.osmId))
        // The 2025–26 official map has 15 numbered trails; 13 of them have a line in OSM.
        val official = BuckHillTrails.TRAILS.filter { it.number2526 != null }
        assertEquals((1..15).toList(), official.map { it.number2526 }.sortedBy { it })
        assertEquals(setOf("Dash's Drop", "Coyote Cutoff"), official.filter { !it.drawn }.map { it.name }.toSet())
        assertEquals(10, BuckHillTrails.LIFTS.size)
    }

    @Test fun liftsAlongTheBaseComeInTheOfficialOrder() {
        // Bottom station = the eastern end (the base area is east of the summit). Sorted south to
        // north they must read 1..10, as numbered on both official maps.
        val order = BuckHillTrails.LIFTS.map { l ->
            val ends = l.osmIds.flatMap { id -> map.lifts.first { it.osmId == id }.points.let { listOf(it.first(), it.last()) } }
            l.number2526 to ends.maxBy { it.lon }.lat
        }.sortedBy { it.second }.map { it.first }
        assertEquals((1..10).toList(), order)
    }

    @Test fun everyRunGoesDownhillOnTheLidarAndHasAPlausibleDrop() {
        val ground = BuckHillTest.ground
        for (t in BuckHillTrails.TRAILS.filter { it.drawn }) {
            val lines = t.osmIds.map { id -> map.runs.first { it.osmId == id }.points.map(proj::toLocal) }
            val m = BuckHillTrails.measure(lines) { ground.elevationAt(it) }
            assertTrue("${t.name} length ${m.lengthM}", m.lengthM in 50.0..450.0)
            // Summit 369 m, lowest ground ~284 m: no run can drop more than that.
            assertTrue("${t.name} drop ${m.dropM}", m.dropM!! in 2.0..86.0)
            assertTrue("${t.name} top ${m.topM}", m.topM!! <= 370.0)
        }
        // The two black runs start near the summit and are among the biggest drops.
        val drop = { n: String ->
            val t = BuckHillTrails.TRAILS.first { it.name == n }
            BuckHillTrails.measure(t.osmIds.map { id -> map.runs.first { it.osmId == id }.points.map(proj::toLocal) }) { ground.elevationAt(it) }.dropM!!
        }
        assertTrue(drop("Milk Run") > 50.0 && drop("Crossroads") > 50.0)
        assertTrue(drop("School Yard") < drop("Milk Run"))
    }

    @Test fun ratingsFollowTheOfficialMapNotTheOsmTag() {
        val tp = map.runs.first { it.name == "Teacher's Pet" }
        assertEquals(RunDifficulty.EASY, tp.difficulty) // OSM (and the 2022 map) say easy/green
        assertEquals(BuckHillTrails.Rating.BLUE, BuckHillTrails.ratingOf(tp)) // 2025–26 official: blue
        val sc = map.runs.first { it.name == "Sailer's Chute" }
        assertEquals(null, sc.difficulty)
        assertEquals(BuckHillTrails.Rating.BLUE, BuckHillTrails.ratingOf(sc))
        val unnamed = map.runs.first { it.name == null }
        assertEquals(null, BuckHillTrails.nameOf(unnamed))
        assertEquals("Lookout Quad", BuckHillTrails.nameOf(map.lifts.first { it.name == "Quad Chair - Center" }))
    }
}
