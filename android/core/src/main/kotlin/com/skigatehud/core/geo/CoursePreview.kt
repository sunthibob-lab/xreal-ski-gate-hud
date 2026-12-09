package com.skigatehud.core.geo

import java.util.Locale
import kotlin.math.atan
import kotlin.math.abs

/**
 * Everything the course preview shows before saving: each gate's coordinates and elevation,
 * the distance and height difference from the previous gate (or the start), and totals.
 * Distances are horizontal map distances; elevations come from the stored gate altitudes
 * (lidar terrain), never from GPS altitude and never made up: unknown stays null.
 */
data class CoursePreview(
    val rows: List<Row>,
    val start: GeoPoint?,
    val finish: GeoPoint?,
    /** Start → gates → finish (or first → last gate without start/finish), metres. */
    val lengthM: Double,
    /** Average and range of the distance between consecutive gates, metres. */
    val spacingAvgM: Double?,
    val spacingMinM: Double?,
    val spacingMaxM: Double?,
    /** Highest minus lowest known point; start minus finish elevation (positive = downhill). */
    val dropM: Double?,
    val reliefM: Double?,
    /** Steepest gate-to-gate section, degrees, from the stored elevations. */
    val steepestDeg: Double?,
) {
    data class Row(
        val index: Int,
        val gate: GeoGate,
        /** From the previous gate (or the start for gate 1); null for gate 1 without a start. */
        val fromPrevM: Double?,
        /** Height change from the previous point, metres (negative = down); null if unknown. */
        val dropFromPrevM: Double?,
    )

    fun formatRow(r: Row): String = String.format(Locale.US, "%2d  %s  %.6f, %.6f  %s  %s  %s",
        r.index + 1, if (r.gate.color == com.skigatehud.core.GateColor.RED) "red " else "blue",
        r.gate.point.lat, r.gate.point.lon,
        r.gate.point.altM?.let { String.format(Locale.US, "%.1f m", it) } ?: "elev. ?",
        r.fromPrevM?.let { String.format(Locale.US, "+%.0f m", it) } ?: "",
        r.dropFromPrevM?.let { String.format(Locale.US, "%+.1f m", it) } ?: "")

    companion object {
        fun of(course: GeoCourse): CoursePreview {
            val g = course.gates
            val rows = g.mapIndexed { i, gate ->
                val prev = if (i == 0) course.start else g[i - 1].point
                Row(i, gate, prev?.let { Geo.distanceM(it, gate.point) },
                    if (prev?.altM != null && gate.point.altM != null) gate.point.altM - prev.altM else null)
            }
            val spacing = g.zipWithNext().map { (a, b) -> Geo.distanceM(a.point, b.point) }
            val pts = listOfNotNull(course.start) + g.map { it.point } + listOfNotNull(course.finish)
            val length = pts.zipWithNext().sumOf { (a, b) -> Geo.distanceM(a, b) }
            val alts = pts.mapNotNull { it.altM }
            val first = pts.firstOrNull()?.altM; val last = pts.lastOrNull()?.altM
            val steep = pts.zipWithNext().mapNotNull { (a, b) ->
                val d = Geo.distanceM(a, b)
                if (a.altM != null && b.altM != null && d > 1.0) Math.toDegrees(atan(abs(a.altM - b.altM) / d)) else null
            }.maxOrNull()
            return CoursePreview(rows, course.start, course.finish, length,
                spacing.takeIf { it.isNotEmpty() }?.average(), spacing.minOrNull(), spacing.maxOrNull(),
                if (first != null && last != null) first - last else null,
                if (alts.size >= 2) alts.max() - alts.min() else null, steep)
        }
    }
}
