package com.skigatehud.core.geo

/**
 * Buck Hill's named runs, parks and lifts, checked against the resort's own trail maps.
 *
 * Sources (see docs/BUCK_HILL_TRAILS.md for the full comparison):
 *  - **Official Responsibility Code page** (buckhill.com/your-responsibility-code): green, blue and
 *    black trail lists, identical to the 2025–26 map.
 *  - **Official 2025–26** trail map and status table, buckhill.com/skiing-snowboarding/winter-trail-map
 *    (map image W2526-Buck-Hill-Trail-Map-FOR-WEB.jpg): names, numbers and difficulty symbols.
 *  - **Official 2022** trail map (Buck-Hill-Trail-Map-2022-5x4-1.jpg on buckhill.com).
 *  - **OpenStreetMap** (© OpenStreetMap contributors, ODbL): the geometry. Runs were mapped in
 *    2019–2023 by volunteers. Their names and lift names match the 2022 official map, and their
 *    south-to-north order matches the official numbering on both maps.
 *
 * Rules: a run is drawn only where OSM has geometry for it. An official name without OSM
 * geometry is listed but never drawn. An OSM run that the current official map doesn't show is
 * drawn with that warning. An unnamed OSM run stays unnamed.
 */
object BuckHillTrails {

    /** Trail-map difficulty, as the resort draws it. */
    enum class Rating(val label: String, val symbol: String) {
        GREEN("Beginner", "●"), BLUE("Intermediate", "■"), BLACK("Expert", "◆"), PARK("Freestyle terrain", "▰"), UNRATED("Not rated", "○")
    }

    enum class Status(val label: String) {
        /** On the 2025–26 official map; geometry from OSM in the matching place. */
        VERIFIED("Name and difficulty from the official 2025–26 trail map · line from OpenStreetMap"),
        /** In OSM and on the 2022 official map, but not on the 2025–26 map. */
        NOT_ON_CURRENT_MAP("Not on the official 2025–26 trail map (was on the 2022 map) · line from OpenStreetMap"),
        /** A run line in OSM without a name. */
        UNNAMED("Unnamed in OpenStreetMap: no name is guessed"),
        /** On the official map, but nobody has mapped its line: listed, not drawn. */
        NO_GEOMETRY("On the official 2025–26 map, but its line is not mapped in OpenStreetMap: not drawn"),
    }

    data class Trail(
        val name: String,
        /** Number on the official 2025–26 map, or null. */
        val number2526: Int?,
        val rating: Rating,
        val status: Status,
        /** OSM way ids ("way/123") whose lines make up this run. Empty for [Status.NO_GEOMETRY]. */
        val osmIds: List<String>,
        /** Where the sources disagree, in plain words. */
        val notes: List<String> = emptyList(),
        val isPark: Boolean = false,
    ) {
        val drawn get() = osmIds.isNotEmpty()
    }

    data class Lift(
        /** Official 2025–26 name. */
        val name: String,
        val number2526: Int,
        /** OSM ways and the name they carry in OSM (the 2022 official name). */
        val osmIds: List<String>,
        val osmName: String,
        val notes: List<String> = emptyList(),
    )

    val TRAILS: List<Trail> = listOf(
        Trail("The Knob", 1, Rating.BLUE, Status.VERIFIED, listOf("way/749919234"),
            listOf("Also the name of a terrain park (The Knob Park).")),
        Trail("Rail Yard", 2, Rating.GREEN, Status.VERIFIED, listOf("way/749919233")),
        Trail("Warner's Way", 3, Rating.BLUE, Status.VERIFIED, listOf("way/749919235")),
        Trail("Sailer's Chute", 4, Rating.BLUE, Status.VERIFIED, listOf("way/1030840325"),
            listOf("OpenStreetMap gives no difficulty; blue on both the 2022 and 2025–26 official maps.")),
        Trail("Olympic Dreams", 5, Rating.BLUE, Status.VERIFIED, listOf("way/749919236")),
        Trail("Mouse Pass", 6, Rating.GREEN, Status.VERIFIED, listOf("way/749919237")),
        Trail("Dash's Drop", 7, Rating.BLUE, Status.NO_GEOMETRY, emptyList(),
            listOf("New on the 2025–26 map (not on the 2022 map). Not in OpenStreetMap.")),
        Trail("Crossroads", 8, Rating.BLACK, Status.VERIFIED, listOf("way/749919238")),
        Trail("Milk Run", 9, Rating.BLACK, Status.VERIFIED, listOf("way/749919239")),
        Trail("Redtail Ridge", 10, Rating.BLUE, Status.VERIFIED, listOf("way/749919240", "way/749919241"),
            listOf("OpenStreetMap splits it in two: the upper part is intermediate, the lower part is tagged freeride (the Redtail Ridge terrain park).")),
        Trail("Teacher's Pet", 11, Rating.BLUE, Status.VERIFIED, listOf("way/749919243"),
            listOf("Difficulty disagrees: green on the 2022 official map and \"easy\" in OpenStreetMap, blue on the 2025–26 official map (shown).")),
        Trail("Little Jibber", 12, Rating.GREEN, Status.VERIFIED, listOf("way/749919244"),
            listOf("OpenStreetMap tags it freeride (park). The 2025–26 map lists it both as a green trail (shown) and as Little Jibber Park.",
                "The official status table spells it \"LIttle Jibber\" (a typo); the map legend says \"Little Jibber\".")),
        Trail("Woodchuck Way", 13, Rating.GREEN, Status.VERIFIED, listOf("way/749919245"),
            listOf("OpenStreetMap: \"novice\"; official maps: green.")),
        Trail("Coyote Cutoff", 14, Rating.GREEN, Status.NO_GEOMETRY, emptyList(),
            listOf("On the 2022 (no. 13) and 2025–26 (no. 14) maps; a 2023 resort post writes \"Coyote Cut Off\".",
                "Not named in OpenStreetMap. An unnamed OSM run lies in the same area but is not assumed to be it.")),
        Trail("School Yard", 15, Rating.GREEN, Status.VERIFIED, listOf("way/749919247"),
            listOf("A 2025 resort post writes \"Schoolyard\".")),
        Trail("Deer Run", null, Rating.BLUE, Status.NOT_ON_CURRENT_MAP, listOf("way/749919246"),
            listOf("Blue run no. 14 on the 2022 official map and \"intermediate\" in OpenStreetMap. Not on the 2025–26 map: it may have been renamed or closed; that is not known.")),
        Trail("Halfpipe", null, Rating.PARK, Status.VERIFIED, listOf("way/749919232"),
            listOf("A terrain park on both official maps (park no. 1); \"freeride\" in OpenStreetMap."), isPark = true),
        Trail("Unnamed run", null, Rating.UNRATED, Status.UNNAMED, listOf("way/1204269238"),
            listOf("Added to OpenStreetMap in 2023 without a name or difficulty. It lies near Woodchuck Way and Coyote Cutoff, but which one (if either) is not verified.")),
    )

    /** Official parks without their own OSM line (shown in the list only). */
    val PARKS_2526 = listOf("Halfpipe", "The Knob Park", "Slopestyle Park", "Redtail Ridge Park", "Little Jibber Park", "Never-Ever Park")

    val LIFTS: List<Lift> = listOf(
        Lift("Freeway Rope Tow", 1, listOf("way/256868617"), "Freeway Rope Tow"),
        Lift("Lakeview Quad", 2, listOf("way/246969630"), "Quad Chair - South",
            listOf("2022 name \"Quad Chair - South\". The 2025–26 map writes \"Lakeview - Quad Lift\", its status table \"Lake View - Quad Lift\".")),
        Lift("Kildow's Climb Rope Tow", 3, listOf("way/246969628"), "Kildow's Climb Rope Tow"),
        Lift("Lookout Quad", 4, listOf("way/246969632"), "Quad Chair - Center",
            listOf("2022 name \"Quad Chair - Center\"; renamed \"Lookout - Quad Lift\" (it climbs to the Lookout Lounge).",
                "A new Center Chairlift opened in December 2023 (resort post), but its OSM line was last edited in February 2022: it may show the old lift's line.")),
        Lift("Redtail Rope Tow", 5, listOf("way/749919242"), "Red Tail Rope Tow",
            listOf("Status table: \"Redtail Ridge Rope Tow\".")),
        Lift("Snow Days Triple", 6, listOf("way/246969629"), "Triple Chair",
            listOf("2022 name \"Triple Chair\"; 2025–26 \"Snow Days - Triple Lift\". A 2023 resort post calls it the \"North Chair Lift\".")),
        Lift("Wonder Carpet", 7, listOf("way/256868615"), "Wonder Carpet"),
        Lift("Magic Carpet", 8, listOf("way/246969633", "way/659236997", "way/659236996"), "Magic Carpet",
            listOf("Three connected pieces in OpenStreetMap.")),
        Lift("Little Jibber Rope Tow", 9, listOf("way/256868614"), "Little Jibber Tow Rope"),
        Lift("Snow Tubing Carpet", 10, listOf("way/1030840330"), "Snow Tubing Lift",
            listOf("2022 name \"Snow Tubing Lift\". Serves the tubing area, not ski runs.")),
    )

    /**
     * Why the OSM lift names can be matched to the 2025–26 names: the OSM names are exactly the
     * 2022 official names, and sorted by their bottom station from south to north they come in the
     * same order as the official numbers 1–10 on both maps (checked in BuckHillTrailsTest).
     */
    const val LIFT_MATCH_EVIDENCE = "OSM lift names equal the 2022 official names; their order along the base matches the official numbering."

    private val byOsm: Map<String, Trail> = TRAILS.flatMap { t -> t.osmIds.map { it to t } }.toMap()
    private val liftByOsm: Map<String, Lift> = LIFTS.flatMap { l -> l.osmIds.map { it to l } }.toMap()

    fun trailFor(osmId: String): Trail? = byOsm[osmId.substringBefore('#')]
    fun liftFor(osmId: String): Lift? = liftByOsm[osmId.substringBefore('#')]

    /** The trail-map rating for an OSM run: the catalogue's when known, else from its OSM tag. */
    fun ratingOf(run: SkiRun): Rating = trailFor(run.osmId)?.rating ?: when (run.difficulty) {
        RunDifficulty.NOVICE, RunDifficulty.EASY -> Rating.GREEN
        RunDifficulty.INTERMEDIATE -> Rating.BLUE
        RunDifficulty.ADVANCED, RunDifficulty.EXPERT, RunDifficulty.EXTREME -> Rating.BLACK
        RunDifficulty.FREERIDE -> Rating.PARK
        null -> Rating.UNRATED
    }

    /** The name to show for an OSM run (official spelling), or null when unnamed. */
    fun nameOf(run: SkiRun): String? = trailFor(run.osmId)?.takeIf { it.status != Status.UNNAMED }?.name ?: run.name

    /** The name to show for an OSM lift (official 2025–26 name when matched). */
    fun nameOf(lift: SkiLift): String = liftFor(lift.osmId)?.name ?: lift.label

    /**
     * Map length and elevation drop of a run's lines. Length is horizontal map distance along the
     * OSM line(s). The drop is the highest minus the lowest ground elevation sampled every [stepM]
     * metres along them (lidar ground, snow not included); null when no elevation is available.
     */
    data class Measure(val lengthM: Double, val dropM: Double?, val topM: Double?, val bottomM: Double?)

    fun measure(lines: List<List<Enu>>, stepM: Double = 5.0, elevation: (Enu) -> Double?): Measure {
        var len = 0.0
        val elevs = ArrayList<Double>()
        for (pts in lines.filter { it.size >= 2 }) {
            val l = Polyline.length(pts); len += l
            var s = 0.0
            while (s <= l) { elevation(Polyline.at(pts, s).first)?.let { elevs += it }; s += stepM }
            elevation(pts.last())?.let { elevs += it }
        }
        val top = elevs.maxOrNull(); val bottom = elevs.minOrNull()
        return Measure(len, if (top != null && bottom != null) top - bottom else null, top, bottom)
    }

    /** Lift drawing style from the OSM `aerialway` type. */
    enum class LiftStyle(val label: String) { CHAIR("Chairlift"), TOW("Rope tow"), CARPET("Carpet"), OTHER("Lift") }

    fun styleOf(lift: SkiLift): LiftStyle = when (lift.type) {
        "chair_lift", "gondola", "cable_car", "mixed_lift" -> LiftStyle.CHAIR
        "rope_tow", "drag_lift", "t-bar", "j-bar", "platter" -> LiftStyle.TOW
        "magic_carpet" -> LiftStyle.CARPET
        else -> LiftStyle.OTHER
    }
}
