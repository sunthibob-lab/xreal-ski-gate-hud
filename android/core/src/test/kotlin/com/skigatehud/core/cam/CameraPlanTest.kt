package com.skigatehud.core.cam

import com.skigatehud.core.GateColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.tan

class CameraPlanTest {
    private val k = ViewIntrinsics(1600.0, 1080.0, 66.0, 52.0)

    @Test fun projectAndRayAreInverse() {
        val pose = CameraPose.look(165.0, -12.0)
        for ((sx, sy) in listOf(800.0 to 540.0, 100.0 to 900.0, 1500.0 to 60.0)) {
            val d = k.ray(pose, sx, sy)
            val p = k.project(pose, d * 37.0)!!
            assertEquals(sx, p.x, 1e-6); assertEquals(sy, p.y, 1e-6)
        }
    }

    @Test fun centrePixelLooksAlongForward() {
        val pose = CameraPose.look(90.0, 0.0)
        val d = k.ray(pose, k.cx, k.cy)
        assertEquals(1.0, d.x, 1e-9); assertEquals(0.0, d.z, 1e-9)
        assertEquals(90.0, pose.headingDeg, 1e-9)
    }

    @Test fun fillCenterUsesTheLargerScale() {
        // 2:1 view filled by a 4:3 image: width decides, vertical is cropped.
        val v = ViewIntrinsics(2000.0, 1000.0, 60.0, 46.8)
        assertEquals(60.0, v.visibleHFovDeg, 1e-6)
        val (h, vv) = ViewIntrinsics.fovFromLens(4.0, 6.4, 4.8)
        assertTrue(h in 77.0..78.0 && vv in 61.0..62.0)
    }

    @Test fun flatGroundDistanceFromDepressionAngle() {
        val g = GroundModel(cameraHeightM = 1.6)
        val pose = CameraPose.look(0.0, -10.0)
        val p = g.intersect(k.ray(pose, k.cx, k.cy))!!
        assertEquals(1.6 / tan(Math.toRadians(10.0)), p.y, 1e-6) // 9.07 m north
        assertEquals(-1.6, p.z, 1e-9)
        assertNull("sky", g.intersect(k.ray(CameraPose.look(0.0, 5.0), k.cx, k.cy)))
    }

    @Test fun slopeFallingAwayPutsTheSamePixelFurther() {
        val pose = CameraPose.look(180.0, -15.0) // looking downhill (south)
        val flat = GroundModel(1.6, 0.0, 180.0).intersect(k.ray(pose, k.cx, k.cy))!!
        val steep = GroundModel(1.6, 10.0, 180.0).intersect(k.ray(pose, k.cx, k.cy))!!
        assertTrue(hypot(steep.x, steep.y) > hypot(flat.x, flat.y) * 1.5)
        // The intersection lies on the plane.
        val g = GroundModel(1.6, 10.0, 180.0)
        assertEquals(g.heightAt(steep.x, steep.y), steep.z, 1e-9)
        // Looking uphill on that slope gives a nearer point.
        val up = g.intersect(k.ray(CameraPose.look(0.0, -15.0), k.cx, k.cy))!!
        assertTrue(hypot(up.x, up.y) < hypot(flat.x, flat.y))
    }

    @Test fun tapPlacedGateStaysOnTheTappedPixelAndFollowsPureRotation() {
        var c = CameraCourse("t", ground = GroundModel(1.7, 12.0, 170.0))
        val pose = CameraPose.look(170.0, -14.0)
        val hit = PlanGeometry.groundAt(c, pose, k, 1000.0, 700.0)!!
        c = c.add(PlanGate(c.nextColor(), hit.x, hit.y))
        val base = PlanGeometry.gateBase(c, 0)
        val p = k.project(pose, base)!!
        assertEquals(1000.0, p.x, 1e-6); assertEquals(700.0, p.y, 1e-6)
        // Turning the camera 10 deg right moves the gate left on screen, by the pinhole amount.
        val turned = CameraPose.look(180.0, -14.0)
        val p2 = k.project(turned, base)!!
        assertTrue(p2.x < p.x - 200)
        // The gate is a fixed 3D point: projecting with the original pose again is unchanged.
        assertEquals(p, k.project(pose, base))
    }

    @Test fun behindTheCameraIsNotProjected() {
        val pose = CameraPose.look(0.0, 0.0)
        assertNull(k.project(pose, V3(0.0, -10.0, 0.0)))
        assertNotNull(k.project(pose, V3(0.0, 10.0, 0.0)))
    }

    @Test fun gateGeometryStandsOnTheGroundAcrossTheSlope() {
        val c = CameraCourse("t", listOf(PlanGate(GateColor.RED, 0.0, -20.0, 4.0)), GroundModel(1.6, 15.0, 180.0))
        val q = PlanGeometry.gateQuads(c, 0)
        assertEquals(3, q.size)
        val panel = q.single { it.isPanel }
        // Panel spans 4 m east-west (across a slope falling south).
        assertEquals(4.0, abs(panel.corners[0].x - panel.corners[1].x), 1e-9)
        assertEquals(0.0, panel.corners[0].y - panel.corners[1].y, 1e-9)
        // Poles start on the snow and are POLE_HEIGHT tall.
        val pole = q.first { !it.isPanel }
        val bottom = pole.corners[0]
        assertEquals(c.ground.heightAt(bottom.x, bottom.y), bottom.z, 0.01) // pole quads are offset by half their thickness
        assertEquals(PlanGeometry.POLE_HEIGHT_M, pole.corners[3].z - bottom.z, 1e-6)
        assertEquals(GateColor.RED, panel.color)
    }

    @Test fun editingAddsAlternatesMovesDeletesAndReorders() {
        var c = CameraCourse("t")
        assertEquals(GateColor.RED, c.nextColor())
        c = c.add(PlanGate(c.nextColor(), 0.0, -10.0))
        c = c.add(PlanGate(c.nextColor(), 3.0, -20.0))
        c = c.add(PlanGate(c.nextColor(), 0.0, -30.0))
        assertEquals(listOf(GateColor.RED, GateColor.BLUE, GateColor.RED), c.gates.map { it.color })
        c = c.moveTo(1, 4.0, -21.0)
        assertEquals(4.0, c.gates[1].east, 0.0)
        c = c.moveEarlier(2)
        assertEquals(-30.0, c.gates[1].north, 0.0)
        c = c.moveLater(1)
        assertEquals(-30.0, c.gates[2].north, 0.0)
        assertEquals(c, c.moveEarlier(0)) // already first
        assertEquals(c, c.moveLater(2))
        c = c.recolor(0)
        assertEquals(GateColor.BLUE, c.gates[0].color)
        c = c.delete(1)
        assertEquals(2, c.gates.size)
        assertEquals(c, c.delete(7))
    }

    @Test fun hitTestFindsTheNearestGate() {
        val pose = CameraPose.look(180.0, -12.0)
        var c = CameraCourse("t", ground = GroundModel(1.6, 10.0, 180.0))
        for (x in listOf(500.0, 1100.0)) {
            val p = PlanGeometry.groundAt(c, pose, k, x, 800.0)!!
            c = c.add(PlanGate(c.nextColor(), p.x, p.y))
        }
        assertEquals(1, PlanGeometry.hitTest(c, pose, k, 1110.0, 790.0, 60.0))
        assertEquals(0, PlanGeometry.hitTest(c, pose, k, 505.0, 800.0, 60.0))
        assertNull(PlanGeometry.hitTest(c, pose, k, 800.0, 200.0, 60.0))
    }

    @Test fun fileFormatRoundTrips() {
        val c = CameraCourse("Training, Run 3", listOf(
            PlanGate(GateColor.RED, 1.25, -12.5, 4.0), PlanGate(GateColor.BLUE, -3.0, -24.75, 3.5)),
            GroundModel(1.55, 14.0, 172.5), 47.129, 10.263, 6.0, 1_700_000_000_000L)
        val back = CameraCourseFormat.read(CameraCourseFormat.write(c))
        assertEquals(c, back)
        val noAnchor = c.copy(anchorLat = null, anchorLon = null, anchorAccuracyM = null)
        assertEquals(noAnchor, CameraCourseFormat.read(CameraCourseFormat.write(noAnchor)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOtherFiles() { CameraCourseFormat.read("<gpx></gpx>") }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBadGround() { CameraCourseFormat.read(CameraCourseFormat.HEADER + "\nground=-1,0,0\n") }

    @Test fun yawTrimRotatesTheView() {
        val pose = CameraPose.look(100.0, -5.0)
        assertEquals(103.0, pose.yawed(3.0).headingDeg, 1e-9)
        assertEquals(pose.pitchDeg, pose.yawed(3.0).pitchDeg, 1e-9)
    }
}
