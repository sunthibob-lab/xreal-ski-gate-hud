package com.skigatehud.core

import kotlin.math.roundToInt

/** String formatting shared by every HUD front-end. */
object HudFormat {
    fun speed(kmh: Double): String = kmh.roundToInt().toString()

    /** m:ss.t (tenths), e.g. 1:07.4 */
    fun time(seconds: Double): String {
        val tenths = (seconds * 10).toLong().coerceAtLeast(0)
        val m = tenths / 600
        val s = (tenths / 10) % 60
        val t = tenths % 10
        return "%d:%02d.%d".format(m, s, t)
    }

    fun gates(passed: Int, total: Int) = "$passed/$total"

    fun gateColor(color: GateColor?): String = when (color) {
        GateColor.RED -> "RED"
        GateColor.BLUE -> "BLUE"
        GateColor.FINISH, null -> "FINISH"
    }
}
