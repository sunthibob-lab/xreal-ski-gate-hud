package com.skigatehud.core.geo

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Finds a skiable line from a start to a finish over real terrain: a least-cost path on a grid
 * over the elevation model. Going uphill and traversing (side-hilling across a steep slope) are
 * expensive, so the line follows the fall line where it can; very steep ground is avoided, and
 * cells on a mapped run (OpenStreetMap) are preferred when runs are given. Without terrain there
 * is no slope to follow and the straight line is returned (and said so).
 */
object SlopeRouter {

    data class Route(
        /** Local metres (east, north), start first, smoothed. */
        val points: List<Enu>,
        val lengthM: Double,
        /** True when the terrain was used; false = straight line (no terrain). */
        val followsTerrain: Boolean,
        /** Share of the route on a mapped run (0..1), or null without run data. */
        val onRunShare: Double?,
        val note: String,
    )

    data class Weights(
        /** Extra cost per unit uphill gradient (per metre travelled). */
        val uphill: Double = 30.0,
        /** Extra cost per unit cross-slope gradient (side-hilling). */
        val traverse: Double = 4.0,
        /** Extra cost for ground steeper than [steepDeg]. */
        val steep: Double = 6.0,
        val steepDeg: Double = 38.0,
        /** Cost factor for cells off the mapped runs (when runs are given). */
        val offRun: Double = 1.8,
    )

    /**
     * [inRun] says whether a local point is on a mapped run; null when no run data is loaded.
     */
    fun route(ground: Ground?, start: Enu, finish: Enu, inRun: ((Enu) -> Boolean)? = null, w: Weights = Weights()): Route {
        val dist = hypot(finish.east - start.east, finish.north - start.north)
        if (ground == null || !ground.isTerrain || dist < 4.0) return straight(start, finish, if (ground?.isTerrain == true) "Start and finish are very close: straight line." else "No terrain data: straight line between start and finish.")
        val cell = (dist / 110.0).coerceIn(2.0, 6.0)
        val margin = max(50.0, dist * 0.45)
        val e0 = min(start.east, finish.east) - margin; val n0 = min(start.north, finish.north) - margin
        val nx = ceil((abs(finish.east - start.east) + 2 * margin) / cell).toInt() + 1
        val ny = ceil((abs(finish.north - start.north) + 2 * margin) / cell).toInt() + 1
        fun pos(i: Int, j: Int) = Enu(e0 + i * cell, n0 + j * cell)
        val h = DoubleArray(nx * ny) { k -> ground.heightAt(pos(k % nx, k / nx)) ?: Double.NaN }
        val onRun = inRun?.let { f -> BooleanArray(nx * ny) { k -> f(pos(k % nx, k / nx)) } }
        fun idx(p: Enu) = (((p.east - e0) / cell).toInt().coerceIn(0, nx - 1)) + nx * (((p.north - n0) / cell).toInt().coerceIn(0, ny - 1))
        val si = idx(start); val fi = idx(finish)
        if (h[si].isNaN() || h[fi].isNaN()) return straight(start, finish, "Start or finish is outside the terrain data: straight line.")

        // Gradient at each cell (central differences) for the cross-slope term.
        fun grad(k: Int): Pair<Double, Double> {
            val i = k % nx; val j = k / nx
            fun hh(ii: Int, jj: Int) = h[ii.coerceIn(0, nx - 1) + nx * jj.coerceIn(0, ny - 1)].takeUnless { it.isNaN() } ?: h[k]
            return (hh(i + 1, j) - hh(i - 1, j)) / (2 * cell) to (hh(i, j + 1) - hh(i, j - 1)) / (2 * cell)
        }
        val gx = DoubleArray(nx * ny); val gy = DoubleArray(nx * ny)
        for (k in h.indices) if (!h[k].isNaN()) { val (a, b) = grad(k); gx[k] = a; gy[k] = b }
        val steepTan = kotlin.math.tan(Math.toRadians(w.steepDeg))

        // 16-connected moves give smooth directions without zig-zag artefacts.
        val moves = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, 1 to -1, -1 to 1, -1 to -1,
            2 to 1, 2 to -1, -2 to 1, -2 to -1, 1 to 2, 1 to -2, -1 to 2, -1 to -2)
        val dist2 = DoubleArray(nx * ny) { Double.MAX_VALUE }
        val prev = IntArray(nx * ny) { -1 }
        val queue = PriorityQueue<DoubleArray>(compareBy { it[0] })
        dist2[si] = 0.0; queue += doubleArrayOf(0.0, si.toDouble())
        while (queue.isNotEmpty()) {
            val top = queue.poll(); val k = top[1].toInt()
            if (top[0] > dist2[k]) continue
            if (k == fi) break
            val i = k % nx; val j = k / nx
            for ((di, dj) in moves) {
                val ii = i + di; val jj = j + dj
                if (ii !in 0 until nx || jj !in 0 until ny) continue
                val q = ii + nx * jj
                if (h[q].isNaN()) continue
                val len = hypot(di.toDouble(), dj.toDouble()) * cell
                val dh = h[q] - h[k]
                val g = dh / len
                // Unit step direction and the slope across it at the midpoint.
                val ux = di * cell / len; val uy = dj * cell / len
                val mgx = (gx[k] + gx[q]) / 2; val mgy = (gy[k] + gy[q]) / 2
                val cross = abs(-uy * mgx + ux * mgy)
                val slope = sqrt(mgx * mgx + mgy * mgy)
                var c = len * (1 + w.uphill * max(0.0, g) + w.traverse * cross + if (slope > steepTan) w.steep * (slope - steepTan) / steepTan + w.steep else 0.0)
                if (onRun != null && !(onRun[q])) c *= w.offRun
                val nd = dist2[k] + c
                if (nd < dist2[q]) { dist2[q] = nd; prev[q] = k; queue += doubleArrayOf(nd, q.toDouble()) }
            }
        }
        if (prev[fi] < 0 && fi != si) return straight(start, finish, "No path found over the terrain: straight line.")
        val cells = ArrayList<Int>(); var c = fi
        while (c >= 0) { cells += c; if (c == si) break; c = prev[c] }
        cells.reverse()
        val raw = listOf(start) + cells.drop(1).dropLast(1).map { pos(it % nx, it / nx) } + finish
        val pts = Polyline.smooth(Polyline.resample(raw, cell), passes = 4)
        val share = onRun?.let { r -> cells.count { r[it] }.toDouble() / cells.size }
        val len = Polyline.length(pts)
        val note = buildString {
            append("Follows the terrain (1 m LiDAR / elevation data, ${"%.0f".format(java.util.Locale.US, cell)} m steps)")
            if (share != null) append(String.format(java.util.Locale.US, " · %.0f%% on mapped runs", share * 100))
        }
        return Route(pts, len, true, share, note)
    }

    private fun straight(a: Enu, b: Enu, note: String) = Route(listOf(a, b), hypot(b.east - a.east, b.north - a.north), false, null, note)

    /** Steepest gradient along a route (degrees), sampled every 2 m; null without terrain. */
    fun maxSlopeDeg(ground: Ground, pts: List<Enu>): Double? {
        if (pts.size < 2) return null
        val s = Polyline.resample(pts, 2.0)
        val hs = s.map { ground.heightAt(it) }
        if (hs.any { it == null }) return null
        return s.indices.drop(1).maxOf { i ->
            val d = hypot(s[i].east - s[i - 1].east, s[i].north - s[i - 1].north).coerceAtLeast(0.1)
            Math.toDegrees(atan(abs(hs[i]!! - hs[i - 1]!!) / d))
        }
    }
}
