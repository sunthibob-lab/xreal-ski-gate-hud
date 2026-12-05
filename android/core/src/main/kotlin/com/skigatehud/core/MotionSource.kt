package com.skigatehud.core

import kotlin.math.abs
import kotlin.math.min

/**
 * Supplies the skier's forward speed to a [RunSession].
 *
 * Version 1 only ships [SimulatedMotionSource]. The interface is the extension
 * point for real data later, e.g. a GPS speed source (android.location) or an
 * external sensor over Bluetooth. Implementations must not block.
 */
interface MotionSource {
    /** Current forward speed in metres per second. */
    val speedMps: Double

    /** Advance internal state by [dtSeconds]. [active] is false while paused/stopped. */
    fun step(dtSeconds: Double, active: Boolean)

    /** Return to the at-rest state. */
    fun reset()

    /** Short label shown on the HUD, e.g. "SIM". */
    val label: String
}

/**
 * Simulated skier speed. The user picks a target speed; the actual speed eases
 * towards it with limited acceleration so motion always looks smooth.
 */
class SimulatedMotionSource(
    targetKmh: Double,
    private val accelKmhPerS: Double = 12.0,
    private val brakeKmhPerS: Double = 25.0,
) : MotionSource {

    var targetKmh: Double = targetKmh
        private set
    var minKmh = 5.0
    var maxKmh = 120.0

    private var currentKmh = 0.0

    override val speedMps: Double get() = currentKmh / 3.6
    val speedKmh: Double get() = currentKmh
    override val label = "SIM"

    fun setTarget(kmh: Double) {
        targetKmh = kmh.coerceIn(minKmh, maxKmh)
    }

    fun adjustTarget(deltaKmh: Double) = setTarget(targetKmh + deltaKmh)

    override fun step(dtSeconds: Double, active: Boolean) {
        val goal = if (active) targetKmh else 0.0
        val diff = goal - currentKmh
        val rate = if (diff >= 0) accelKmhPerS else brakeKmhPerS
        val delta = min(abs(diff), rate * dtSeconds)
        currentKmh += if (diff >= 0) delta else -delta
    }

    override fun reset() {
        currentKmh = 0.0
    }
}
