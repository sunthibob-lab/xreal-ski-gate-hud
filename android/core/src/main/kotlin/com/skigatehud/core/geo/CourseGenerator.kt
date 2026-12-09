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
        val terrainCheck: TerrainCheck = TerrainCheck(false),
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

    /**
     * Presets that set gate spacing and course width together. These are this app's planning
     * defaults (rough training values), not a federation rule book; every value can still be
     * changed by hand afterwards. [steepWarnDeg] only produces a warning: the app never judges
     * whether a slope is safe for anyone.
     */
    enum class Difficulty(val label: String, val spacingM: Double, val courseWidthM: Double, val steepWarnDeg: Double, val note: String) {
        EASY("Easy", 16.0, 5.0, 14.0, "wide spacing, small swing"),
        MEDIUM("Medium", 13.0, 7.0, 20.0, "moderate rhythm"),
        SLALOM("Slalom", 10.0, 8.0, 28.0, "tight, rhythmic turns"),
        GIANT_SLALOM("Giant slalom", 24.0, 12.0, 28.0, "long, round turns"),
    }

    /** Settings for [alongRoute]. Exactly one of [gateCount] / [spacingM] decides the gate count. */
    data class Settings(
        val gateCount: Int? = 12,
        val spacingM: Double? = null,
        /** Total swing: gates alternate [courseWidthM]/2 left and right of the course line. */
        val courseWidthM: Double = 8.0,
        val gateWidthM: Double = GeoGate.DEFAULT_WIDTH_M,
        /** Gate 1 blue instead of red. */
        val firstBlue: Boolean = false,
        /** Gate 1 on the right of the line (looking down the course) instead of the left. */
        val firstRight: Boolean = false,
        /** Use only the first [lengthM] metres of the course line (null = the whole line, start to finish). */
        val lengthM: Double? = null,
        /** Only used for the steepness warning (see [Difficulty]). */
        val difficulty: Difficulty? = null,
    )

    /**
     * Result of checking gates against mapped ski terrain (OpenStreetMap runs). [checked] is
     * false when no run data was available: then nothing is known either way.
     */
    data class TerrainCheck(val checked: Boolean, val pulledIn: List<Int> = emptyList(), val outside: List<Int> = emptyList()) {
        val ok get() = checked && outside.isEmpty()
        fun describe(): String = when {
            !checked -> "Ski-terrain check: not done (no run data; download runs first)"
            outside.isEmpty() && pulledIn.isEmpty() -> "Ski-terrain check: all gates on mapped runs"
            outside.isEmpty() -> "Ski-terrain check: all gates on mapped runs (${pulledIn.size} moved closer to the line to stay on a run)"
            else -> "Ski-terrain check: gate ${outside.joinToString(", ") { "${it + 1}" }} off mapped runs" +
                if (pulledIn.isNotEmpty()) " · ${pulledIn.size} moved closer to the line" else ""
        }
    }

    /**
     * Gates along a [route] (local metres, start first, e.g. from [SlopeRouter]): evenly spaced by
     * distance along the line, each offset sideways from the line's local direction, so the course
     * bends with the slope instead of cutting straight across it. Elevations from [terrain] only.
     */
    fun alongRoute(route: SlopeRouter.Route, projection: LocalProjection, settings: Settings, terrain: TerrainGround?,
                   name: String = "Generated course", onSkiTerrain: ((Enu) -> Boolean)? = null): Result {
        val pts = settings.lengthM?.let { Polyline.trimTo(route.points, it) } ?: route.points
        val len = if (pts === route.points) route.lengthM else Polyline.length(pts)
        val n = when {
            settings.spacingM != null -> countFor(len, settings.spacingM)
            else -> (settings.gateCount ?: 12).coerceIn(MIN_GATES, GeoCourse.MAX_GATES)
        }
        val spacing = len / (n + 1)
        val half = settings.courseWidthM.coerceIn(0.0, 40.0) / 2
        fun elev(e: Enu) = terrain?.elevationAt(e)
        val pulled = ArrayList<Int>(); val outside = ArrayList<Int>()
        val gates = (0 until n).map { i ->
            val (c, dir) = Polyline.at(pts, spacing * (i + 1))
            val left = if ((i % 2 == 0) != settings.firstRight) 1.0 else -1.0
            // Left of travel direction (de, dn) is (-dn, de).
            fun offset(h: Double) = Enu(c.east - dir.second * h * left, c.north + dir.first * h * left)
            var e = offset(half)
            if (onSkiTerrain != null && !onSkiTerrain(e)) {
                // Pull the gate towards the course line, in steps, until it is on a mapped run.
                val inside = (1..4).map { half * (1 - it / 4.0) }.map(::offset).firstOrNull(onSkiTerrain)
                if (inside != null) { e = inside; pulled += i } else outside += i
            }
            val red = (i % 2 == 0) != settings.firstBlue
            GeoGate(projection.toGeo(e).copy(altM = elev(e)), if (red) GateColor.RED else GateColor.BLUE, settings.gateWidthM)
        }
        val check = TerrainCheck(onSkiTerrain != null, pulled, outside)
        val startE = pts.first(); val finishE = pts.last()
        val se = elev(startE); val fe = elev(finishE)
        val drop = if (se != null && fe != null) se - fe else null
        val start = projection.toGeo(startE).copy(altM = se); val finish = projection.toGeo(finishE).copy(altM = fe)
        val warnings = buildList {
            if (len < 30) add(String.format(java.util.Locale.US, "Start and finish are only %.0f m apart.", len))
            if (spacing < 8) add(String.format(java.util.Locale.US, "Gates are only %.0f m apart: very tight for slalom.", spacing))
            if (spacing > 45) add(String.format(java.util.Locale.US, "Gates are %.0f m apart: more like super-G than slalom.", spacing))
            if (drop != null && drop < 0) add(String.format(java.util.Locale.US, "The finish is %.0f m higher than the start.", -drop))
            if (!route.followsTerrain) add(route.note)
            if (terrain == null) add("No terrain data: elevations unknown.")
            else if (gates.any { it.point.altM == null }) add("Some gates are outside the loaded terrain: their elevation is unknown.")
            if (half * 2 > spacing * 1.5) add("Course width is large for the gate spacing: very sharp turns.")
            settings.lengthM?.let { if (it > route.lengthM + 1) add(String.format(java.util.Locale.US, "Course line is only %.0f m long (asked for %.0f m).", route.lengthM, it)) }
            val steep = settings.difficulty?.let { d -> terrain?.let { t -> SlopeRouter.maxSlopeDeg(t, pts) }?.takeIf { it > d.steepWarnDeg } }
            if (steep != null) add(String.format(java.util.Locale.US, "Steepest part is about %.0f°, steep for the “%s” preset (terrain from lidar; snow not included).", steep, settings.difficulty!!.label))
            if (check.outside.isNotEmpty()) add(check.describe())
        }
        val course = GeoCourse(name, gates, start = start, finish = finish,
            route = pts.map { projection.toGeo(it).copy(altM = elev(it)) }, firstBlue = settings.firstBlue)
        return Result(course, start, finish, len, spacing, half * 2, drop, se, fe, warnings, check)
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
