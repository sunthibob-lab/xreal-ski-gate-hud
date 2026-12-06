package com.skigatehud.core.geo

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The ground under a course: a height in metres for a local position, relative to the
 * projection origin (first gate), or null where nothing is known.
 * Implemented by [HillModel] (a plane) and [TerrainGround] (real elevation data).
 */
interface Ground {
    fun heightAt(e: Enu): Double?
    /** Where the shape comes from, in words. */
    val description: String
    /** True for real elevation data, false for a plane set or fitted by the app. */
    val isTerrain: Boolean get() = false
}

/** A Web Mercator tile address (XYZ / "slippy map" scheme, y = 0 at the north edge). */
data class TileId(val z: Int, val x: Int, val y: Int) {
    override fun toString() = "$z/$x/$y"
}

/**
 * Web Mercator tile maths, as used by the AWS Terrain Tiles (256×256 pixels per tile).
 * Pixel coordinates are global at a zoom: 0..256·2^z on each axis.
 */
object TileMath {
    const val SIZE = 256
    /** Web Mercator can't show the poles; terrain tiles stop here. */
    const val MAX_LAT = 85.05112878

    fun pixelX(lon: Double, z: Int): Double = (lon + 180.0) / 360.0 * SIZE * (1 shl z)

    fun pixelY(lat: Double, z: Int): Double {
        val phi = lat.coerceIn(-MAX_LAT, MAX_LAT) * PI / 180
        return (1 - ln(tan(phi) + 1 / cos(phi)) / PI) / 2 * SIZE * (1 shl z)
    }

    fun lon(pixelX: Double, z: Int): Double = pixelX / (SIZE * (1 shl z)) * 360.0 - 180.0
    fun lat(pixelY: Double, z: Int): Double = atan(sinh(PI * (1 - 2 * pixelY / (SIZE * (1 shl z))))) * 180 / PI

    fun tileAt(p: GeoPoint, z: Int) = TileId(z, floor(pixelX(p.lon, z) / SIZE).toInt(), floor(pixelY(p.lat, z) / SIZE).toInt())

    /** Ground size of one pixel at [lat], metres (on the same sphere as [Geo]). */
    fun metersPerPixel(lat: Double, z: Int): Double = 2 * PI * Geo.EARTH_RADIUS_M * cos(lat * PI / 180) / (SIZE * (1 shl z))

    /** All tiles touching the box from [sw] to [ne]. */
    fun tilesCovering(sw: GeoPoint, ne: GeoPoint, z: Int): List<TileId> {
        val n = 1 shl z
        val x0 = floor(pixelX(sw.lon, z) / SIZE).toInt().coerceIn(0, n - 1)
        val x1 = floor(pixelX(ne.lon, z) / SIZE).toInt().coerceIn(0, n - 1)
        val y0 = floor(pixelY(ne.lat, z) / SIZE).toInt().coerceIn(0, n - 1)
        val y1 = floor(pixelY(sw.lat, z) / SIZE).toInt().coerceIn(0, n - 1)
        return (y0..y1).flatMap { y -> (x0..x1).map { x -> TileId(z, x, y) } }
    }
}

/** The Terrarium PNG encoding (tilezen/joerd docs/formats.md): metres = R·256 + G + B/256 − 32768. */
object Terrarium {
    const val URL_TEMPLATE = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"
    const val MAX_ZOOM = 15

    fun url(t: TileId) = URL_TEMPLATE.replace("{z}", t.z.toString()).replace("{x}", t.x.toString()).replace("{y}", t.y.toString())

    fun decode(r: Int, g: Int, b: Int): Double = r * 256.0 + g + b / 256.0 - 32768.0

    /** Decodes 256×256 ARGB pixels (Android Bitmap.getPixels order) to metres. */
    fun decodeArgb(argb: IntArray): FloatArray {
        require(argb.size == TileMath.SIZE * TileMath.SIZE) { "a Terrarium tile is 256×256, got ${argb.size} pixels" }
        return FloatArray(argb.size) { i ->
            val p = argb[i]
            decode((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF).toFloat()
        }
    }
}

/** One decoded tile: 256×256 heights in metres, row-major from the north-west corner. */
class DemTile(val id: TileId, val heights: FloatArray) {
    init { require(heights.size == TileMath.SIZE * TileMath.SIZE) }
}

/**
 * A digital elevation model made of loaded tiles at one zoom level. [elevationAt] interpolates
 * bilinearly between pixel centres and returns null outside the loaded tiles. Resolution is that
 * of the zoom ([TileMath.metersPerPixel]) at best; the source data behind the tiles is often
 * coarser (e.g. ~25–30 m in much of Europe), so small terrain features may be missing.
 */
class Dem(val zoom: Int, tiles: Collection<DemTile>) {
    // Tiles in a dense grid (they always form a small block), so lookups need no hashing.
    private val list = tiles.filter { it.id.z == zoom }
    private val minX = list.minOfOrNull { it.id.x } ?: 0
    private val minY = list.minOfOrNull { it.id.y } ?: 0
    private val w = (list.maxOfOrNull { it.id.x } ?: -1) - minX + 1
    private val h = (list.maxOfOrNull { it.id.y } ?: -1) - minY + 1
    private val grid = arrayOfNulls<FloatArray>(maxOf(0, w * h)).also { g -> list.forEach { g[(it.id.y - minY) * w + (it.id.x - minX)] = it.heights } }
    val tileCount get() = list.size

    private fun sample(px: Int, py: Int): Float? {
        val tx = Math.floorDiv(px, TileMath.SIZE) - minX; val ty = Math.floorDiv(py, TileMath.SIZE) - minY
        if (tx < 0 || ty < 0 || tx >= w || ty >= h) return null
        val t = grid[ty * w + tx] ?: return null
        return t[(py - (ty + minY) * TileMath.SIZE) * TileMath.SIZE + (px - (tx + minX) * TileMath.SIZE)]
    }

    fun elevationAt(lat: Double, lon: Double): Double? {
        val fx = TileMath.pixelX(lon, zoom) - 0.5; val fy = TileMath.pixelY(lat, zoom) - 0.5
        val x0 = floor(fx).toInt(); val y0 = floor(fy).toInt()
        val tx = fx - x0; val ty = fy - y0
        val a = sample(x0, y0) ?: return null; val b = sample(x0 + 1, y0) ?: return null
        val c = sample(x0, y0 + 1) ?: return null; val d = sample(x0 + 1, y0 + 1) ?: return null
        return (a * (1 - tx) + b * tx) * (1 - ty) + (c * (1 - tx) + d * tx) * ty
    }

    fun elevationAt(p: GeoPoint) = elevationAt(p.lat, p.lon)
}

/**
 * Real terrain as a [Ground] in a [projection]: heights relative to the elevation at the
 * projection origin ([referenceM]). Null when the origin is outside the loaded data.
 */
class TerrainGround private constructor(val dem: Dem, val projection: LocalProjection, val referenceM: Double) : Ground {

    override fun heightAt(e: Enu): Double? = dem.elevationAt(projection.toGeo(e))?.minus(referenceM)

    /** Absolute elevation above sea level (the DEM's datum), metres. */
    fun elevationAt(e: Enu): Double? = dem.elevationAt(projection.toGeo(e))

    override val description: String get() = "terrain data (${resolutionText()})"
    override val isTerrain: Boolean get() = true

    fun resolutionText(): String =
        String.format(java.util.Locale.US, "grid %.0f m", TileMath.metersPerPixel(projection.origin.lat, dem.zoom))

    companion object {
        fun of(dem: Dem, projection: LocalProjection): TerrainGround? =
            dem.elevationAt(projection.origin)?.let { TerrainGround(dem, projection, it) }
    }
}

/** Slope of [ground] at [e] in degrees, from heights [stepM] either side; null at the data edge. */
fun Ground.slopeDegAt(e: Enu, stepM: Double = 5.0): Double? {
    val hE = heightAt(Enu(e.east + stepM, e.north)) ?: return null
    val hW = heightAt(Enu(e.east - stepM, e.north)) ?: return null
    val hN = heightAt(Enu(e.east, e.north + stepM)) ?: return null
    val hS = heightAt(Enu(e.east, e.north - stepM)) ?: return null
    val gx = (hE - hW) / (2 * stepM); val gy = (hN - hS) / (2 * stepM)
    return Math.toDegrees(atan(sqrt(gx * gx + gy * gy)))
}

/** Compass bearing of the steepest way down at [e] (degrees), or null when flat or at the data edge. */
fun Ground.fallLineDegAt(e: Enu, stepM: Double = 20.0): Double? {
    val hE = heightAt(Enu(e.east + stepM, e.north)) ?: return null
    val hW = heightAt(Enu(e.east - stepM, e.north)) ?: return null
    val hN = heightAt(Enu(e.east, e.north + stepM)) ?: return null
    val hS = heightAt(Enu(e.east, e.north - stepM)) ?: return null
    val gx = (hE - hW) / (2 * stepM); val gy = (hN - hS) / (2 * stepM)
    if (sqrt(gx * gx + gy * gy) < 0.01) return null
    return (Math.toDegrees(kotlin.math.atan2(-gx, -gy)) + 360) % 360
}

/**
 * A regular triangle grid over a [Ground], in scene coordinates (+X east, +Y up, −Z north):
 * [positions] and [normals] are xyz triples, [indices] three per triangle. Cells with unknown
 * height (outside the data) are left out, so the mesh never invents ground.
 */
class TerrainMesh(
    val positions: FloatArray, val normals: FloatArray, val indices: IntArray,
    val cols: Int, val rows: Int, val cellM: Double,
    /** Added to scene height to get the elevation above sea level (for contour lines). */
    val elevationOffsetM: Float,
    val minY: Float, val maxY: Float,
) {
    val triangleCount get() = indices.size / 3

    companion object {
        /**
         * Builds a mesh centred on [center], [halfSizeM] each way, about [maxCells] cells per
         * side (cell size never below [minCellM], to stay near the data's real resolution).
         */
        fun build(ground: Ground, center: Enu, halfSizeM: Double, maxCells: Int = 160, minCellM: Double = 4.0,
                  elevationOffsetM: Double = 0.0): TerrainMesh {
            val cell = max(minCellM, 2 * halfSizeM / maxCells)
            val n = max(2, (2 * halfSizeM / cell).toInt() + 1)
            val e0 = center.east - (n - 1) * cell / 2; val n0 = center.north - (n - 1) * cell / 2
            val h = DoubleArray(n * n) { i -> ground.heightAt(Enu(e0 + (i % n) * cell, n0 + (i / n) * cell)) ?: Double.NaN }
            val pos = FloatArray(n * n * 3); val nor = FloatArray(n * n * 3)
            var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
            for (j in 0 until n) for (i in 0 until n) {
                val k = j * n + i; val y = h[k]
                pos[k * 3] = (e0 + i * cell).toFloat(); pos[k * 3 + 1] = if (y.isNaN()) 0f else y.toFloat(); pos[k * 3 + 2] = (-(n0 + j * cell)).toFloat()
                if (!y.isNaN()) { minY = min(minY, y.toFloat()); maxY = max(maxY, y.toFloat()) }
                // Central differences (one-sided at edges / next to missing data).
                fun at(ii: Int, jj: Int) = if (ii in 0 until n && jj in 0 until n) h[jj * n + ii].takeUnless { it.isNaN() } else null
                val hl = at(i - 1, j); val hr = at(i + 1, j); val hd = at(i, j - 1); val hu = at(i, j + 1)
                val dEast = when { hl != null && hr != null -> (hr - hl) / (2 * cell); hr != null && !y.isNaN() -> (hr - y) / cell; hl != null && !y.isNaN() -> (y - hl) / cell; else -> 0.0 }
                val dNorth = when { hd != null && hu != null -> (hu - hd) / (2 * cell); hu != null && !y.isNaN() -> (hu - y) / cell; hd != null && !y.isNaN() -> (y - hd) / cell; else -> 0.0 }
                // Normal of y = f(east, north) in scene axes (x = east, z = −north): (−dE, 1, +dN).
                val l = sqrt(dEast * dEast + 1 + dNorth * dNorth)
                nor[k * 3] = (-dEast / l).toFloat(); nor[k * 3 + 1] = (1 / l).toFloat(); nor[k * 3 + 2] = (dNorth / l).toFloat()
            }
            val idx = ArrayList<Int>((n - 1) * (n - 1) * 6)
            for (j in 0 until n - 1) for (i in 0 until n - 1) {
                val a = j * n + i; val b = a + 1; val c = a + n; val d = c + 1
                if (h[a].isNaN() || h[b].isNaN() || h[c].isNaN() || h[d].isNaN()) continue
                // Counter-clockwise seen from above (+Y): rows go north = −Z.
                idx += a; idx += b; idx += d
                idx += a; idx += d; idx += c
            }
            if (minY > maxY) { minY = 0f; maxY = 0f }
            return TerrainMesh(pos, nor, idx.toIntArray(), n, n, cell, elevationOffsetM.toFloat(), minY, maxY)
        }
    }
}
