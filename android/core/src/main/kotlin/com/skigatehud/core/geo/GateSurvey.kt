package com.skigatehud.core.geo

import com.skigatehud.core.gps.FixSource
import com.skigatehud.core.gps.GpsFix
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Where a gate's coordinates came from. Stored with every gate, shown everywhere a gate is shown.
 */
enum class GateSource(val label: String) {
    /** Someone stood at the physical gate and the phone averaged its GPS fixes there ([GateSurvey]). */
    SURVEYED("Surveyed on site"),
    /** A real gate, placed by hand on the 3D map where the user believes it stands. Accuracy unknown. */
    MAP_ESTIMATE("Estimated on map"),
    /** A designed gate (generated or drawn as a plan). There is no physical gate behind it. */
    PLANNED("Planned"),
}

/** What the screens show for one gate: source and, for a survey, whether it was good enough. */
enum class GateStatus(val label: String, val short: String) {
    VERIFIED("Verified on site", "✓"),
    SURVEYED_LOW_ACCURACY("Surveyed on site, low accuracy", "≈"),
    MAP_ESTIMATE("Estimated on map", "~"),
    PLANNED("Planned, not a physical gate", "○"),
}

/**
 * The record of an on-site GPS survey of one physical gate.
 *
 * [accuracyM] is the median of the receiver's own 68 % accuracy figures; [spreadM] is the RMS
 * scatter of the fixes around their mean. [uncertaintyM] is the larger of the two (and of twice
 * the scatter), so neither an optimistic receiver nor a lucky cluster hides the error. It is a
 * GPS figure: it says how far the stored point may be from where the phone was held.
 */
data class GateSurvey(
    val samples: Int,
    val accuracyM: Double,
    val spreadM: Double,
    val timeMs: Long,
    val durationS: Double,
) {
    val uncertaintyM: Double get() = max(accuracyM, 2 * spreadM)

    /** Good enough to call the location verified (it is still ± [uncertaintyM]). */
    val verified: Boolean get() = samples >= GateSurveyor.MIN_SAMPLES && uncertaintyM <= VERIFIED_MAX_M

    fun describe(): String = String.format(Locale.US, "GPS ±%.1f m · %d fixes over %.0f s", uncertaintyM, samples, durationS)

    companion object {
        /** Largest survey uncertainty still called "verified". Typical phone GPS in the open: 2–5 m. */
        const val VERIFIED_MAX_M = 5.0
    }
}

/**
 * Averages GPS fixes while the user stands still at a physical gate.
 *
 * Accepts only fresh, distinct fixes from a real receiver (not network, file or simulated), with a
 * reported accuracy of [maxAccuracyM] or better, taken while not moving. Weighted by 1/accuracy².
 */
class GateSurveyor(
    private val minSamples: Int = MIN_SAMPLES,
    private val maxAccuracyM: Double = 15.0,
    private val maxSpeedMps: Double = 0.6,
) {
    enum class Outcome { ACCEPTED, DUPLICATE, NOT_GPS, NO_ACCURACY, TOO_INACCURATE, MOVING }

    private val fixes = ArrayList<GpsFix>()
    var rejected = 0; private set
    var lastOutcome: Outcome? = null; private set

    val count: Int get() = fixes.size
    val done: Boolean get() = fixes.size >= minSamples
    val target: Int get() = minSamples

    fun reset() { fixes.clear(); rejected = 0; lastOutcome = null }

    /** [speedMps]: the app's current speed estimate (null = unknown, then the fix's own speed is used). */
    fun add(fix: GpsFix, speedMps: Double? = fix.speedMps): Outcome {
        val o = when {
            fixes.any { it.elapsedNanos == fix.elapsedNanos } -> Outcome.DUPLICATE
            fix.source == FixSource.NETWORK || fix.source == FixSource.FILE || fix.source == FixSource.SIMULATED -> Outcome.NOT_GPS
            fix.accuracyM == null -> Outcome.NO_ACCURACY
            fix.accuracyM > maxAccuracyM -> Outcome.TOO_INACCURATE
            speedMps != null && speedMps > maxSpeedMps -> Outcome.MOVING
            else -> Outcome.ACCEPTED
        }
        if (o == Outcome.ACCEPTED) fixes += fix else if (o != Outcome.DUPLICATE) rejected++
        lastOutcome = o
        return o
    }

    /** Weighted mean position and the survey record, or null before [minSamples] fixes. */
    fun result(): Pair<GeoPoint, GateSurvey>? {
        if (fixes.size < minSamples) return null
        var sw = 0.0; var sLat = 0.0; var sLon = 0.0
        for (f in fixes) { val w = 1.0 / (f.accuracyM!! * f.accuracyM); sw += w; sLat += w * f.lat; sLon += w * f.lon }
        val lat = sLat / sw; val lon = sLon / sw
        val mPerLat = 111_320.0; val mPerLon = 111_320.0 * cos(Math.toRadians(lat))
        val rms = sqrt(fixes.sumOf { f ->
            val dn = (f.lat - lat) * mPerLat; val de = (f.lon - lon) * mPerLon; dn * dn + de * de
        } / fixes.size)
        val accs = fixes.map { it.accuracyM!! }.sorted()
        val median = if (accs.size % 2 == 1) accs[accs.size / 2] else (accs[accs.size / 2 - 1] + accs[accs.size / 2]) / 2
        val dur = (fixes.maxOf { it.elapsedNanos } - fixes.minOf { it.elapsedNanos }) / 1e9
        return GeoPoint(lat, lon) to GateSurvey(fixes.size, median, rms, fixes.last().timeMs, dur)
    }

    companion object { const val MIN_SAMPLES = 20 }
}
