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

    /**
     * Horizontal error to assume for a gate's own position: its survey uncertainty, or
     * [ESTIMATE_ASSUMED_M] for a map estimate (its real error is unknown; this is labelled as an
     * assumption). A planned gate has no physical counterpart, so there is nothing to be off from.
     */
    fun gateErrorM(g: com.skigatehud.core.geo.GeoGate): Double = when (g.source) {
        com.skigatehud.core.geo.GateSource.SURVEYED -> g.survey?.uncertaintyM ?: ESTIMATE_ASSUMED_M
        com.skigatehud.core.geo.GateSource.MAP_ESTIMATE -> ESTIMATE_ASSUMED_M
        com.skigatehud.core.geo.GateSource.PLANNED -> 0.0
    }
    const val ESTIMATE_ASSUMED_M = 5.0

    /** Viewer and gate position errors combined (independent, so in quadrature). */
    fun positionErrorM(viewerAccuracyM: Double, gateErrorM: Double) = sqrt(viewerAccuracyM * viewerAccuracyM + gateErrorM * gateErrorM)

    /**
     * Heading from a sighting: the user centres a real, surveyed gate pole in the camera crosshair.
     * The bearing from the viewer to that gate's coordinates, minus the camera heading the sensors
     * report, is the compass correction. What remains is the angle the two position errors subtend
     * at that distance, plus [SIGHT_DEG] for aiming. Valid only while the user stays on the spot.
     */
    data class Sighting(val gateIndex: Int, val distanceM: Double, val trimDeg: Double, val headingErrorDeg: Double)

    const val SIGHT_DEG = 1.0
    const val MIN_SIGHT_DISTANCE_M = 15.0

    /** Null when the gate is not surveyed, or too close for the sighting to say anything about heading. */
    fun sight(viewer: GeoPoint, viewerAccuracyM: Double, course: GeoCourse, gateIndex: Int, cameraHeadingDeg: Double): Sighting? {
        val g = course.gates.getOrNull(gateIndex) ?: return null
        if (g.source != com.skigatehud.core.geo.GateSource.SURVEYED || g.survey == null) return null
        val d = com.skigatehud.core.geo.Geo.distanceM(viewer, g.point)
        if (d < MIN_SIGHT_DISTANCE_M) return null
        val bearing = com.skigatehud.core.geo.Geo.bearingDeg(viewer, g.point)
        val trim = ((bearing - cameraHeadingDeg + 540.0) % 360.0) - 180.0
        val err = Math.toDegrees(atan(positionErrorM(viewerAccuracyM, g.survey.uncertaintyM) / d)) + SIGHT_DEG
        return Sighting(gateIndex, d, trim, err)
    }

    /** Convenience: local position of a geo point. */
    fun local(projection: LocalProjection, p: GeoPoint): Enu = projection.toLocal(p)
}
