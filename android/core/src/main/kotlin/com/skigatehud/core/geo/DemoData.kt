package com.skigatehud.core.geo

import com.skigatehud.core.gps.FixSource
import com.skigatehud.core.gps.GpsFix
import com.skigatehud.core.gps.RecordedRun
import com.skigatehud.core.gps.SpeedSource
import com.skigatehud.core.gps.TrackPoint
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

/**
 * Labelled demo data so the course view, map and replay can be tried indoors
 * without GPS. Everything produced here is marked SIMULATED and named "DEMO".
 * It is never mixed with real GPS data.
 */
object DemoData {
    /**
     * Sample coordinates on an open slope; not a real race course. Chosen from the AWS Terrain
     * Tiles DEM (z14) for an even ~20° fall line toward [SAMPLE_BEARING_DEG]; the altitude is the
     * DEM elevation there (≈2136 m), not a GPS reading.
     */
    val SAMPLE_START = GeoPoint(47.1080, 10.2712, 2136.0)
    const val SAMPLE_BEARING_DEG = 255.0
    const val PREFIX = "DEMO"

    fun course(): GeoCourse =
        GeoCourse.generate("$PREFIX course (sample coordinates)", SAMPLE_START, SAMPLE_BEARING_DEG, 14, 24.0, 3.5, 4.5)

    /**
     * A simulated skier following [course]: smooth turns around the gates at
     * 30–45 km/h, 1 Hz fixes with ±3 m noise, like a phone GNSS would give.
     */
    fun run(course: GeoCourse, startTimeMs: Long, seed: Long = 3): RecordedRun {
        require(course.gates.size >= 2)
        val rnd = Random(seed)
        val proj = course.projection()!!
        val local = course.gates.map { proj.toLocal(it.point) }
        // Path: centre line through the gates with a sinusoidal swing through each gate.
        val dir = Math.toRadians(course.bearingDeg ?: 180.0)
        val ue = kotlin.math.sin(dir); val un = kotlin.math.cos(dir) // downhill unit vector
        val startE = local.first().let { Enu(it.east - 25 * ue, it.north - 25 * un) } // 25 m above gate 1
        val pts = ArrayList<TrackPoint>()
        var dist = 0.0
        var t = 0
        val waypoints = listOf(startE) + local + listOf(local.last().let { Enu(it.east + 30 * ue, it.north + 30 * un) })
        val legLengths = waypoints.zipWithNext().map { (a, b) -> kotlin.math.hypot(b.east - a.east, b.north - a.north) }
        val total = legLengths.sum()
        var alt = SAMPLE_START.altM ?: 2000.0
        while (dist < total) {
            val speed = (8.5 + 3.5 * sin(t * 2 * PI / 9.0)).coerceAtLeast(5.0) // m/s
            // Find position along the waypoint polyline.
            var d = dist; var leg = 0
            while (leg < legLengths.size - 1 && d > legLengths[leg]) { d -= legLengths[leg]; leg++ }
            val a = waypoints[leg]; val b = waypoints[leg + 1]; val f = (d / legLengths[leg]).coerceIn(0.0, 1.0)
            val e = Enu(a.east + (b.east - a.east) * f + rnd.nextGaussian() * 1.5, a.north + (b.north - a.north) * f + rnd.nextGaussian() * 1.5)
            alt -= speed * 0.36 // ≈20° slope
            val p = proj.toGeo(e, alt + rnd.nextGaussian() * 2.0)
            val fix = GpsFix(
                timeMs = startTimeMs + t * 1000L, elapsedNanos = t * 1_000_000_000L,
                lat = p.lat, lon = p.lon, altitudeM = p.altM, accuracyM = 3.0 + rnd.nextDouble() * 2,
                speedMps = speed, speedAccuracyMps = 0.4, source = FixSource.SIMULATED,
            )
            pts += TrackPoint(fix, 0, speed, SpeedSource.DOPPLER)
            dist += speed; t++
        }
        return RecordedRun("$PREFIX run (simulated)", startTimeMs, pts, t.toDouble() - 1, course.name)
    }
}
