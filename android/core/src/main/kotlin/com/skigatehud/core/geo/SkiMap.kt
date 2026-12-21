package com.skigatehud.core.geo

import kotlin.math.hypot

/**
 * Ski runs and lifts mapped in OpenStreetMap (© OpenStreetMap contributors, ODbL 1.0).
 * Everything here comes from OSM tags as mapped: a run without a `name` tag has no name, and
 * nothing is filled in or guessed. Geometry is as accurate as the mapper's source (typically
 * aerial imagery, a few metres).
 */
data class SkiMap(
    val runs: List<SkiRun>,
    val lifts: List<SkiLift>,
    /** Ski-area outlines (`landuse=winter_sports`). */
    val areas: List<SkiArea>,
    /** "OSM data as of …" from the Overpass response, or null. */
    val timestamp: String?,
    /** Buildings, parking and woods inside a ski-area outline (parking: within 60 m of it). */
    val features: List<MapFeature> = emptyList(),
    /** Lift pylons and stations, restaurants and the resort's own point, inside the ski area. */
    val places: List<MapPlace> = emptyList(),
) {
    val isEmpty get() = runs.isEmpty() && lifts.isEmpty() && areas.isEmpty()

    /** Run whose line or outline passes closest to [p], within [maxM] metres. */
    fun nearestRun(p: Enu, projection: LocalProjection, maxM: Double = 25.0): SkiRun? =
        runs.map { it to Polyline.distanceTo(p, it.points.map(projection::toLocal)) }
            .filter { it.second <= maxM }.minByOrNull { it.second }?.first

    companion object {
        val EMPTY = SkiMap(emptyList(), emptyList(), emptyList(), null)
        const val ATTRIBUTION = "Runs and lifts © OpenStreetMap contributors, ODbL 1.0 (openstreetmap.org/copyright)"
    }
}

enum class RunDifficulty(val label: String, val osm: String) {
    NOVICE("Novice", "novice"), EASY("Easy", "easy"), INTERMEDIATE("Intermediate", "intermediate"),
    ADVANCED("Advanced", "advanced"), EXPERT("Expert", "expert"), FREERIDE("Freeride", "freeride"),
    EXTREME("Extreme", "extreme");

    companion object { fun of(tag: String?) = entries.firstOrNull { it.osm == tag?.trim()?.lowercase() } }
}

/** One `piste:type=downhill` way (or relation): a centre line, or an outline when [isArea]. */
data class SkiRun(
    val osmId: String,
    val name: String?,
    val difficulty: RunDifficulty?,
    val points: List<GeoPoint>,
    val isArea: Boolean,
    val grooming: String?,
) {
    val label get() = name ?: "Unnamed run"
}

data class SkiLift(val osmId: String, val name: String?, val type: String, val points: List<GeoPoint>) {
    /** "Chair lift", "Rope tow" … from the OSM `aerialway` value. */
    val typeLabel get() = type.replace('_', ' ').replaceFirstChar { it.uppercase() }
    val label get() = name ?: typeLabel
}

data class SkiArea(val osmId: String, val name: String?, val points: List<GeoPoint>)

/** What a [MapFeature] outline is, from its OSM tags. */
enum class FeatureKind { BUILDING, PARKING, WOOD, SLED }

/** A base-area outline from OSM (`building=*`, `amenity=parking`, `natural=wood`, `piste:type=sled`). */
data class MapFeature(val osmId: String, val kind: FeatureKind, val name: String?, val points: List<GeoPoint>)

enum class PlaceKind { PYLON, STATION, RESTAURANT, RESORT }

/** A point from OSM: lift pylon or station, restaurant, or the resort itself. */
data class MapPlace(val osmId: String, val kind: PlaceKind, val name: String?, val point: GeoPoint)

/** Reads an Overpass API JSON response (`out geom`). */
object OverpassParser {
    private val LIFT_TYPES = setOf("cable_car", "gondola", "mixed_lift", "chair_lift", "drag_lift", "t-bar", "j-bar",
        "platter", "rope_tow", "magic_carpet", "zip_line")

    fun parse(json: String): SkiMap {
        val root = MiniJson.parse(json) as? Map<*, *> ?: throw MiniJson.ParseException("Not an object")
        val timestamp = (root["osm3s"] as? Map<*, *>)?.get("timestamp_osm_base") as? String
        val runs = ArrayList<SkiRun>(); val lifts = ArrayList<SkiLift>(); val areas = ArrayList<SkiArea>()
        val features = ArrayList<MapFeature>(); val places = ArrayList<MapPlace>()
        for (el in root["elements"] as? List<*> ?: emptyList<Any>()) {
            val e = el as? Map<*, *> ?: continue
            val type = e["type"] as? String ?: continue
            val id = "$type/${(e["id"] as? Double)?.toLong()}"
            val tags = (e["tags"] as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to v.toString() } ?: emptyMap()
            if (type == "node") {
                val lat = e["lat"] as? Double; val lon = e["lon"] as? Double
                if (lat == null || lon == null) continue
                val kind = when {
                    tags["aerialway"] == "pylon" -> PlaceKind.PYLON
                    tags["aerialway"] == "station" -> PlaceKind.STATION
                    tags["amenity"] in setOf("restaurant", "cafe", "fast_food") -> PlaceKind.RESTAURANT
                    tags["leisure"] == "sports_centre" && tags["sport"]?.contains("skiing") == true -> PlaceKind.RESORT
                    else -> null
                } ?: continue
                places += MapPlace(id, kind, tags["name"], GeoPoint(lat, lon))
                continue
            }
            val lines: List<List<GeoPoint>> = when (type) {
                "way" -> listOfNotNull(geometry(e["geometry"]))
                "relation" -> (e["members"] as? List<*>).orEmpty().mapNotNull { m -> (m as? Map<*, *>)?.let { mm ->
                    if (mm["type"] == "way" && (mm["role"] as? String).let { it == null || it in setOf("", "outer") }) geometry(mm["geometry"]) else null } }
                else -> emptyList()
            }
            val name = tags["piste:name"] ?: tags["name"]
            when {
                tags["piste:type"] == "downhill" -> lines.forEachIndexed { i, pts ->
                    val closed = pts.size >= 4 && pts.first() == pts.last()
                    val area = tags["area"] == "yes" || (closed && tags["area"] != "no" && type == "way") || type == "relation" && tags["type"] == "multipolygon"
                    runs += SkiRun(if (lines.size > 1) "$id#$i" else id, name, RunDifficulty.of(tags["piste:difficulty"]), pts, area, tags["piste:grooming"])
                }
                tags["piste:type"] == "sled" -> lines.forEach { features += MapFeature(id, FeatureKind.SLED, name, it) }
                tags["aerialway"] in LIFT_TYPES -> lines.forEach { lifts += SkiLift(id, tags["name"], tags["aerialway"]!!, it) }
                tags["landuse"] == "winter_sports" -> lines.forEach { areas += SkiArea(id, tags["name"], it) }
                tags.containsKey("building") -> lines.forEach { features += MapFeature(id, FeatureKind.BUILDING, tags["name"], it) }
                tags["amenity"] == "parking" -> lines.forEach { features += MapFeature(id, FeatureKind.PARKING, tags["name"], it) }
                tags["natural"] == "wood" || tags["landuse"] == "forest" -> lines.forEach { features += MapFeature(id, FeatureKind.WOOD, tags["name"], it) }
            }
        }
        // Base-area features count only where they belong to the ski area: a download covers a
        // box that also holds the neighbours' houses.
        val inArea = { p: GeoPoint, slackM: Double -> areas.any { inside(it.points, p) || (slackM > 0 && distanceM(it.points, p) <= slackM) } }
        val keptFeatures = if (areas.isEmpty()) emptyList() else features.filter { f ->
            f.kind == FeatureKind.SLED || inArea(centroid(f.points), if (f.kind == FeatureKind.PARKING) 60.0 else 0.0) }
        val keptPlaces = if (areas.isEmpty()) emptyList() else places.filter { inArea(it.point, 30.0) }
        return SkiMap(runs, lifts, areas, timestamp, keptFeatures, keptPlaces)
    }

    private fun centroid(pts: List<GeoPoint>) = GeoPoint(pts.sumOf { it.lat } / pts.size, pts.sumOf { it.lon } / pts.size)

    /** Point-in-polygon (even-odd) in degrees: fine at ski-area size. */
    fun inside(poly: List<GeoPoint>, p: GeoPoint): Boolean {
        var c = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val a = poly[i]; val b = poly[j]
            if ((a.lat > p.lat) != (b.lat > p.lat) && p.lon < (b.lon - a.lon) * (p.lat - a.lat) / (b.lat - a.lat) + a.lon) c = !c
            j = i
        }
        return c
    }

    private fun distanceM(poly: List<GeoPoint>, p: GeoPoint): Double {
        val proj = LocalProjection(p)
        return Polyline.distanceTo(Enu(0.0, 0.0), poly.map(proj::toLocal))
    }

    private fun geometry(g: Any?): List<GeoPoint>? {
        val pts = (g as? List<*>)?.mapNotNull { p ->
            val m = p as? Map<*, *> ?: return@mapNotNull null
            val lat = m["lat"] as? Double; val lon = m["lon"] as? Double
            if (lat == null || lon == null) null else GeoPoint(lat, lon)
        }
        return pts?.takeIf { it.size >= 2 }
    }

    /** Overpass QL for runs, lifts and ski areas in a box (south, west, north, east). */
    fun query(s: Double, w: Double, n: Double, e: Double): String {
        val b = String.format(java.util.Locale.US, "(%.5f,%.5f,%.5f,%.5f)", s, w, n, e)
        return "[out:json][timeout:25];(way[\"piste:type\"]$b;relation[\"piste:type\"]$b;way[\"aerialway\"]$b;" +
            "way[\"landuse\"=\"winter_sports\"]$b;relation[\"landuse\"=\"winter_sports\"]$b;" +
            "way[\"building\"]$b;way[\"amenity\"=\"parking\"]$b;way[\"natural\"=\"wood\"]$b;" +
            "node[\"aerialway\"~\"^(pylon|station)$\"]$b;node[\"amenity\"~\"^(restaurant|cafe|fast_food)$\"]$b;node[\"leisure\"=\"sports_centre\"]$b;);out tags geom;"
    }
}

/** Polyline helpers in local metres. */
object Polyline {
    fun length(pts: List<Enu>): Double = pts.zipWithNext().sumOf { (a, b) -> hypot(b.east - a.east, b.north - a.north) }

    fun distanceTo(p: Enu, pts: List<Enu>): Double {
        if (pts.isEmpty()) return Double.MAX_VALUE
        if (pts.size == 1) return hypot(p.east - pts[0].east, p.north - pts[0].north)
        return pts.zipWithNext().minOf { (a, b) -> segDist(p, a, b) }
    }

    private fun segDist(p: Enu, a: Enu, b: Enu): Double {
        val dx = b.east - a.east; val dy = b.north - a.north
        val l2 = dx * dx + dy * dy
        val t = if (l2 < 1e-9) 0.0 else (((p.east - a.east) * dx + (p.north - a.north) * dy) / l2).coerceIn(0.0, 1.0)
        return hypot(p.east - (a.east + t * dx), p.north - (a.north + t * dy))
    }

    /** Point and direction (unit east, north) [s] metres along the line, clamped to its ends. */
    fun at(pts: List<Enu>, s: Double): Pair<Enu, Pair<Double, Double>> {
        require(pts.size >= 2)
        var rest = s.coerceAtLeast(0.0)
        for (i in 0 until pts.size - 1) {
            val a = pts[i]; val b = pts[i + 1]
            val len = hypot(b.east - a.east, b.north - a.north)
            if ((rest <= len || i == pts.size - 2) && len > 1e-9) {
                val t = (rest / len).coerceIn(0.0, 1.0)
                return Enu(a.east + t * (b.east - a.east), a.north + t * (b.north - a.north)) to ((b.east - a.east) / len to (b.north - a.north) / len)
            }
            rest -= len
        }
        return pts.last() to (0.0 to 1.0)
    }

    /** Moving average of the interior points ([passes] times); keeps both ends fixed. */
    fun smooth(pts: List<Enu>, passes: Int = 3): List<Enu> {
        var cur = pts
        repeat(passes) {
            if (cur.size < 3) return cur
            cur = cur.mapIndexed { i, p ->
                if (i == 0 || i == cur.size - 1) p
                else Enu((cur[i - 1].east + 2 * p.east + cur[i + 1].east) / 4, (cur[i - 1].north + 2 * p.north + cur[i + 1].north) / 4)
            }
        }
        return cur
    }

    /** The first [lengthM] metres of the line (the whole line when it is shorter). */
    fun trimTo(pts: List<Enu>, lengthM: Double): List<Enu> {
        if (pts.size < 2 || lengthM >= length(pts)) return pts
        val out = arrayListOf(pts.first()); var acc = 0.0
        for ((a, b) in pts.zipWithNext()) {
            val l = hypot(b.east - a.east, b.north - a.north)
            if (acc + l >= lengthM) { out += at(pts, lengthM).first; return out }
            out += b; acc += l
        }
        return out
    }

    /** Points every [stepM] metres along the line (plus the end). */
    fun resample(pts: List<Enu>, stepM: Double): List<Enu> {
        if (pts.size < 2) return pts
        val len = length(pts)
        val n = maxOf(1, (len / stepM).toInt())
        return (0..n).map { if (it == 0) pts.first() else if (it == n) pts.last() else at(pts, len * it / n).first }
    }
}
