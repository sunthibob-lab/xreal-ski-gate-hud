package com.skigatehud.core.geo

import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pieces of the 2D trail map that are computed rather than downloaded: a shaded-relief image
 * of the real lidar terrain and the lift loading points. Nothing here is guessed: where the
 * terrain is unknown the image is left transparent, and loading points are only the measured
 * lower and upper ends of each mapped lift line.
 */
object TrailMapBase {

    /** An ARGB image laid on the ground: pixel (0, 0) is the north-west corner at ([east0], [north0]). */
    class Raster(val width: Int, val height: Int, val pixels: IntArray, val east0: Double, val north0: Double, val resM: Double,
                 val minElevM: Double, val maxElevM: Double) {
        /** Fraction of pixels with terrain. */
        val coverage: Double get() = pixels.count { (it ushr 24) != 0 }.toDouble() / pixels.size
    }

    /**
     * Shaded relief of [ground] in a square of [halfSizeM] around [center], one pixel every
     * [resM] metres: a light "snow" tint by elevation, multiplied by a hillshade lit from the
     * north-west (the cartographic convention), plus a faint blue on steep slopes so the ski
     * slopes stand out. Unknown cells are transparent.
     */
    fun relief(ground: TerrainGround, center: Enu, halfSizeM: Double, resM: Double = 1.5): Raster {
        val n = (2 * halfSizeM / resM).roundToInt().coerceIn(8, 1600)
        val e0 = center.east - halfSizeM; val n0 = center.north + halfSizeM
        // Elevations with a one-pixel border for the gradients.
        val m = n + 2
        val z = DoubleArray(m * m) { k ->
            val i = k % m - 1; val j = k / m - 1
            ground.elevationAt(Enu(e0 + (i + 0.5) * resM, n0 - (j + 0.5) * resM)) ?: Double.NaN
        }
        var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
        for (v in z) if (!v.isNaN()) { if (v < lo) lo = v; if (v > hi) hi = v }
        val px = IntArray(n * n)
        if (lo > hi) return Raster(n, n, px, e0, n0, resM, Double.NaN, Double.NaN)
        // Light from azimuth 315° (north-west), altitude 45°.
        val az = Math.toRadians(315.0); val alt = Math.toRadians(45.0)
        val lx = sin(az) * cos(alt); val ly = cos(az) * cos(alt); val lz = sin(alt)
        for (j in 0 until n) for (i in 0 until n) {
            fun at(di: Int, dj: Int): Double = z[(j + 1 + dj) * m + (i + 1 + di)]
            val c = at(0, 0)
            if (c.isNaN()) continue
            fun s(di: Int, dj: Int) = at(di, dj).let { if (it.isNaN()) c else it }
            // dz/dEast and dz/dNorth (rows run southwards).
            val gx = (s(1, 0) - s(-1, 0)) / (2 * resM)
            val gy = (s(0, -1) - s(0, 1)) / (2 * resM)
            val len = sqrt(gx * gx + gy * gy + 1)
            val shade = ((-gx * lx - gy * ly + lz) / len).coerceIn(0.0, 1.0)
            val slopeDeg = Math.toDegrees(atan(hypot(gx, gy)))
            val t = (c - lo) / (hi - lo).coerceAtLeast(1.0)
            // Base: valley blue-grey → summit white.
            var r = 214 + 34 * t; var g = 223 + 28 * t; var b = 232 + 21 * t
            // Steep ground (ski slopes): a cool blue tint, strongest above ~18°.
            val steep = ((slopeDeg - 8) / 18).coerceIn(0.0, 1.0) * 0.22
            r = r * (1 - steep) + 120 * steep; g = g * (1 - steep) + 160 * steep; b = b * (1 - steep) + 214 * steep
            // Hillshade, kept soft so labels stay readable.
            val k = 0.58 + 0.48 * shade
            px[j * n + i] = (0xFF shl 24) or (clamp(r * k) shl 16) or (clamp(g * k) shl 8) or clamp(b * k)
        }
        return Raster(n, n, px, e0, n0, resM, lo, hi)
    }

    private fun clamp(v: Double) = v.roundToInt().coerceIn(0, 255)

    /** The two ends of a lift line with their lidar elevations; [bottom] is the loading point. */
    data class LiftEnds(val bottom: Enu, val top: Enu, val bottomElevM: Double, val topElevM: Double) {
        val riseM get() = topElevM - bottomElevM
    }

    /**
     * Loading (lower) and unloading (upper) ends of a lift line, from the lidar elevation at each
     * end. Null when either end has no terrain or the ends are within 1 m of each other in
     * height (then which end loads cannot be told from the data).
     */
    fun liftEnds(line: List<Enu>, ground: TerrainGround): LiftEnds? {
        if (line.size < 2) return null
        val a = line.first(); val b = line.last()
        val za = ground.elevationAt(a) ?: return null
        val zb = ground.elevationAt(b) ?: return null
        if (kotlin.math.abs(za - zb) < 1.0) return null
        return if (za < zb) LiftEnds(a, b, za, zb) else LiftEnds(b, a, zb, za)
    }

    /** Lowest sampled point along [lines] (the foot of a run), from [elevation]; null without terrain. */
    fun lowestPoint(lines: List<List<Enu>>, stepM: Double = 5.0, elevation: (Enu) -> Double?): Enu? {
        var best: Enu? = null; var bz = Double.MAX_VALUE
        for (pts in lines.filter { it.size >= 2 }) {
            val l = Polyline.length(pts); var s = 0.0
            while (s <= l + 1e-6) { val p = Polyline.at(pts, minOf(s, l)).first; elevation(p)?.let { if (it < bz) { bz = it; best = p } }; s += stepM }
        }
        return best
    }

    /** Centre of a polygon outline (vertex average; fine for building footprints). */
    fun centroid(pts: List<Enu>): Enu = Enu(pts.sumOf { it.east } / pts.size, pts.sumOf { it.north } / pts.size)

    /** Bearing in degrees (0 = north) from [a] to [b]. */
    fun bearing(a: Enu, b: Enu): Double = (Math.toDegrees(kotlin.math.atan2(b.east - a.east, b.north - a.north)) + 360) % 360

    /** Where on the mountain a run lies, in words, from its centre relative to the ski area centre. */
    fun sideOfHill(runCenter: Enu, areaCenter: Enu): String {
        val d = hypot(runCenter.east - areaCenter.east, runCenter.north - areaCenter.north)
        if (d < 60) return "centre of the ski area"
        val b = bearing(areaCenter, runCenter)
        val names = arrayOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")
        return names[(((b + 22.5) % 360) / 45).toInt()] + " side of the ski area"
    }

}
