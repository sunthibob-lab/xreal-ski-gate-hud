package com.skigatehud.core.indoor

import com.skigatehud.core.geo.Geo
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.GeoGate
import com.skigatehud.core.geo.GeoPoint
import com.skigatehud.core.geo.HillModel
import com.skigatehud.core.geo.LocalProjection
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A **virtual** gate course for visualising indoor training: red and blue gates on an imaginary
 * slope of a chosen pitch. It is a picture to plan and review with, not a facility setup: a
 * revolving slope is a short moving surface and cannot reproduce a course, and nothing here
 * says how the real slope is set.
 *
 * The course is stored like any other [GeoCourse], placed at a fixed made-up origin ([ORIGIN])
 * and marked with [TAG] in its `hill` field, so it is never mistaken for a course on a real hill
 * and never gets real terrain.
 */
object IndoorCourse {
    /** Made-up origin (0° N, 0° E): virtual courses have no real location. */
    val ORIGIN = GeoPoint(0.0, 0.0)
    /** Course direction on the imaginary slope (degrees from north): straight "down" the screen. */
    const val BEARING_DEG = 180.0
    const val TAG = "Indoor visualization (virtual, not a facility setup)"

    const val MIN_GATES = 2; const val MAX_GATES = 40
    const val MIN_SPACING_M = 4.0; const val MAX_SPACING_M = 30.0
    const val MIN_WIDTH_M = 0.0; const val MAX_WIDTH_M = 12.0
    const val MIN_PITCH_DEG = 0.0; const val MAX_PITCH_DEG = 30.0
    const val MIN_GATE_WIDTH_M = 2.0; const val MAX_GATE_WIDTH_M = 6.0

    data class Spec(
        val name: String = "Indoor course",
        val gateCount: Int = 10,
        /** Distance between gates along the fall line. */
        val spacingM: Double = 9.0,
        /** Side-to-side distance between the red and the blue gate line. */
        val courseWidthM: Double = 4.0,
        /** Pitch of the imaginary slope the course is drawn on. */
        val pitchDeg: Double = 14.0,
        val firstBlue: Boolean = false,
        /** Width of one gate panel (pole to pole). */
        val gateWidthM: Double = 4.0,
    ) {
        fun clamped() = copy(
            gateCount = gateCount.coerceIn(MIN_GATES, MAX_GATES),
            spacingM = spacingM.coerceIn(MIN_SPACING_M, MAX_SPACING_M),
            courseWidthM = courseWidthM.coerceIn(MIN_WIDTH_M, MAX_WIDTH_M),
            pitchDeg = pitchDeg.coerceIn(MIN_PITCH_DEG, MAX_PITCH_DEG),
            gateWidthM = gateWidthM.coerceIn(MIN_GATE_WIDTH_M, MAX_GATE_WIDTH_M),
            name = name.trim().ifEmpty { "Indoor course" },
        )

        /** Course length along the fall line, start to finish. */
        val lengthM get() = spacingM * (gateCount + 1)
    }

    fun build(spec: Spec): GeoCourse {
        val s = spec.clamped()
        val c = GeoCourse.generate(s.name, ORIGIN, BEARING_DEG, s.gateCount, s.spacingM, s.courseWidthM / 2, s.gateWidthM)
        val finish = Geo.destination(ORIGIN, BEARING_DEG, s.lengthM)
        return c.copy(hill = TAG, slopeDeg = s.pitchDeg, firstBlue = s.firstBlue, start = ORIGIN, finish = finish).normalized()
    }

    fun isVirtual(c: GeoCourse?): Boolean = c?.hill == TAG

    /** The settings that describe [c] (recovered from its gates), or null for a course that isn't virtual. */
    fun specOf(c: GeoCourse): Spec? {
        if (!isVirtual(c) || c.gates.isEmpty()) return null
        val p = LocalProjection(ORIGIN)
        val pts = c.gates.map { p.toLocal(it.point) }
        val spacing = if (pts.size >= 2) abs(pts.last().north - pts.first().north) / (pts.size - 1) else abs(pts[0].north)
        val width = pts.map { abs(it.east) }.average() * 2
        return Spec(c.name, c.gates.size, round1(spacing), round1(width), c.slopeDeg ?: 0.0, c.firstBlue,
            c.gates.first().widthM).clamped()
    }

    /** The imaginary slope the course is drawn on. */
    fun ground(c: GeoCourse): HillModel = HillModel.slope(c.slopeDeg ?: 0.0, BEARING_DEG)

    /** One line for lists: "10 gates · 9 m apart · 4 m wide · 14° · red first". */
    fun describe(c: GeoCourse): String {
        val s = specOf(c) ?: return "${c.gates.size} gates"
        return "${s.gateCount} gates · ${fmt(s.spacingM)} m apart · ${fmt(s.courseWidthM)} m wide · ${s.pitchDeg.roundToInt()}° · " +
            (if (s.firstBlue) "blue" else "red") + " first"
    }

    /** Plain-words notes on the layout; never about the real slope. */
    fun notes(spec: Spec): List<String> = buildList {
        val s = spec.clamped()
        if (s.spacingM < 6) add("Very tight spacing: a quick rhythm.")
        if (s.courseWidthM > s.spacingM * 1.2) add("Wide offset for the spacing: very round, sharp turns.")
        if (s.courseWidthM < 1.0) add("Almost no offset: gates nearly in a straight line.")
    }

    private fun round1(v: Double) = (v * 10).roundToInt() / 10.0
    private fun fmt(v: Double) = if (abs(v - v.roundToInt()) < 0.05) v.roundToInt().toString() else String.format(java.util.Locale.US, "%.1f", v)

    /** Gate panel width default for new virtual courses. */
    val DEFAULT_GATE_WIDTH_M = GeoGate.DEFAULT_WIDTH_M
}
