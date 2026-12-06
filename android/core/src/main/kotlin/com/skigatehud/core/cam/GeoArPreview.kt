package com.skigatehud.core.cam

import com.skigatehud.core.geo.Enu
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.GeoPoint
import com.skigatehud.core.geo.Ground
import com.skigatehud.core.geo.LocalProjection
import kotlin.math.atan
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * "Pokémon GO-style" preview of a saved geo course over the live camera picture: each gate is
 * placed relative to the device from the device's GPS position, its compass/rotation-sensor
 * orientation and terrain heights. Nothing here is tracked visually, so the overlay is only as
 * good as those sensors. [uncertainty] says how far off it can be, so the UI never presents it
 * as world-locked.
 */
object GeoArPreview {

    /** Where one gate's base lies relative to the viewer: east, north, up (metres), and its distance. */
    data class GateSpot(val index: Int, val pos: V3, val distanceM: Double)

    /**
     * Gate bases relative to a viewer at [viewer] whose eyes (the camera) are [cameraHeightM]
     * above the ground. Heights come from [ground] (terrain) when known, else the gate is put at
     * the viewer's ground level (and [GateSpot.pos] z is then only a guess).
     */
    fun gateSpots(course: GeoCourse, viewer: GeoPoint, ground: Ground?, projection: LocalProjection, cameraHeightM: Double = 1.6): List<GateSpot> {
        val v = projection.toLocal(viewer)
        val hv = ground?.heightAt(v) ?: 0.0
        return course.gates.mapIndexed { i, g ->
            val e = projection.toLocal(g.point)
            val hg = ground?.heightAt(e) ?: hv
            val p = V3(e.east - v.east, e.north - v.north, hg - hv - cameraHeightM)
            GateSpot(i, p, hypot(p.x, p.y))
        }
    }

    /**
     * Angular error of a gate at [distanceM] (degrees, about 68 %), from the horizontal GPS error
     * [gpsAccuracyM] of the viewer (the gates' own positions are taken as exact) and the heading
     * error [headingErrorDeg] of the device compass. They are independent, so they add in
     * quadrature.
     */
    fun angularErrorDeg(distanceM: Double, gpsAccuracyM: Double, headingErrorDeg: Double): Double {
        val pos = Math.toDegrees(atan(gpsAccuracyM / distanceM.coerceAtLeast(0.5)))
        return sqrt(pos * pos + headingErrorDeg * headingErrorDeg)
    }

    /** The same error as a sideways distance at the gate, metres. */
    fun lateralErrorM(distanceM: Double, gpsAccuracyM: Double, headingErrorDeg: Double): Double =
        distanceM * kotlin.math.tan(Math.toRadians(angularErrorDeg(distanceM, gpsAccuracyM, headingErrorDeg).coerceAtMost(80.0)))

    /** The same error in screen pixels for a view [viewWidthPx] wide covering [hFovDeg]. */
    fun pixelError(distanceM: Double, gpsAccuracyM: Double, headingErrorDeg: Double, viewWidthPx: Double, hFovDeg: Double): Double =
        angularErrorDeg(distanceM, gpsAccuracyM, headingErrorDeg) / hFovDeg * viewWidthPx

    /** Honest label for the preview's alignment. */
    enum class Alignment(val label: String) {
        CLOSE("Roughly aligned (sensor estimate)"),
        APPROXIMATE("Approximate: gates may be several metres off"),
        UNRELIABLE("Not aligned: GPS or compass too inaccurate here"),
    }

    fun alignment(nearestGateM: Double, gpsAccuracyM: Double?, headingErrorDeg: Double?): Alignment {
        if (gpsAccuracyM == null || headingErrorDeg == null) return Alignment.UNRELIABLE
        val lateral = lateralErrorM(nearestGateM, gpsAccuracyM, headingErrorDeg)
        return when {
            lateral <= 2.0 -> Alignment.CLOSE
            lateral <= 6.0 -> Alignment.APPROXIMATE
            else -> Alignment.UNRELIABLE
        }
    }

    /** Convenience: local position of a geo point. */
    fun local(projection: LocalProjection, p: GeoPoint): Enu = projection.toLocal(p)
}
