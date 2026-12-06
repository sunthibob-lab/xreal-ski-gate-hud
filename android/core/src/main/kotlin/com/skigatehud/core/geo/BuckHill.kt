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
}
