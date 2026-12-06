package com.skigatehud.core.gps

import java.util.Locale

/** Which location permission the user granted (Android 12+ lets them pick "Approximate"). */
enum class LocationPermission { NONE, APPROXIMATE, PRECISE }

/** Everything the device tells us about location, collected by the app; pure data for testing. */
data class GpsEnvironment(
    val permission: LocationPermission,
    /** Android's location master switch; null if unknown. */
    val locationEnabled: Boolean?,
    /** PackageManager.FEATURE_LOCATION_GPS. */
    val gnssHardware: Boolean,
    val providers: List<String>,
    val enabledProviders: List<String>,
    /** Seconds since the app started listening to the GPS provider; null when not listening. */
    val searchingS: Double?,
    val satellites: SatelliteInfo?,
    /** Last satellite (or external receiver) fix and last network fix. */
    val gpsFix: GpsFix?,
    val networkFix: GpsFix?,
    val nowNanos: Long,
)

enum class GpsCause {
    NO_PERMISSION, LOCATION_OFF, APPROXIMATE_ONLY, NO_GNSS_HARDWARE, GPS_PROVIDER_OFF,
    STARTING, NO_SATELLITE_DATA, NO_SATELLITES, WEAK_SIGNAL, SIGNAL_LOST, POOR_ACCURACY, FAIR, GOOD,
}

/** What the user can do about it. */
enum class GpsAction { GRANT_PERMISSION, GRANT_PRECISE, OPEN_LOCATION_SETTINGS, GO_OUTSIDE, USE_EXTERNAL_RECEIVER, NONE }

data class GpsDiagnosis(
    val cause: GpsCause,
    /** Short status for chips and tiles. */
    val headline: String,
    /** One or two plain sentences: what is happening and why. */
    val detail: String,
    val action: GpsAction,
    /** True when speed/distance can be measured now. */
    val usable: Boolean,
) {
    companion object {
        /** After this long without satellites in view, "indoors" is the likely reason. */
        const val NO_SATELLITES_AFTER_S = 30.0

        fun of(env: GpsEnvironment): GpsDiagnosis {
            val q = GpsQuality.classify(env.gpsFix, env.nowNanos, true)
            val net = env.networkFix?.let { n ->
                val age = (env.nowNanos - n.elapsedNanos) / 1e9
                if (age < 120) String.format(Locale.US, " Network location (Wi-Fi/cell) is available, ±%.0f m: shown as approximate, never used for speed.", n.accuracyM ?: Double.NaN) else null
            } ?: ""
            fun d(c: GpsCause, h: String, t: String, a: GpsAction, u: Boolean = false) = GpsDiagnosis(c, h, t, a, u)

            if (env.permission == LocationPermission.NONE)
                return d(GpsCause.NO_PERMISSION, "Location not allowed", "The app has no location permission, so it cannot read GPS.", GpsAction.GRANT_PERMISSION)
            if (env.locationEnabled == false)
                return d(GpsCause.LOCATION_OFF, "Location is off", "Location is switched off in Android settings. Turn it on to use GPS.", GpsAction.OPEN_LOCATION_SETTINGS)
            if (env.permission == LocationPermission.APPROXIMATE)
                return d(GpsCause.APPROXIMATE_ONLY, "Approximate location only",
                    "You allowed only approximate location. Android then deliberately blurs your position to a coarse level, so speed and distance can't be measured. Allow precise location.",
                    GpsAction.GRANT_PRECISE)
            val hasGpsProvider = "gps" in env.providers
            if (!env.gnssHardware && !hasGpsProvider && env.gpsFix == null)
                return d(GpsCause.NO_GNSS_HARDWARE, "No GPS receiver",
                    "This device reports no GNSS (GPS) receiver.$net Record runs on a phone with GPS, or connect an external GNSS receiver.",
                    GpsAction.USE_EXTERNAL_RECEIVER)
            if (hasGpsProvider && "gps" !in env.enabledProviders && env.gpsFix == null)
                return d(GpsCause.GPS_PROVIDER_OFF, "GPS provider off", "The GPS provider is disabled on this device.$net", GpsAction.OPEN_LOCATION_SETTINGS)

            when (q.level) {
                GpsLevel.GOOD -> return d(GpsCause.GOOD, "GPS good", String.format(Locale.US, "Satellite fix ±%.0f m.", q.accuracyM), GpsAction.NONE, true)
                GpsLevel.FAIR -> return d(GpsCause.FAIR, "GPS fair", String.format(Locale.US, "Satellite fix ±%.0f m: values are approximate.", q.accuracyM), GpsAction.NONE, true)
                GpsLevel.INSUFFICIENT -> return d(GpsCause.POOR_ACCURACY, "GPS too inaccurate",
                    (q.accuracyM?.let { String.format(Locale.US, "Fix accuracy ±%.0f m: too poor for speed or distance.", it) } ?: "Fix accuracy unknown.") +
                        " Open sky away from buildings and trees helps.", GpsAction.GO_OUTSIDE)
                GpsLevel.STALE -> return d(GpsCause.SIGNAL_LOST, "GPS signal lost",
                    String.format(Locale.US, "No new satellite fix for %.0f s. Indoors, in a tunnel or a gondola the signal is blocked.", q.fixAgeS ?: 0.0) + net, GpsAction.GO_OUTSIDE)
                else -> Unit
            }
            // No satellite fix yet.
            val s = env.searchingS ?: 0.0
            val sat = env.satellites
            return when {
                sat == null && s < 10 -> d(GpsCause.STARTING, "Starting GPS…", "Waiting for the receiver.$net", GpsAction.NONE)
                sat == null -> d(GpsCause.NO_SATELLITE_DATA, "Searching for GPS…",
                    String.format(Locale.US, "No fix after %.0f s and the receiver reports no satellite data.", s) + net, GpsAction.GO_OUTSIDE)
                sat.visible == 0 && s >= NO_SATELLITES_AFTER_S -> d(GpsCause.NO_SATELLITES, "No satellites: indoors?",
                    String.format(Locale.US, "No satellites in view after %.0f s. GPS does not work indoors: go outside with open sky.", s) + net, GpsAction.GO_OUTSIDE)
                else -> d(GpsCause.WEAK_SIGNAL, "Searching for GPS…",
                    String.format(Locale.US, "%d satellites in view, %d used%s. A first fix outdoors usually takes 30 s to a few minutes.",
                        sat.visible, sat.used, sat.bestCn0DbHz?.let { String.format(Locale.US, ", strongest %.0f dB-Hz", it) } ?: "") + net,
                    if (sat.visible < 4) GpsAction.GO_OUTSIDE else GpsAction.NONE)
            }
        }
    }
}
