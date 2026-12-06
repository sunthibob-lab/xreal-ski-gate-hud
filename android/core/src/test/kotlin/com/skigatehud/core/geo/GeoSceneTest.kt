package com.skigatehud.core.geo

import com.skigatehud.core.Mat4
import com.skigatehud.core.PreviewRenderer
import com.skigatehud.core.SceneStyle
import com.skigatehud.core.gps.FakeGps
import com.skigatehud.core.gps.RunRecorder
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GeoSceneTest {
    private val start = GeoPoint(47.13, 10.265)
    private val course = GeoCourse.generate("GS", start, 180.0, 12, 22.0, 3.0, 4.5)
    private val proj = course.projection()!!

    private fun ndc(cam: com.skigatehud.core.CameraPose, x: Float, y: Float, z: Float): FloatArray {
        val vp = Mat4.multiply(Mat4.perspective(SceneStyle.FOV_Y_DEG, 16f / 9f, 0.1f, 500f),
            Mat4.lookAt(cam.eyeX, cam.eyeY, cam.eyeZ, cam.targetX, cam.targetY, cam.targetZ, cam.upX, cam.upY, cam.upZ))
        val c = Mat4.transform(vp, x, y, z)
        return floatArrayOf(c[0] / c[3], c[1] / c[3], c[3])
    }

    @Test fun gatesFaceTheCourseDirection() {
        val frame = GeoSceneBuilder.build(course, proj, GeoCameras.orbit(Enu(0.0, -100.0), 200.0, 0.0, 40.0))
        // Course runs south (bearing 180): panels span east-west, so yaw = -180° (or equivalent).
        val panels = frame.boxes.filter { it.sz == 0.04f }
        assertEquals(12, panels.size)
        panels.forEach { assertEquals(0f, kotlin.math.sin(it.yawRad.toDouble()).toFloat(), 0.05f) }
        // Poles of each gate are ~width apart.
        val poles = frame.boxes.filter { it.sy == SceneStyle.POLE_HEIGHT && it.sx == SceneStyle.POLE_THICKNESS }
        assertEquals(24, poles.size)
        assertEquals(4.5f, kotlin.math.abs(poles[0].cx - poles[1].cx), 0.6f)
    }

    @Test fun firstPersonLookingDownCourseSeesGatesAhead() {
        val viewer = Enu(0.0, 15.0) // standing 15 m uphill (north) of gate 1, facing south
        val cam = GeoCameras.lookHeading(viewer, 180.0, -8.0)
        val g1 = proj.toLocal(course.gates[0].point)
        val p = ndc(cam, LocalProjection.sceneX(g1), 1f, LocalProjection.sceneZ(g1))
        assertTrue(p[2] > 0 && p[0] in -1f..1f && p[1] in -1f..1f, "gate 1 should be on screen: ${p.toList()}")
        // Facing north instead: gate 1 is behind the viewer.
        val back = ndc(GeoCameras.lookHeading(viewer, 0.0, 0.0), LocalProjection.sceneX(g1), 1f, LocalProjection.sceneZ(g1))
        assertTrue(back[2] < 0)
    }

    @Test fun sensorStyleOrientationMatchesHeading() {
        // forward = east, up = up  ->  same as heading 90°.
        val a = GeoCameras.lookFrom(Enu(0.0, 0.0), doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0))
        val b = GeoCameras.lookHeading(Enu(0.0, 0.0), 90.0, 0.0)
        assertEquals(a.targetX, b.targetX, 1e-4f); assertEquals(a.targetZ, b.targetZ, 1e-4f)
        assertEquals(1f, a.upY, 1e-6f)
    }

    @Test fun orbitCameraLooksAtCenterFromSouth() {
        val c = GeoCameras.orbit(Enu(10.0, 20.0), 100.0, 0.0, 30.0)
        assertTrue(-c.eyeZ < 20f, "camera south of centre")
        assertEquals(50f, c.eyeY, 0.01f)
    }

    @Test fun renderGeoPreviews() {
        val dir = File(System.getProperty("preview.dir") ?: "build/preview").apply { mkdirs() }
        val r = PreviewRenderer(1280, 720)
        val local = course.gates.map { proj.toLocal(it.point) }
        val center = GeoCameras.center(local)
        val orbit = GeoSceneBuilder.build(course, proj, GeoCameras.orbit(center, GeoCameras.fitDistance(local, center), 25.0, 35.0), fovYDeg = 50f)
        ImageIO.write(r.renderFrame(orbit), "png", File(dir, "geo_orbit.png"))
        val stand = GeoSceneBuilder.build(course, proj, GeoCameras.lookHeading(Enu(2.0, 18.0), 180.0, -6.0),
            GeoOverlay(viewer = Enu(2.0, 18.0), viewerAccuracyM = 4.0))
        ImageIO.write(r.renderFrame(stand), "png", File(dir, "geo_stationary.png"))

        val rec = RunRecorder()
        val fixes = FakeGps.descent(30, 9.0, noiseM = 1.5, bearing = 180.0)
            .map { it.copy(lat = it.lat + (start.lat - FakeGps.START.lat), lon = it.lon + (start.lon - FakeGps.START.lon)) }
        rec.start(fixes.first().elapsedNanos, 0L); fixes.forEach { rec.onFix(it) }
        val replay = ReplayTrack(rec.stop(fixes.last().elapsedNanos, "r"), proj)
        val st = replay.at(12.0)
        val chase = GeoSceneBuilder.build(course, proj, GeoCameras.chase(st.pos, st.headingDeg),
            GeoOverlay(track = replay.samples, skier = st.pos))
        ImageIO.write(r.renderFrame(chase), "png", File(dir, "geo_replay.png"))
        assertTrue(File(dir, "geo_replay.png").length() > 1000)
    }
}
