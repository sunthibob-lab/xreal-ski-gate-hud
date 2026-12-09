package com.skigatehud.core.geo

/**
 * Buck Hill ski area, Burnsville, Minnesota: the hill whose real terrain is built into the app.
 *
 * Terrain: USGS 3D Elevation Program (3DEP) standard 1-metre DEM, tile
 * `USGS_1M_15_x47y496_MN_CentralMissRiver_B22` (lidar flown 2022-05-04 … 2023-05-17, bare earth,
 * NAD83 / UTM 15N, NAVD88 metres, public domain). Modified for this app: bilinearly resampled
 * from UTM to Web-Mercator zoom-17 tiles (~0.85 m pixels at this latitude) and stored in
 * Terrarium PNG encoding (1/256 m steps). The tiles cover [SOUTH]…[NORTH], [WEST]…[EAST].
 */
object BuckHill {
    const val NAME = "Buck Hill"
    const val PLACE = "Burnsville, Minnesota"
    const val ZOOM = 17
    const val SOUTH = 44.7180; const val NORTH = 44.7290
    const val WEST = -93.2930; const val EAST = -93.2780
    /** Tile range of the built-in data (inclusive). */
    const val TILE_X0 = 31569; const val TILE_X1 = 31574
    const val TILE_Y0 = 47289; const val TILE_Y1 = 47294
    /** Asset folder holding {z}/{x}/{y}.png. */
    const val ASSET_DIR = "terrain/buckhill"

    /** Map centre: the ski slope between the summit and the base area. */
    val CENTER = GeoPoint(44.7240, -93.2855)
    /** Radius the map shows, metres (inside the built-in tiles). */
    const val RADIUS_M = 520.0

    fun contains(p: GeoPoint) = p.lat in SOUTH..NORTH && p.lon in WEST..EAST

    fun hasTile(t: TileId) = t.z == ZOOM && t.x in TILE_X0..TILE_X1 && t.y in TILE_Y0..TILE_Y1

    /** True when a circle lies at least mostly inside the built-in area. */
    fun covers(center: GeoPoint, radiusM: Double) = contains(center) && radiusM <= 800.0

    const val SOURCE_SHORT = "USGS 3DEP 1 m lidar (2022–23), built in"

    const val ATTRIBUTION = """Buck Hill terrain: U.S. Geological Survey, 3D Elevation Program (3DEP), standard 1-metre DEM, tile USGS_1M_15_x47y496_MN_CentralMissRiver_B22 (lidar flown May 2022 – May 2023; bare-earth surface; NAVD88 metres). Public domain; acknowledgement of the USGS is appreciated.

Modification made by this app: the 1 m UTM grid was bilinearly resampled to Web-Mercator zoom-17 tiles (about 0.85 m per pixel here) and stored in Terrarium PNG encoding (1/256 m steps). No values were edited, smoothed or filled. The USGS has not reviewed or endorsed this app.

What it shows: the bare ground surface at the time of the lidar flight, without snow, trees or buildings. Snow depth, grooming, terrain-park features and later earthworks are not in it. Elevations are typically accurate to about 10 cm vertically under open ground, but the app's terrain mesh uses a few metres between points."""

    /** Asset folder of the Minnesota DNR 2011 lidar tiles (same tile range and encoding). */
    const val DNR_ASSET_DIR = "terrain/buckhill_dnr"

    const val DNR_SOURCE_SHORT = "MN DNR 2011 lidar, built in"

    const val DNR_ATTRIBUTION = """Buck Hill terrain (alternative): Minnesota Department of Natural Resources, Twin Cities metro lidar 2011, Dakota County tiles 4342-09-23_c and 4342-09-24_d (resources.gisdata.mn.gov/pub/data/elevation/lidar/county/dakota; NAD83 / UTM 15N, NAVD88 metres). MNDNR contributed data to this product. Used under the MNDNR General Geographic Data License Agreement: provided "as is" without warranty; not sold.

Modification made by this app: ground points (ASPRS classes 2 and 8) were averaged into a 1-metre grid. 71.6 % of cells over the map area contain ground points; the remaining 28.4 % (under buildings, trees and water) were filled by averaging neighbouring ground cells. The grid was then resampled to the same zoom-17 Terrarium tiles as the USGS data. MNDNR has not reviewed or endorsed this app.

Agreement with the newer USGS 2022–23 lidar inside the map circle: mean difference −0.02 m, RMS 0.39 m, 97.6 % of points within 1 m. Larger differences are earthworks or vegetation changes between 2011 and 2022."""

    /** The two lidar surveys built into the app. Both cover exactly the same tiles. */
    enum class Lidar(val label: String, val assetDir: String, val sourceShort: String, val attribution: String) {
        USGS_2022("USGS 3DEP 2022–23 (newest)", ASSET_DIR, SOURCE_SHORT, ATTRIBUTION),
        DNR_2011("Minnesota DNR 2011", DNR_ASSET_DIR, DNR_SOURCE_SHORT, DNR_ATTRIBUTION);

        companion object {
            fun parse(name: String?) = values().firstOrNull { it.name == name } ?: USGS_2022
        }
    }
}
