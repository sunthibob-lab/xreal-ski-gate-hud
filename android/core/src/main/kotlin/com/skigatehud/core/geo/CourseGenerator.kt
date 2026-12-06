package com.skigatehud.core.geo

import com.skigatehud.core.GateColor
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Generates a slalom course between a chosen start and finish: gates evenly spaced along the
 * straight line from start to finish, alternating red / blue and swinging left and right of
 * that line. Elevations come from terrain data when it is loaded, never from guesses.
 *
 * Gate count and spacing depend on each other (the line has a fixed length), so the user sets
 * one and the other follows: [byCount] or [bySpacing].
 */
object CourseGenerator {
    const val MIN_SPACING_M = 6.0
    const val MAX_SPACING_M = 60.0
    const val MIN_GATES = 2

    data class Result(
        val course: GeoCourse,
        val start: GeoPoint,
        val finish: GeoPoint,
        /** Straight-line (map) distance from start to finish, metres. */
        val lineLengthM: Double,
        /** Distance between gates along the line, metres. */
        val spacingM: Double,
        /** Total lateral swing: red gates [courseWidthM]/2 left, blue [courseWidthM]/2 right. */
        val courseWidthM: Double,
        /** Start elevation minus finish elevation from terrain data, or null without terrain. */
        val dropM: Double?,
        val startElevationM: Double?,
        val finishElevationM: Double?,
        /** Plain-language problems the user should know about (empty = fine). */
        val warnings: List<String>,
    )

    /** [gateCount] gates; spacing = line length ÷ (gates + 1), so gate 1 is one spacing below the start. */
    fun byCount(start: GeoPoint, finish: GeoPoint, gateCount: Int, courseWidthM: Double, terrain: TerrainGround? = null,
                name: String = "Generated course", gateWidthM: Double = GeoGate.DEFAULT_WIDTH_M): Result {
        val len = Geo.distanceM(start, finish)
        val n = gateCount.coerceIn(MIN_GATES, GeoCourse.MAX_GATES)
        return build(start, finish, n, len / (n + 1), courseWidthM, terrain, name, gateWidthM)
    }

    /** As many gates as fit at [spacingM] between start and finish. */
    fun bySpacing(start: GeoPoint, finish: GeoPoint, spacingM: Double, courseWidthM: Double, terrain: TerrainGround? = null,
                  name: String = "Generated course", gateWidthM: Double = GeoGate.DEFAULT_WIDTH_M): Result {
        val len = Geo.distanceM(start, finish)
        val s = spacingM.coerceIn(MIN_SPACING_M, MAX_SPACING_M)
        val n = (floor(len / s).toInt() - 1).coerceIn(MIN_GATES, GeoCourse.MAX_GATES)
        return build(start, finish, n, len / (n + 1), courseWidthM, terrain, name, gateWidthM)
    }

    private fun build(start: GeoPoint, finish: GeoPoint, n: Int, spacing: Double, width: Double, terrain: TerrainGround?,
                      name: String, gateWidthM: Double): Result {
        val len = Geo.distanceM(start, finish)
        val bearing = Geo.bearingDeg(start, finish)
        val half = width.coerceIn(0.0, 40.0) / 2
        val gates = (0 until n).map { i ->
            val along = Geo.destination(start.copy(altM = null), bearing, spacing * (i + 1))
            val side = if (i % 2 == 0) -1.0 else 1.0 // RED left, BLUE right, looking downhill
            val p = if (half > 0) Geo.destination(along, bearing + 90.0 * side, half) else along
            // Elevation only from terrain data; without it the gate has no altitude.
            val alt = terrain?.let { t -> t.elevationAt(t.projection.toLocal(p)) }
            GeoGate(p.copy(altM = alt), if (i % 2 == 0) GateColor.RED else GateColor.BLUE, gateWidthM)
        }
        val se = terrain?.let { it.elevationAt(it.projection.toLocal(start)) }
        val fe = terrain?.let { it.elevationAt(it.projection.toLocal(finish)) }
        val drop = if (se != null && fe != null) se - fe else null
        val warnings = buildList {
            if (len < 30) add(String.format(java.util.Locale.US, "Start and finish are only %.0f m apart.", len))
            if (spacing < 8) add(String.format(java.util.Locale.US, "Gates are only %.0f m apart: very tight for slalom.", spacing))
            if (spacing > 45) add(String.format(java.util.Locale.US, "Gates are %.0f m apart: more like super-G than slalom.", spacing))
            if (drop != null && drop < 0) add(String.format(java.util.Locale.US, "The finish is %.0f m higher than the start.", -drop))
            if (terrain == null) add("No terrain data: elevations unknown.")
            else if (gates.any { it.point.altM == null }) add("Some gates are outside the loaded terrain: their elevation is unknown.")
            if (half * 2 > spacing * 1.5) add("Course width is large for the gate spacing: very sharp turns.")
        }
        return Result(GeoCourse(name, gates), start, finish, len, spacing, half * 2, drop, se, fe, warnings)
    }

    /** Gate count the [bySpacing] rule would give, for live display next to the spacing control. */
    fun countFor(lengthM: Double, spacingM: Double): Int = (floor(lengthM / spacingM.coerceIn(MIN_SPACING_M, MAX_SPACING_M)).toInt() - 1)
        .coerceIn(MIN_GATES, GeoCourse.MAX_GATES)

    /** Spacing the [byCount] rule would give. */
    fun spacingFor(lengthM: Double, gateCount: Int): Double = lengthM / (gateCount.coerceIn(MIN_GATES, GeoCourse.MAX_GATES) + 1)

    /** Rounded for labels. */
    fun describe(r: Result): String = buildString {
        append("${r.course.gates.size} gates · ${r.spacingM.roundToInt()} m apart · ${r.courseWidthM.roundToInt()} m wide · ${r.lineLengthM.roundToInt()} m long")
        r.dropM?.let { append(" · drop ${it.roundToInt()} m") }
    }
}
