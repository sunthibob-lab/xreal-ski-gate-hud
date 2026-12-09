package com.skigatehud.core.geo

import com.skigatehud.core.GateColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Checks on the real Buck Hill data built into the app (USGS 3DEP 1 m lidar, resampled to
 * zoom-17 Terrarium tiles in app/src/main/assets/terrain/buckhill).
 */
class BuckHillTest {

    companion object {
        private val assetDir = File("../app/src/main/assets/${BuckHill.ASSET_DIR}/${BuckHill.ZOOM}")

        val dem: Dem by lazy {
            val tiles = (BuckHill.TILE_X0..BuckHill.TILE_X1).flatMap { x -> (BuckHill.TILE_Y0..BuckHill.TILE_Y1).map { y ->
                val img = ImageIO.read(File(assetDir, "$x/$y.png"))
                DemTile(TileId(BuckHill.ZOOM, x, y), Terrarium.decodeArgb(img.getRGB(0, 0, 256, 256, null, 0, 256)))
            } }
            Dem(BuckHill.ZOOM, tiles)
        }
        val proj = LocalProjection(BuckHill.CENTER)
        val ground: TerrainGround by lazy { TerrainGround.of(dem, proj)!! }

        // Points read off the data (see docs/BUCK_HILL_DATA.md).
        val SUMMIT = GeoPoint(44.72316, -93.28736)
        val BASE = GeoPoint(44.72490, -93.28403)
    }

    @Test fun builtInTilesAreAllThereAndDescribeTheRealHill() {
        assertEquals(36, assetDir.walk().count { it.name.endsWith(".png") })
        for (x in BuckHill.TILE_X0..BuckHill.TILE_X1) for (y in BuckHill.TILE_Y0..BuckHill.TILE_Y1)
            assertTrue(BuckHill.hasTile(TileId(17, x, y)))
        // The declared bounds match the tile range.
        assertEquals(TileId(17, BuckHill.TILE_X0, BuckHill.TILE_Y0), TileMath.tileAt(GeoPoint(BuckHill.NORTH, BuckHill.WEST), 17))
        assertEquals(TileId(17, BuckHill.TILE_X1, BuckHill.TILE_Y1), TileMath.tileAt(GeoPoint(BuckHill.SOUTH, BuckHill.EAST), 17))
        val top = dem.elevationAt(SUMMIT)!!; val base = dem.elevationAt(BASE)!!
        assertEquals(369.0, top, 1.0)
        assertEquals(301.6, base, 1.0)
        // Published vertical drop is 262–310 ft (80–94 m) depending on where it's measured.
        assertTrue("summit-to-base ${top - base}", top - base in 60.0..95.0)
        // Every point of the map area has data (no holes in the lidar here).
        for (lat in generateSequence(BuckHill.SOUTH + 0.0002) { it + 0.0005 }.takeWhile { it < BuckHill.NORTH })
            for (lon in generateSequence(BuckHill.WEST + 0.0002) { it + 0.0005 }.takeWhile { it < BuckHill.EAST })
                assertNotNull(dem.elevationAt(lat, lon))
        assertEquals(1.0, TileMath.metersPerPixel(44.72, 17), 0.2)
    }

    /**
     * Independent check of the georeferencing: the AWS Terrain Tiles z15 tile (a different
     * product) agrees with the built-in lidar within about a metre on Buck Hill's steep east face.
     * A shift of even 5 m would show up here as several metres of difference.
     */
    @Test fun builtInLidarAgreesWithAwsTerrainTiles() {
        val img = ImageIO.read(javaClass.getResourceAsStream("/terrain/15_7892_11822.png")!!)
        val aws = Dem(15, listOf(DemTile(TileId(15, 7892, 11822), Terrarium.decodeArgb(img.getRGB(0, 0, 256, 256, null, 0, 256)))))
        val diffs = ArrayList<Double>()
        var lat = 44.7234
        while (lat < 44.7258) {
            var lon = -93.2876
            while (lon < -93.2851) {
                val a = aws.elevationAt(lat, lon); val b = dem.elevationAt(lat, lon)
                if (a != null && b != null) diffs += a - b
                lon += 0.0002
            }
            lat += 0.0002
        }
        assertTrue(diffs.size > 100)
        val mean = diffs.average(); val rms = kotlin.math.sqrt(diffs.sumOf { it * it } / diffs.size)
        println(String.format(java.util.Locale.US, "AWS z15 vs lidar on Buck Hill: n=%d mean %.2f m rms %.2f m", diffs.size, mean, rms))
        assertTrue("mean $mean", abs(mean) < 0.7)
        assertTrue("rms $rms", rms < 1.5)
    }

    /** The Minnesota DNR 2011 tiles cover the same tiles and agree with the USGS 2022–23 lidar. */
    @Test fun dnrLidarCoversTheSameTilesAndAgreesWithUsgs() {
        val dir = File("../app/src/main/assets/${BuckHill.DNR_ASSET_DIR}/${BuckHill.ZOOM}")
        assertEquals(36, dir.walk().count { it.name.endsWith(".png") })
        val dnr = Dem(BuckHill.ZOOM, (BuckHill.TILE_X0..BuckHill.TILE_X1).flatMap { x -> (BuckHill.TILE_Y0..BuckHill.TILE_Y1).map { y ->
            val img = ImageIO.read(File(dir, "$x/$y.png"))
            DemTile(TileId(BuckHill.ZOOM, x, y), Terrarium.decodeArgb(img.getRGB(0, 0, 256, 256, null, 0, 256)))
        } })
        assertEquals(369.0, dnr.elevationAt(SUMMIT)!!, 1.0)
        assertEquals(301.6, dnr.elevationAt(BASE)!!, 1.0)
        val diffs = ArrayList<Double>()
        var lat = BuckHill.SOUTH + 0.0003
        while (lat < BuckHill.NORTH) {
            var lon = BuckHill.WEST + 0.0003
            while (lon < BuckHill.EAST) {
                val p = GeoPoint(lat, lon)
                if (Geo.distanceM(p, BuckHill.CENTER) < BuckHill.RADIUS_M) diffs += dnr.elevationAt(p)!! - dem.elevationAt(p)!!
                lon += 0.0002
            }
            lat += 0.0002
        }
        val rms = kotlin.math.sqrt(diffs.sumOf { it * it } / diffs.size)
        println(String.format(java.util.Locale.US, "DNR 2011 vs USGS 2022 on Buck Hill: n=%d mean %.2f m rms %.2f m", diffs.size, diffs.average(), rms))
        assertTrue(diffs.size > 1000)
        assertTrue("mean", abs(diffs.average()) < 0.2)
        assertTrue("rms $rms", rms < 0.8)
        assertEquals(BuckHill.Lidar.USGS_2022, BuckHill.Lidar.parse(null))
        assertEquals(BuckHill.Lidar.DNR_2011, BuckHill.Lidar.parse("DNR_2011"))
    }

    @Test fun routeFromSummitToBaseFollowsTheSlope() {
        val s = proj.toLocal(SUMMIT); val f = proj.toLocal(BASE)
        val r = SlopeRouter.route(ground, s, f)
        assertTrue(r.followsTerrain)
        val straight = hypot(f.east - s.east, f.north - s.north)
        assertTrue("route ${r.lengthM} vs straight $straight", r.lengthM >= straight * 0.99 && r.lengthM < straight * 1.8)
        assertEquals(s, r.points.first()); assertEquals(f, r.points.last())
        // Barely any climbing: total ascent along the line is small compared with the drop.
        val pts = Polyline.resample(r.points, 5.0)
        val hs = pts.map { ground.heightAt(it)!! }
        val ascent = hs.zipWithNext().sumOf { (a, b) -> maxOf(0.0, b - a) }
        val drop = hs.first() - hs.last()
        println(String.format(java.util.Locale.US, "Buck Hill route: %.0f m long (straight %.0f), drop %.1f m, ascent %.1f m, max slope %.1f°",
            r.lengthM, straight, drop, ascent, SlopeRouter.maxSlopeDeg(ground, r.points)))
        assertTrue("drop $drop", drop > 55)
        assertTrue("ascent $ascent", ascent < drop * 0.1)
    }

    @Test fun gatesAlongTheRouteAlternateAndDescend() {
        val r = SlopeRouter.route(ground, proj.toLocal(SUMMIT), proj.toLocal(BASE))
        val res = CourseGenerator.alongRoute(r, proj, CourseGenerator.Settings(gateCount = 10, courseWidthM = 8.0), ground, "Test GS")
        val gates = res.course.gates
        assertEquals(10, gates.size)
        gates.forEachIndexed { i, g -> assertEquals(if (i % 2 == 0) GateColor.RED else GateColor.BLUE, g.color) }
        gates.forEach { assertNotNull(it.point.altM) }
        // Each gate sits ~4 m off the course line, on alternating sides.
        val line = r.points
        gates.forEach { assertEquals(4.0, Polyline.distanceTo(proj.toLocal(it.point), line), 0.8) }
        // Overall downhill: first gate well above the last.
        assertTrue(gates.first().point.altM!! - gates.last().point.altM!! > 40)
        assertEquals(r.lengthM / 11, res.spacingM, 1e-6)
        assertEquals(SUMMIT.lat, res.course.start!!.lat, 1e-6)
        assertTrue(res.course.route.size >= 2)
        assertTrue(res.warnings.toString(), res.warnings.isEmpty())
        // Blue first and spacing mode.
        val b = CourseGenerator.alongRoute(r, proj, CourseGenerator.Settings(gateCount = null, spacingM = 20.0, firstBlue = true), ground)
        assertEquals(GateColor.BLUE, b.course.gates.first().color)
        assertTrue(b.course.firstBlue)
        assertEquals(20.0, b.spacingM, 2.5)
    }

    @Test fun withoutTerrainTheRouteIsAStraightLineAndSaysSo() {
        val r = SlopeRouter.route(null, Enu(0.0, 0.0), Enu(100.0, -100.0))
        assertFalse(r.followsTerrain)
        assertEquals(2, r.points.size)
        assertTrue(r.note.contains("straight"))
    }
}
