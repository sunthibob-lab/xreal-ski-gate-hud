package com.skigatehud.core.geo

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** WGS84 latitude/longitude in degrees, optional ellipsoid altitude in metres. */
data class GeoPoint(val lat: Double, val lon: Double, val altM: Double? = null) {
    init {
        require(lat in -90.0..90.0) { "latitude out of range: $lat" }
        require(lon in -180.0..180.0) { "longitude out of range: $lon" }
    }
}

/** Local tangent-plane coordinates in metres: +east, +north. */
data class Enu(val east: Double, val north: Double)

object Geo {
    /** Mean Earth radius (IUGG), metres. */
    const val EARTH_RADIUS_M = 6_371_008.8

    private fun rad(d: Double) = d * PI / 180.0
    private fun deg(r: Double) = r * 180.0 / PI

    /** Great-circle distance in metres (haversine). */
    fun distanceM(a: GeoPoint, b: GeoPoint): Double {
        val dLat = rad(b.lat - a.lat)
        val dLon = rad(b.lon - a.lon)
        val h = sin(dLat / 2).let { it * it } + cos(rad(a.lat)) * cos(rad(b.lat)) * sin(dLon / 2).let { it * it }
        return 2 * EARTH_RADIUS_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Initial bearing from [a] to [b], degrees clockwise from true north, 0..360. */
    fun bearingDeg(a: GeoPoint, b: GeoPoint): Double {
        val p1 = rad(a.lat); val p2 = rad(b.lat); val dl = rad(b.lon - a.lon)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return normalizeDeg(deg(atan2(y, x)))
    }

    /** Point reached from [start] travelling [distanceM] on initial [bearingDeg]. */
    fun destination(start: GeoPoint, bearingDeg: Double, distanceM: Double): GeoPoint {
        val d = distanceM / EARTH_RADIUS_M
        val b = rad(bearingDeg)
        val p1 = rad(start.lat); val l1 = rad(start.lon)
        val p2 = asin(sin(p1) * cos(d) + cos(p1) * sin(d) * cos(b))
        val l2 = l1 + atan2(sin(b) * sin(d) * cos(p1), cos(d) - sin(p1) * sin(p2))
        return GeoPoint(deg(p2), normalizeLon(deg(l2)), start.altM)
    }

    fun normalizeDeg(d: Double): Double = ((d % 360.0) + 360.0) % 360.0
    private fun normalizeLon(d: Double): Double = ((d + 540.0) % 360.0) - 180.0
}

/**
 * Local flat-earth (equirectangular) projection around [origin], on the same
 * sphere as [Geo.distanceM] so distances agree. Within a few km of the origin
 * the flattening error is < 0.1%, and the sphere-vs-ellipsoid error < 0.5%:
 * both far below GPS noise.
 */
class LocalProjection(val origin: GeoPoint) {
    private val phi = origin.lat * PI / 180.0
    val metersPerDegLat = Geo.EARTH_RADIUS_M * PI / 180.0
    val metersPerDegLon = metersPerDegLat * cos(phi)

    fun toLocal(p: GeoPoint) = Enu((p.lon - origin.lon) * metersPerDegLon, (p.lat - origin.lat) * metersPerDegLat)

    fun toGeo(e: Enu, altM: Double? = null) =
        GeoPoint(origin.lat + e.north / metersPerDegLat, origin.lon + e.east / metersPerDegLon, altM)

    companion object {
        /** Scene convention (shared with the simulation): +X east, +Y up, -Z north. */
        fun sceneX(e: Enu) = e.east.toFloat()
        fun sceneZ(e: Enu) = (-e.north).toFloat()
    }
}
