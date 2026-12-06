package com.skigatehud.core.geo

import com.skigatehud.core.CameraPose
import com.skigatehud.core.ScreenMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.imageio.ImageIO
import kotlin.math.abs

class TerrainTest {

    /** A real AWS Terrain Tiles (Terrarium) tile around the demo course, decoded like the app does. */
    private fun realDem(): Dem {
        val img = ImageIO.read(javaClass.getResourceAsStream("/terrain/14_8659_5755.png")!!)
        val argb = img.getRGB(0, 0, 256, 256, null, 0, 256)
        return Dem(14, listOf(DemTile(TileId(14, 8659, 5755), Terrarium.decodeArgb(argb))))
    }

    @Test fun tileMathRoundTripsAndMatchesKnownTiles() {
        assertEquals(TileId(14, 8659, 5755), TileMath.tileAt(DemoData.SAMPLE_START, 14))
        assertEquals(TileId(0, 0, 0), TileMath.tileAt(GeoPoint(10.0, 10.0), 0))
        // Equator / Greenwich is the centre of the world at every zoom.
        assertEquals(128.0 * 4, TileMath.pixelX(0.0, 2), 1e-9)
        assertEquals(128.0 * 4, TileMath.pixelY(0.0, 2), 1e-9)
        for (lat in listOf(-60.0, 0.0, 47.108, 70.0)) assertEquals(lat, TileMath.lat(TileMath.pixelY(lat, 15), 15), 1e-9)
        assertEquals(10.2712, TileMath.lon(TileMath.pixelX(10.2712, 15), 15), 1e-9)
        // ~3.25 m/px at z15 and 47°N (40 075 km · cos 47° / 2^23 px).
        assertEquals(3.25, TileMath.metersPerPixel(47.108, 15), 0.02)
        val tiles = TileMath.tilesCovering(GeoPoint(47.10, 10.26), GeoPoint(47.12, 10.28), 14)
        assertTrue(tiles.contains(TileId(14, 8659, 5755)))
        assertEquals(tiles.size, tiles.toSet().size)
    }

    @Test fun terrariumDecodingFollowsTheFormatDocs() {
        // (R·256 + G + B/256) − 32768
        assertEquals(0.0, Terrarium.decode(128, 0, 0), 1e-9)
        assertEquals(1307.5, Terrarium.decode(133, 27, 128), 1e-9)
        assertEquals(-32768.0, Terrarium.decode(0, 0, 0), 1e-9)
        assertEquals("https://s3.amazonaws.com/elevation-tiles-prod/terrarium/14/8659/5755.png", Terrarium.url(TileId(14, 8659, 5755)))
        val px = IntArray(256 * 256) { (0xFF shl 24) or (133 shl 16) or (27 shl 8) or 128 }
        assertEquals(1307.5f, Terrarium.decodeArgb(px)[100], 1e-3f)
    }

    @Test fun realTileGivesThePlausibleElevationAndSlopeOfTheDemoStart() {
        val dem = realDem()
        val e = dem.elevationAt(DemoData.SAMPLE_START)!!
        assertEquals(2136.0, e, 15.0) // DEM elevation used for the sample start
        assertNull(dem.elevationAt(47.5, 10.27)) // outside the loaded tile
        val course = DemoData.course()
        val proj = course.projection()!!
        val ground = TerrainGround.of(dem, proj)!!
        assertTrue(ground.isTerrain)
        assertEquals(0.0, ground.heightAt(Enu(0.0, 0.0))!!, 1e-6) // relative to the first gate
        val s = CourseSummary.of(course, ground)
        assertEquals(HillSource.TERRAIN, s.dropSource)
        assertTrue("drop ${s.dropM}", s.dropM!! in 80.0..160.0) // ~20° over ~330 m
        // The demo was placed on a fall line toward ~255°.
        val fall = ground.fallLineDegAt(Enu(0.0, 0.0))!!
        assertTrue("fall line $fall", fall in 225.0..285.0)
        assertEquals(180.0, HillModel.slope(20.0, 180.0).fallLineDegAt(Enu(0.0, 0.0))!!, 1e-6)
        val slope = ground.slopeDegAt(proj.toLocal(course.gates[5].point))!!
        assertTrue("slope $slope", slope in 10.0..32.0)
    }

    @Test fun meshCoversTheDataAndLeavesOutUnknownGround() {
        val plane = HillModel.slope(20.0, 180.0)
        val m = TerrainMesh.build(plane, Enu(0.0, 0.0), 100.0, maxCells = 20)
        assertEquals(21, m.cols)
        assertEquals(20 * 20 * 2, m.triangleCount)
        // Downhill to the south: north edge (−Z) is high.
        assertTrue(m.maxY > 30 && m.minY < -30)
        // Normals of a south-facing slope lean toward +Z (south) and point up.
        assertTrue(m.normals[1] > 0.9f && m.normals[2] > 0.3f)
        // Ground known only east of 0: half the cells drop out.
        val half = object : Ground {
            override fun heightAt(e: Enu) = if (e.east >= -1e-9) 0.0 else null
            override val description = "test"
        }
        val hm = TerrainMesh.build(half, Enu(0.0, 0.0), 100.0, maxCells = 20)
        assertEquals(10 * 20 * 2, hm.triangleCount)
        // Winding: counter-clockwise seen from above (normal of first triangle points up).
        val i = m.indices; val p = m.positions
        fun v(k: Int) = floatArrayOf(p[k * 3], p[k * 3 + 1], p[k * 3 + 2])
        val a = v(i[0]); val b = v(i[1]); val c = v(i[2])
        val ux = b[0] - a[0]; val uz = b[2] - a[2]; val wx = c[0] - a[0]; val wz = c[2] - a[2]
        assertTrue((uz * wx - ux * wz) > 0) // y of (b−a)×(c−a)
    }

    @Test fun rayHitsCurvedGroundWhereAPlaneWouldMiss() {
        // A bump 10 m high at x = 0, looked at from the side.
        val cam = CameraPose(-60f, 5f, 0f, 0f, 5f, 0f)
        val sm = ScreenMath(cam, 50f, 1000f, 1000f)
        val hit = sm.hitGround(500f, 500f, 500.0) { x, _ -> 10 - abs(x) * 0.5 }
        assertNotNull(hit)
        assertEquals(-10.0, hit!!.first, 0.05) // 10 − 0.5·10 = 5 = eye height
        assertNull(sm.hitGround(500f, 100f, 500.0) { _, _ -> 0.0 }) // sky
        // Same answer as the plane intersection on a plane.
        val down = ScreenMath(CameraPose(0f, 50f, 50f, 0f, 0f, 0f), 50f, 1000f, 1000f)
        val p = down.hitPlane(600f, 700f)!!
        val g = down.hitGround(600f, 700f) { _, _ -> 0.0 }!!
        assertEquals(p.first, g.first, 0.01); assertEquals(p.second, g.second, 0.01)
    }

    @Test fun sceneDrawsTerrainInsteadOfTheGrid() {
        val course = DemoData.course(); val proj = course.projection()!!
        val cam = GeoCameras.orbit(Enu(0.0, 0.0), 200.0, 0.0, 40.0)
        val flat = GeoSceneBuilder.build(course, proj, cam)
        val mesh = TerrainMesh.build(HillModel.slope(20.0, 255.0), Enu(0.0, 0.0), 200.0, maxCells = 10)
        val withTerrain = GeoSceneBuilder.build(course, proj, cam, hill = HillModel.slope(20.0, 255.0), terrain = mesh)
        assertTrue(withTerrain.terrain === mesh)
        assertTrue(withTerrain.boxes.size < flat.boxes.size) // no grid lines
    }
}
