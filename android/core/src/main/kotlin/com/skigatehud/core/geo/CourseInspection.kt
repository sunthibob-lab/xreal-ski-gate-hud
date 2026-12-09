package com.skigatehud.core.geo

import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Camera presets and gate checks for inspecting a whole course in 3D on the phone (desk use).
 * Cameras are orbit parameters for [GeoCameras.orbit]: [Orbit.yawDeg] is the compass direction
 * the camera looks, [Orbit.pitchDeg] degrees down from horizontal.
 */
object CourseInspection {

    enum class View(val label: String) {
        OVERVIEW("Overview"),
        FROM_START("From the start"),
        FROM_FINISH("From the finish (looking up)"),
        SIDE("Side view"),
        GATE("Gate close-up"),
    }

    data class Orbit(val center: Enu, val distanceM: Double, val yawDeg: Double, val pitchDeg: Double)

    private fun bearing(a: Enu, b: Enu) = (Math.toDegrees(atan2(b.east - a.east, b.north - a.north)) + 360) % 360

    /**
     * Camera for [view] of a course whose gates are [gates] (local metres, in order), with optional
     * [start] and [finish]. For [View.GATE], [gateIndex] picks the gate: the camera stands uphill of
     * it, looking down the course through it.
     */
    fun camera(view: View, gates: List<Enu>, start: Enu?, finish: Enu?, gateIndex: Int = 0): Orbit? {
        val pts = listOfNotNull(start) + gates + listOfNotNull(finish)
        if (pts.isEmpty()) return null
        val first = pts.first(); val last = pts.last()
        val down = if (pts.size >= 2) bearing(first, last) else 0.0
        val center = GeoCameras.center(pts)
        val fit = GeoCameras.fitDistance(pts, center).coerceIn(60.0, 1400.0)
        return when (view) {
            View.OVERVIEW -> Orbit(center, fit * 1.1, down + 90, 40.0)
            View.SIDE -> Orbit(center, fit * 1.05, down + 90, 12.0)
            View.FROM_START -> Orbit(center, fit * 0.9, down, 22.0)
            View.FROM_FINISH -> Orbit(center, fit * 0.9, (down + 180) % 360, 14.0)
            View.GATE -> {
                if (gates.isEmpty()) return null
                val i = gateIndex.coerceIn(0, gates.size - 1)
                val g = gates[i]
                val next = gates.getOrNull(i + 1) ?: finish
                val prev = gates.getOrNull(i - 1) ?: start
                val dir = when {
                    next != null -> bearing(g, next)
                    prev != null -> bearing(prev, g)
                    else -> down
                }
                Orbit(g, 28.0, dir, 24.0)
            }
        }
    }

    /** Indices of gates for which [onRun] is false (outside the mapped ski runs). */
    fun offRun(gates: List<Enu>, onRun: (Enu) -> Boolean): List<Int> = gates.indices.filter { !onRun(gates[it]) }

    /** One line per gate for the inspection list. */
    data class GateLine(val index: Int, val isRed: Boolean, val elevationM: Double?, val fromPrevM: Double?, val dropFromPrevM: Double?, val offRun: Boolean?) {
        fun format(): String = buildString {
            append(String.format(java.util.Locale.US, "%2d %s", index + 1, if (isRed) "red " else "blue"))
            append(elevationM?.let { String.format(java.util.Locale.US, "  %6.1f m", it) } ?: "  elev. ?")
            fromPrevM?.let { append(String.format(java.util.Locale.US, "  %5.1f m", it)) }
            dropFromPrevM?.let { append(String.format(java.util.Locale.US, "  %+5.1f m", -it)) }
            when (offRun) { true -> append("  ⚠ OFF RUN"); false -> append("  on run"); null -> {} }
        }
    }

    fun lines(course: GeoCourse, local: List<Enu>, offRun: Set<Int>?): List<GateLine> = course.gates.mapIndexed { i, g ->
        val prev = local.getOrNull(i - 1)
        val pAlt = course.gates.getOrNull(i - 1)?.point?.altM
        GateLine(i, g.color == com.skigatehud.core.GateColor.RED, g.point.altM,
            prev?.let { hypot(local[i].east - it.east, local[i].north - it.north) },
            if (pAlt != null && g.point.altM != null) pAlt - g.point.altM else null,
            offRun?.let { i in it })
    }
}
