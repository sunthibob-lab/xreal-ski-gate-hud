package com.skigatehud.core.geo

import com.skigatehud.core.GateColor
import com.skigatehud.core.cam.CameraPose
import com.skigatehud.core.cam.GeoArPreview
import com.skigatehud.core.cam.ViewIntrinsics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.imageio.ImageIO
import kotlin.math.abs

/** Prototype for v5: start/finish course generation on real terrain, and the GPS+compass AR error model. */
class CourseGeneratorTest {

    private fun realDem(): Dem {
        val img = ImageIO.read(javaClass.getResourceAsStream("/terrain/14_8659_5755.png")!!)
        return Dem(14, listOf(DemTile(TileId(14, 8659, 5755), Terrarium.decodeArgb(img.getRGB(0, 0, 256, 256, null, 0, 256)))))
    }

    private val start = DemoData.SAMPLE_START.copy(altM = null)
    private val finish = Geo.destination(start, DemoData.SAMPLE_BEARING_DEG, 330.0)

    @Test fun generatesAlternatingGatesBetweenStartAndFinishWithTerrainElevation() {
        val terrain = TerrainGround.of(realDem(), LocalProjection(start))!!
        val r = CourseGenerator.byCount(start, finish, 12, 8.0, terrain)
        val g = r.course.gates
        assertEquals(12, g.size)
        assertEquals(330.0, r.lineLengthM, 0.5)
        assertEquals(330.0 / 13, r.spacingM, 1e-6)
        g.forEachIndexed { i, gate ->
            assertEquals(if (i % 2 == 0) GateColor.RED else GateColor.BLUE, gate.color)
            assertNotNull("gate ${i + 1} elevation", gate.point.altM)
        }
        // Every gate is 4 m (half the width) from the start-finish line, alternating sides.
        val p = LocalProjection(start); val f = p.toLocal(finish)
        val ux = f.east / r.lineLengthM; val uy = f.north / r.lineLengthM
        g.forEachIndexed { i, gate ->
            val e = p.toLocal(gate.point)
            val cross = e.east * uy - e.north * ux // + = right of the line looking downhill
            assertEquals(4.0, abs(cross), 0.05)
            assertTrue(if (i % 2 == 0) cross < 0 else cross > 0)
            assertEquals(r.spacingM * (i + 1), e.east * ux + e.north * uy, 0.05)
        }
        // Real terrain: downhill all the way, ~20°.
        assertTrue("drop ${r.dropM}", r.dropM!! in 90.0..160.0)
        for (i in 1 until g.size) assertTrue(g[i].point.altM!! < g[i - 1].point.altM!! + 3)
        assertTrue(r.warnings.toString(), r.warnings.isEmpty())
        println("generated: " + CourseGenerator.describe(r) + " | start ${r.startElevationM} finish ${r.finishElevationM}")
    }

    @Test fun spacingModeAndWarnings() {
        val r = CourseGenerator.bySpacing(start, finish, 25.0, 8.0)
        assertEquals(12, r.course.gates.size) // floor(330/25) − 1
        assertEquals(CourseGenerator.countFor(330.0, 25.0), r.course.gates.size)
        assertNull(r.dropM)
        assertTrue(r.warnings.contains("No terrain data: elevations unknown."))
        assertTrue(r.course.gates.all { it.point.altM == null })
        // Reversed: finish above start is called out.
        val terrain = TerrainGround.of(realDem(), LocalProjection(finish))!!
        val up = CourseGenerator.byCount(finish, start, 10, 8.0, terrain)
        assertTrue(up.warnings.toString(), up.warnings.any { it.startsWith("The finish is") && it.endsWith("higher than the start.") })
        val tight = CourseGenerator.byCount(start, finish, 60, 8.0)
        assertTrue(tight.warnings.any { it.contains("very tight") })
    }

    @Test fun arPreviewPutsAGateWhereTheSensorsSayAndStatesItsError() {
        val proj = LocalProjection(start)
        val course = GeoCourse("t", listOf(GeoGate(Geo.destination(start, 0.0, 30.0), GateColor.RED)))
        val spots = GeoArPreview.gateSpots(course, start, null, proj)
        assertEquals(30.0, spots[0].distanceM, 0.05)
        // Looking due north and level: the gate base is on the centre column, below the centre.
        val k = ViewIntrinsics(1920.0, 1080.0, 66.0, 40.0)
        val pt = k.project(CameraPose.look(0.0, 0.0), spots[0].pos)!!
        assertEquals(960.0, pt.x, 0.5)
        assertTrue(pt.y > 540)
        // Typical phone sensors: GPS ±5 m, compass ±10°.
        assertEquals(13.8, GeoArPreview.angularErrorDeg(30.0, 5.0, 10.0), 0.1) // atan(5/30)=9.5° ⊕ 10°
        assertEquals(7.35, GeoArPreview.lateralErrorM(30.0, 5.0, 10.0), 0.1)
        assertEquals(400.0, GeoArPreview.pixelError(30.0, 5.0, 10.0, 1920.0, 66.0), 3.0)
        assertEquals(GeoArPreview.Alignment.UNRELIABLE, GeoArPreview.alignment(30.0, 5.0, 10.0))
        // Even with very good sensors (±2 m, ±3°) a gate 15 m away can be ~2.2 m off.
        assertEquals(GeoArPreview.Alignment.APPROXIMATE, GeoArPreview.alignment(15.0, 2.0, 3.0))
        // RTK-grade position (±0.05 m) with ±1° heading: close.
        assertEquals(GeoArPreview.Alignment.CLOSE, GeoArPreview.alignment(30.0, 0.05, 1.0))
    }
}
