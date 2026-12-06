package com.skigatehud.core.gps

/**
 * Sums descent from a stream of altitudes, ignoring changes smaller than
 * [HYSTERESIS_M] so GPS altitude noise is not counted as vertical metres.
 * Used live (dashboard) and after the run (statistics), so both agree.
 */
class DescentAccumulator(private val hysteresisM: Double = HYSTERESIS_M) {
    private var ref: Double? = null
    private var total = 0.0
    private var samples = 0

    /** Total descent so far, or null with fewer than 2 samples. */
    val totalM: Double? get() = if (samples >= 2) total else null

    fun reset() { ref = null; total = 0.0; samples = 0 }

    fun add(altitudeM: Double) {
        samples++
        val r = ref ?: run { ref = altitudeM; return }
        if (altitudeM < r - hysteresisM) { total += r - altitudeM; ref = altitudeM }
        else if (altitudeM > r + hysteresisM) ref = altitudeM
    }

    companion object { const val HYSTERESIS_M = 5.0 }
}
