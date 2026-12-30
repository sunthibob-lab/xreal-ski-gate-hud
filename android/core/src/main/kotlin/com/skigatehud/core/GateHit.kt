package com.skigatehud.core

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * The simulated "hit" every gate plays as it crosses the hit line ([TreadmillCourse.HIT_ZONE_M]
 * in front of the eye): a flash in the gate's own colour and the inside pole knocking back on its
 * hinge, then springing upright. Nothing is detected: the app cannot see you, so every gate does
 * this at its time.
 */
object GateHit {
    /** Amplitude before damping, degrees; the first swing peaks near 50° after about 0.1 s. */
    const val KNOCK_DEG = 80.0
    /** Period of the spring-back wobble, seconds. */
    const val WOBBLE_PERIOD_S = 0.42
    /** Decay time of the wobble, seconds. */
    const val WOBBLE_DECAY_S = 0.22
    /** Flash length, seconds. */
    const val FLASH_S = 0.25
    /** How much the pole tips outward (sideways) for each unit it tips away from you. */
    const val OUTWARD_SHARE = 0.45

    /** Pole angle from upright at [t] seconds after the hit (0 before it and once settled). */
    fun knockAngleDeg(t: Double): Double {
        if (t < 0 || t > 1.5) return 0.0
        return KNOCK_DEG * exp(-t / WOBBLE_DECAY_S) * sin(2 * PI * t / WOBBLE_PERIOD_S)
    }

    /** Flash strength 0..1 at [t] seconds after the hit: instant on, smooth fade. */
    fun flash(t: Double): Float {
        if (t < 0 || t >= FLASH_S) return 0f
        val k = 1 - t / FLASH_S
        return (k * k).toFloat()
    }

    /** The gate's colour lightened towards a glowing tint of itself by [flash]. */
    fun flashColor(c: GateColor, flash: Float): FloatArray {
        val base = SceneStyle.colorOf(c)
        val glow = when (c) {
            GateColor.RED -> floatArrayOf(1.0f, 0.62f, 0.55f)
            GateColor.BLUE -> floatArrayOf(0.62f, 0.85f, 1.0f)
            GateColor.FINISH -> floatArrayOf(1f, 1f, 1f)
        }
        return FloatArray(3) { base[it] + (glow[it] - base[it]) * flash }
    }
}
