package com.skigatehud.core

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * The simulated "hit" every gate plays as it crosses the hit line ([TreadmillCourse.HIT_ZONE_M]
 * in front of the eye): a flash in the gate's own colour and the inside pole knocking back on its
 * hinge (30–70°, different for each gate), then springing upright, while the panel flutters. Nothing is detected: the app cannot see you, so every gate does
 * this at its time.
 */
object GateHit {
    /** Range of the first-swing peak, degrees; each gate gets its own value in it ([peakDegFor]). */
    const val MIN_PEAK_DEG = 30.0
    const val MAX_PEAK_DEG = 70.0
    /** Period of the spring-back wobble, seconds. */
    const val WOBBLE_PERIOD_S = 0.42
    /** Decay time of the wobble, seconds. */
    const val WOBBLE_DECAY_S = 0.22
    /** Flash length, seconds. */
    const val FLASH_S = 0.4
    /** How much brighter than normal a gate is at the start of the flash. */
    const val FLASH_BOOST = 0.6f
    /** How much the pole tips outward (sideways) for each unit it tips away from you. */
    const val OUTWARD_SHARE = 0.45
    /** Panel flutter: how far its middle moves up/down at first (m), its period and decay (s). */
    const val FLUTTER_M = 0.09
    const val FLUTTER_PERIOD_S = 0.15
    const val FLUTTER_DECAY_S = 0.3

    /** Peak of exp(−t/decay)·sin(2πt/period), so a swing can be scaled to a chosen peak angle. */
    private val SWING_PEAK: Double = (1..2000).maxOf { k ->
        val t = k / 10_000.0
        exp(-t / WOBBLE_DECAY_S) * sin(2 * PI * t / WOBBLE_PERIOD_S)
    }

    /**
     * The knock strength of gate [index]: 30–70°, fixed per gate (the same set always looks the
     * same) but different from gate to gate. A fixed pattern, not something measured.
     */
    fun peakDegFor(index: Int): Double {
        var h = index.toLong() * 0x9E3779B97F4A7C15uL.toLong() + 0x632BE59BD9B4E019L
        h = (h xor (h ushr 31)) * 0x94D049BB133111EBuL.toLong()
        h = h xor (h ushr 29)
        val u = ((h ushr 11).toDouble() / (1L shl 53).toDouble())
        return MIN_PEAK_DEG + (MAX_PEAK_DEG - MIN_PEAK_DEG) * u
    }

    /** Pole angle from upright at [t] seconds after the hit (0 before it and once settled). */
    fun knockAngleDeg(t: Double, peakDeg: Double = 50.0): Double {
        if (t < 0 || t > 1.5) return 0.0
        return peakDeg / SWING_PEAK * exp(-t / WOBBLE_DECAY_S) * sin(2 * PI * t / WOBBLE_PERIOD_S)
    }

    /** Flash strength 0..1 at [t] seconds after the hit: instant on, held briefly, smooth fade. */
    fun flash(t: Double): Float {
        if (t < 0 || t >= FLASH_S) return 0f
        if (t < 0.06) return 1f
        val k = 1 - (t - 0.06) / (FLASH_S - 0.06)
        return (k * k * (3 - 2 * k)).toFloat()
    }

    /** Vertical offset of the panel's middle at [t] seconds after the hit, metres. */
    fun flutterM(t: Double): Double {
        if (t < 0 || t > 1.5) return 0.0
        return FLUTTER_M * exp(-t / FLUTTER_DECAY_S) * sin(2 * PI * t / FLUTTER_PERIOD_S)
    }

    /** The gate's colour lightened towards a glowing tint of itself by [flash]; the hue stays. */
    fun flashColor(c: GateColor, flash: Float): FloatArray {
        val base = SceneStyle.colorOf(c)
        val glow = when (c) {
            GateColor.RED -> floatArrayOf(1.0f, 0.36f, 0.30f)
            GateColor.BLUE -> floatArrayOf(0.30f, 0.66f, 1.0f)
            GateColor.FINISH -> floatArrayOf(1f, 1f, 1f)
        }
        return FloatArray(3) { base[it] + (glow[it] - base[it]) * flash }
    }
}
