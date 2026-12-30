package com.skigatehud.core

import java.util.Locale

/** String formatting shared by every HUD front-end. */
object HudFormat {
    /** Shown along the bottom of every treadmill view. */
    const val BANNER = "TREADMILL · NO TRACKING · GATES ARE NOT JUDGED"

    /** m:ss.t (tenths), e.g. 1:07.4 */
    fun time(seconds: Double): String {
        val tenths = (seconds * 10).toLong().coerceAtLeast(0)
        val m = tenths / 600
        val s = (tenths / 10) % 60
        val t = tenths % 10
        return "%d:%02d.%d".format(m, s, t)
    }

    fun gates(passed: Int, total: Int) = "$passed/$total"

    /** Seconds between gates, e.g. "1.2 s". */
    fun interval(seconds: Double) = String.format(Locale.US, "%.1f s", seconds)

    /** Whole seconds left in the count-in, rounded up ("3", "2", "1"). */
    fun countdown(seconds: Double) = kotlin.math.ceil(seconds).toInt().coerceAtLeast(0).toString()

    fun gateColor(color: GateColor?): String = when (color) {
        GateColor.RED -> "RED"
        GateColor.BLUE -> "BLUE"
        GateColor.FINISH, null -> "FINISH"
    }

    /** "RED · LEFT", "BLUE · RIGHT", or "FINISH". */
    fun nextGate(s: TreadmillSnapshot): String = s.nextSide?.let { "${gateColor(s.nextGate?.color)} · $it" } ?: "FINISH"
}
