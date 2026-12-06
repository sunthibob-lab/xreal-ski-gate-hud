package com.skigatehud.core.gps

import com.skigatehud.core.geo.Geo
import kotlin.math.max

enum class SpeedSource { DOPPLER, POSITIONS, NONE }

data class SpeedEstimate(val mps: Double?, val source: SpeedSource) {
    val kmh: Double? get() = mps?.let { it * 3.6 }

    companion object { val NONE = SpeedEstimate(null, SpeedSource.NONE) }
}

/** True when a fix is good enough to feed speed and distance (see [GpsQuality]). */
fun GpsFix.isUsable(): Boolean =
    source != FixSource.NETWORK && accuracyM != null && accuracyM <= GpsQuality.USABLE_M

/**
 * Real speed from GPS only, never simulated.
 * 1. Doppler speed from the receiver (Location.getSpeed) when reported and its
 *    accuracy is acceptable. This is the most accurate source.
 * 2. Otherwise distance / time between usable fixes at least [MIN_WINDOW_S] apart.
 * 3. Otherwise unknown (null): the UI shows "--".
 */
class SpeedEstimator {
    private val window = ArrayDeque<GpsFix>()

    fun reset() = window.clear()

    fun update(fix: GpsFix): SpeedEstimate {
        if (!fix.isUsable()) return SpeedEstimate.NONE
        window.addLast(fix)
        while (window.size > 1 && (fix.elapsedNanos - window.first().elapsedNanos) / 1e9 > MAX_WINDOW_S) window.removeFirst()

        val doppler = fix.speedMps
        if (doppler != null && doppler >= 0 && (fix.speedAccuracyMps == null || fix.speedAccuracyMps <= MAX_SPEED_ACCURACY_MPS)) {
            return SpeedEstimate(doppler.coerceAtMost(MAX_PLAUSIBLE_MPS), SpeedSource.DOPPLER)
        }
        val first = window.first()
        val dt = (fix.elapsedNanos - first.elapsedNanos) / 1e9
        if (dt < MIN_WINDOW_S) return SpeedEstimate.NONE
        val v = Geo.distanceM(first.point, fix.point) / dt
        return if (v > MAX_PLAUSIBLE_MPS) SpeedEstimate.NONE else SpeedEstimate(v, SpeedSource.POSITIONS)
    }

    companion object {
        const val MIN_WINDOW_S = 2.0
        const val MAX_WINDOW_S = 4.0
        const val MAX_SPEED_ACCURACY_MPS = 2.0
        /** 200 km/h: anything faster is treated as a GPS glitch. */
        const val MAX_PLAUSIBLE_MPS = 200 / 3.6
    }
}

/**
 * Accumulates travelled distance from usable fixes while rejecting GPS jitter.
 * With Doppler speed: distance is added only while moving (>= [MOVING_MPS]).
 * Without it: the position must move more than twice the reported accuracy
 * before the distance is added. A new segment (after a pause) does not bridge the gap.
 */
class DistanceAccumulator {
    var distanceM = 0.0
        private set
    var movingSeconds = 0.0
        private set
    private var anchor: GpsFix? = null
    private var lastUsable: GpsFix? = null

    fun reset() { distanceM = 0.0; movingSeconds = 0.0; anchor = null; lastUsable = null }

    /** Call when a pause ends: the next fix starts a new segment. */
    fun breakSegment() { anchor = null; lastUsable = null }

    fun add(fix: GpsFix, speed: SpeedEstimate) {
        if (!fix.isUsable()) return
        val moving = (speed.mps ?: 0.0) >= MOVING_MPS
        lastUsable?.let { prev ->
            val dt = (fix.elapsedNanos - prev.elapsedNanos) / 1e9
            if (moving && dt in 0.0..MAX_GAP_S) movingSeconds += dt
        }
        lastUsable = fix
        val a = anchor
        if (a == null) { anchor = fix; return }
        val d = Geo.distanceM(a.point, fix.point)
        val add = if (speed.source == SpeedSource.DOPPLER) {
            // Doppler speed is far less noisy than position: trust it to tell stationary from moving.
            moving
        } else {
            // Positions only: require a move clearly larger than the combined error.
            d > 2 * max(MIN_STEP_M, max(a.accuracyM ?: 0.0, fix.accuracyM ?: 0.0))
        }
        if (add) {
            distanceM += d
            anchor = fix
        } else if (speed.source == SpeedSource.DOPPLER) {
            anchor = fix // standing still: follow the jitter without counting it
        }
    }

    companion object {
        /** ~3.6 km/h: below this the skier counts as stationary. */
        const val MOVING_MPS = 1.0
        const val MIN_STEP_M = 3.0
        const val MAX_GAP_S = 5.0
    }
}
