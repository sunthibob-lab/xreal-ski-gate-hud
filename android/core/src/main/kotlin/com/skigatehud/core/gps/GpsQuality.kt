package com.skigatehud.core.gps

/** Accuracy grade shown on the dashboard. */
enum class GpsLevel(val label: String) {
    NO_RECEIVER("NO GNSS"),
    NO_FIX("NO FIX"),
    STALE("STALE"),
    INSUFFICIENT("INSUFFICIENT"),
    FAIR("FAIR"),
    GOOD("GOOD"),
}

data class GpsQualityReport(
    val level: GpsLevel,
    val accuracyM: Double?,
    val fixAgeS: Double?,
    val source: FixSource?,
    /** Whether speed/distance may be computed from the current fix. */
    val usable: Boolean,
    val message: String,
)

object GpsQuality {
    const val GOOD_M = 5.0
    /** Fixes worse than this are "insufficient": no speed, no distance. */
    const val USABLE_M = 15.0
    const val STALE_S = 5.0

    fun classify(fix: GpsFix?, nowElapsedNanos: Long, hasReceiver: Boolean = true): GpsQualityReport {
        if (fix == null) {
            return if (!hasReceiver) {
                GpsQualityReport(GpsLevel.NO_RECEIVER, null, null, null, false,
                    "This device has no GNSS receiver. Use a phone with GPS or an external GNSS receiver.")
            } else {
                GpsQualityReport(GpsLevel.NO_FIX, null, null, null, false, "Waiting for a GPS fix: go outside with open sky.")
            }
        }
        val age = (nowElapsedNanos - fix.elapsedNanos) / 1e9
        val acc = fix.accuracyM
        return when {
            age > STALE_S -> GpsQualityReport(GpsLevel.STALE, acc, age, fix.source, false,
                "Last fix is %.0f s old. Values are not current.".format(java.util.Locale.US, age))
            fix.source == FixSource.NETWORK -> GpsQualityReport(GpsLevel.INSUFFICIENT, acc, age, fix.source, false,
                "Network location only: too coarse for speed or distance.")
            acc == null || acc > USABLE_M -> GpsQualityReport(GpsLevel.INSUFFICIENT, acc, age, fix.source, false,
                if (acc == null) "Accuracy unknown: not used." else "Accuracy ±%.0f m: too poor for speed or distance.".format(java.util.Locale.US, acc))
            acc <= GOOD_M -> GpsQualityReport(GpsLevel.GOOD, acc, age, fix.source, true, "GPS accuracy good.")
            else -> GpsQualityReport(GpsLevel.FAIR, acc, age, fix.source, true, "GPS accuracy fair: values are approximate.")
        }
    }
}
