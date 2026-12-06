package com.skigatehud.core.gps

import com.skigatehud.core.geo.GeoPoint

/**
 * Where a fix came from. EXTERNAL = mock/test provider (e.g. a Bluetooth GNSS
 * bridge app). SIMULATED = generated demo data, always labelled as such.
 */
enum class FixSource { GPS, NETWORK, FUSED, EXTERNAL, FILE, SIMULATED }

/**
 * One location fix, copied out of android.location.Location so the logic stays
 * testable on the JVM. Optional values are null when the provider did not report them.
 */
data class GpsFix(
    /** UTC wall-clock time of the fix (ms since epoch). */
    val timeMs: Long,
    /** Monotonic time of the fix (ns, SystemClock.elapsedRealtimeNanos base). */
    val elapsedNanos: Long,
    val lat: Double,
    val lon: Double,
    val altitudeM: Double? = null,
    /** 68% horizontal accuracy radius, metres. */
    val accuracyM: Double? = null,
    val verticalAccuracyM: Double? = null,
    /** Doppler speed over ground from the receiver, m/s. */
    val speedMps: Double? = null,
    val speedAccuracyMps: Double? = null,
    val bearingDeg: Double? = null,
    val source: FixSource = FixSource.GPS,
) {
    val point: GeoPoint get() = GeoPoint(lat, lon, altitudeM)
}

/** Satellite status from GnssStatus (null fields = unknown). */
data class SatelliteInfo(val used: Int, val visible: Int, /** Strongest signal (carrier-to-noise density, dB-Hz) among visible satellites, if reported. */ val bestCn0DbHz: Double? = null)
