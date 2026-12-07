package com.skigatehud.core.geo

import com.skigatehud.core.GateColor

/**
 * A gate by geographic coordinates, with where those coordinates came from ([source]):
 * surveyed at the physical gate, estimated on the map, or only planned.
 */
data class GeoGate(
    val point: GeoPoint,
    val color: GateColor,
    val widthM: Double = DEFAULT_WIDTH_M,
    val source: GateSource = GateSource.PLANNED,
    /** Present only for [GateSource.SURVEYED]. */
    val survey: GateSurvey? = null,
) {
    val status: GateStatus get() = when (source) {
        GateSource.SURVEYED -> if (survey?.verified == true) GateStatus.VERIFIED else GateStatus.SURVEYED_LOW_ACCURACY
        GateSource.MAP_ESTIMATE -> GateStatus.MAP_ESTIMATE
        GateSource.PLANNED -> GateStatus.PLANNED
    }

    /** Horizontal uncertainty of the stored position, metres; null when nobody measured it. */
    val uncertaintyM: Double? get() = if (source == GateSource.SURVEYED) survey?.uncertaintyM else null

    /** A physical gate (surveyed or estimated), as opposed to a plan. */
    val physical: Boolean get() = source != GateSource.PLANNED

    /** Short label for lists and markers, e.g. "Verified on site ±2.6 m". */
    fun describe(): String = status.label + (uncertaintyM?.let { String.format(java.util.Locale.US, " ±%.1f m", it) } ?: "")

    /** After a hand edit of the position: a surveyed gate becomes a map estimate (its survey no longer applies). */
    fun editedByHand(): GeoGate = if (source == GateSource.SURVEYED) copy(source = GateSource.MAP_ESTIMATE, survey = null) else this

    companion object { const val DEFAULT_WIDTH_M = 4.0 }
}

/**
 * A slalom course defined by WGS84 coordinates. Red and blue always alternate
 * in course order ([normalized] enforces it). Each gate faces the course
 * direction: its panel is perpendicular to the line from the previous gate to
 * the next one.
 */
data class GeoCourse(
    val name: String,
    val gates: List<GeoGate>,
    /** Ski hill / resort name, typed by the user. */
    val hill: String? = null,
    /** Hill steepness set by the user in the course editor (an estimate, not a measurement). */
    val slopeDeg: Double? = null,
    /** Start and finish chosen on the map (two-point course creation), or null. */
    val start: GeoPoint? = null,
    val finish: GeoPoint? = null,
    /** Course line the gates were generated along (start to finish), or empty. */
    val route: List<GeoPoint> = emptyList(),
    /** Colour order: gate 1 blue (true) or red (false, the default). */
    val firstBlue: Boolean = false,
) {

    /** Colour of gate [i] in this course's alternation. */
    fun colorAt(i: Int): GateColor = if ((i % 2 == 0) != firstBlue) GateColor.RED else GateColor.BLUE

    /** Same course with colours re-alternated (RED first unless [firstBlue]). */
    fun normalized(): GeoCourse = copy(gates = gates.mapIndexed { i, g -> g.copy(color = colorAt(i)) })

    /** Gate inserted at position [i] (0 = before gate 1); colours re-alternated. */
    fun withGateAt(i: Int, point: GeoPoint, widthM: Double = GeoGate.DEFAULT_WIDTH_M,
                   source: GateSource = GateSource.PLANNED, survey: GateSurvey? = null): GeoCourse =
        copy(gates = gates.toMutableList().apply { add(i.coerceIn(0, size), GeoGate(point, GateColor.RED, widthM, source, survey)) }).normalized()

    /** Gate [i] moved to [point] with a terrain elevation (or none). A surveyed gate becomes a map estimate. */
    fun movedGate(i: Int, point: GeoPoint, altM: Double?): GeoCourse =
        if (i in gates.indices) copy(gates = gates.mapIndexed { j, g -> if (j == i) g.editedByHand().copy(point = point.copy(altM = altM)) else g }) else this

    /** Gate [i] replaced by an on-site survey of the physical gate. */
    fun surveyedGate(i: Int, point: GeoPoint, survey: GateSurvey): GeoCourse =
        if (i in gates.indices) copy(gates = gates.mapIndexed { j, g -> if (j == i) g.copy(point = point, source = GateSource.SURVEYED, survey = survey) else g }) else this

    /** Gate [i] marked as a physical gate estimated on the map, or back to a plan. Surveys are kept only for SURVEYED. */
    fun withSource(i: Int, source: GateSource): GeoCourse =
        if (i in gates.indices && source != GateSource.SURVEYED) copy(gates = gates.mapIndexed { j, g -> if (j == i) g.copy(source = source, survey = null) else g }) else this

    /** How many gates have each status. */
    fun statusCounts(): Map<GateStatus, Int> = GateStatus.entries.associateWith { st -> gates.count { it.status == st } }

    fun withGate(point: GeoPoint, widthM: Double = GeoGate.DEFAULT_WIDTH_M,
                 source: GateSource = GateSource.PLANNED, survey: GateSurvey? = null): GeoCourse =
        copy(gates = gates + GeoGate(point, GateColor.RED, widthM, source, survey)).normalized()

    fun withoutLastGate(): GeoCourse = copy(gates = gates.dropLast(1))

    fun withoutGate(i: Int): GeoCourse = if (i in gates.indices) copy(gates = gates.filterIndexed { j, _ -> j != i }).normalized() else this

    /** Gate [i] moved to [point] (altitude dropped: an edited position has no measured altitude). */
    fun movedGate(i: Int, point: GeoPoint): GeoCourse =
        if (i in gates.indices) copy(gates = gates.mapIndexed { j, g -> if (j == i) g.editedByHand().copy(point = point.copy(altM = null)) else g }) else this

    /**
     * Whole course turned by [deg] (clockwise from above) around the first gate: changes the
     * course direction while keeping its shape. Altitudes are dropped (positions changed).
     */
    fun rotated(deg: Double): GeoCourse {
        if (gates.size < 2 || deg == 0.0) return this
        val p = LocalProjection(gates[0].point.copy(altM = null))
        val a = Math.toRadians(deg)
        return copy(gates = gates.mapIndexed { i, g ->
            if (i == 0) g else {
                val e = p.toLocal(g.point)
                val east = e.east * kotlin.math.cos(a) + e.north * kotlin.math.sin(a)
                val north = -e.east * kotlin.math.sin(a) + e.north * kotlin.math.cos(a)
                g.editedByHand().copy(point = p.toGeo(Enu(east, north)))
            }
        })
    }

    /** Overall course direction, first gate to last gate (degrees clockwise from north), or null. */
    val bearingDeg: Double? get() = if (gates.size >= 2) Geo.bearingDeg(gates.first().point, gates.last().point) else null

    /** Projection origin: the first gate (or [fallback] for an empty course). */
    fun projection(fallback: GeoPoint? = null): LocalProjection? =
        (gates.firstOrNull()?.point ?: fallback)?.let { LocalProjection(it.copy(altM = null)) }

    /** Course direction at gate [i], degrees clockwise from north (0 for a single gate). */
    fun directionDeg(i: Int): Double {
        val n = gates.size
        if (n < 2) return 0.0
        if (n == 2) return Geo.bearingDeg(gates[0].point, gates[1].point)
        // Gate i-1 and i+1 sit on the same side of the zig-zag, so their line is the fall line.
        // At the ends, use the nearest such pair.
        val a = (i - 1).coerceIn(0, n - 3)
        return Geo.bearingDeg(gates[a].point, gates[a + 2].point)
    }

    /** Sum of straight lines gate to gate, metres. */
    val lengthM: Double get() = gates.zipWithNext().sumOf { (a, b) -> Geo.distanceM(a.point, b.point) }

    companion object {
        const val MAX_GATES = 99

        /**
         * Lay out a giant-slalom-style course from a start point: gates every
         * [spacingM] metres along [bearingDeg], alternating [offsetM] left and right
         * of the fall line, RED first.
         */
        fun generate(
            name: String, start: GeoPoint, bearingDeg: Double, gateCount: Int,
            spacingM: Double, offsetM: Double, widthM: Double = GeoGate.DEFAULT_WIDTH_M,
        ): GeoCourse {
            require(gateCount in 1..MAX_GATES) { "gateCount must be 1..$MAX_GATES" }
            require(spacingM in 3.0..200.0) { "spacing must be 3..200 m" }
            require(offsetM in 0.0..50.0) { "offset must be 0..50 m" }
            require(widthM in 1.0..20.0) { "width must be 1..20 m" }
            val gates = (0 until gateCount).map { i ->
                val along = Geo.destination(start.copy(altM = null), bearingDeg, spacingM * (i + 1))
                val side = if (i % 2 == 0) -1.0 else 1.0 // RED left, BLUE right of the fall line
                val p = if (offsetM > 0) Geo.destination(along, bearingDeg + 90.0 * side, offsetM) else along
                GeoGate(p, if (i % 2 == 0) GateColor.RED else GateColor.BLUE, widthM)
            }
            return GeoCourse(name, gates)
        }
    }
}

/**
 * Averages stationary fixes to place a gate at the user's position. GPS is
 * only metres-accurate, so the result carries the averaged accuracy and is
 * rejected when it is poor.
 */
class PositionAverager(private val maxAccuracyM: Double = 10.0) {
    private val lats = ArrayList<Double>(); private val lons = ArrayList<Double>()
    private val accs = ArrayList<Double>()

    val count: Int get() = lats.size

    fun reset() { lats.clear(); lons.clear(); accs.clear() }

    /** Adds a fix; returns false if it was rejected for poor accuracy. */
    fun add(lat: Double, lon: Double, accuracyM: Double?): Boolean {
        if (accuracyM == null || accuracyM > maxAccuracyM) return false
        lats += lat; lons += lon; accs += accuracyM
        return true
    }

    /** Mean position and mean accuracy, or null when there are too few samples. */
    fun result(minSamples: Int = 5): Pair<GeoPoint, Double>? {
        if (lats.size < minSamples) return null
        return GeoPoint(lats.average(), lons.average()) to accs.average()
    }
}
