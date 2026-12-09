package com.skigatehud.core.geo

import kotlin.math.ceil
import kotlin.math.floor

/**
 * Elevation contour lines from real terrain (marching squares on a regular grid sampled from
 * the ground model), joined into polylines. Used to show elevation on the 3D mountain.
 */
object Contours {
    data class Line(val elevationM: Double, val points: List<Enu>)

    /**
     * Contours every [intervalM] metres within a square of [halfSizeM] around [center], sampled
     * every [cellM] metres. Cells with missing terrain produce no lines (nothing is guessed).
     */
    fun build(ground: TerrainGround, center: Enu, halfSizeM: Double, cellM: Double = 4.0, intervalM: Double = 5.0): List<Line> {
        val n = (2 * halfSizeM / cellM).toInt().coerceIn(2, 1200)
        val x0 = center.east - halfSizeM; val y0 = center.north - halfSizeM
        val h = Array(n + 1) { j -> DoubleArray(n + 1) { i -> ground.elevationAt(Enu(x0 + i * cellM, y0 + j * cellM)) ?: Double.NaN } }
        var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
        for (row in h) for (v in row) if (!v.isNaN()) { if (v < lo) lo = v; if (v > hi) hi = v }
        if (lo > hi) return emptyList()
        val out = ArrayList<Line>()
        var level = ceil(lo / intervalM) * intervalM
        while (level <= floor(hi / intervalM) * intervalM) {
            val segs = ArrayList<Pair<Long, Long>>()
            val pos = HashMap<Long, Enu>()
            // Edge keys: horizontal edge (i,j)-(i+1,j) = 2*(j*(n+1)+i), vertical (i,j)-(i,j+1) = that + 1.
            fun hKey(i: Int, j: Int) = 2L * (j.toLong() * (n + 1) + i)
            fun vKey(i: Int, j: Int) = hKey(i, j) + 1
            fun cross(key: Long, ax: Double, ay: Double, av: Double, bx: Double, by: Double, bv: Double) {
                if (key in pos) return
                val t = ((level - av) / (bv - av)).coerceIn(0.0, 1.0)
                pos[key] = Enu(x0 + (ax + t * (bx - ax)) * cellM, y0 + (ay + t * (by - ay)) * cellM)
            }
            for (j in 0 until n) for (i in 0 until n) {
                val a = h[j][i]; val b = h[j][i + 1]; val c = h[j + 1][i + 1]; val d = h[j + 1][i]
                if (a.isNaN() || b.isNaN() || c.isNaN() || d.isNaN()) continue
                // Edges: bottom (a-b), right (b-c), top (d-c), left (a-d).
                val e = ArrayList<Long>(4)
                if ((a >= level) != (b >= level)) { val k = hKey(i, j); cross(k, i.toDouble(), j.toDouble(), a, i + 1.0, j.toDouble(), b); e += k }
                if ((b >= level) != (c >= level)) { val k = vKey(i + 1, j); cross(k, i + 1.0, j.toDouble(), b, i + 1.0, j + 1.0, c); e += k }
                if ((d >= level) != (c >= level)) { val k = hKey(i, j + 1); cross(k, i.toDouble(), j + 1.0, d, i + 1.0, j + 1.0, c); e += k }
                if ((a >= level) != (d >= level)) { val k = vKey(i, j); cross(k, i.toDouble(), j.toDouble(), a, i.toDouble(), j + 1.0, d); e += k }
                if (e.size == 2) segs += e[0] to e[1]
                else if (e.size == 4) { segs += e[0] to e[1]; segs += e[2] to e[3] } // saddle: either pairing is a valid contour
            }
            out += join(segs).map { keys -> Line(level, keys.map { pos.getValue(it) }) }
            level += intervalM
        }
        return out
    }

    /** Chains segments that share an edge crossing into polylines. */
    private fun join(segs: List<Pair<Long, Long>>): List<List<Long>> {
        val adj = HashMap<Long, MutableList<Int>>()
        segs.forEachIndexed { k, (a, b) -> adj.getOrPut(a) { ArrayList(2) } += k; adj.getOrPut(b) { ArrayList(2) } += k }
        val used = BooleanArray(segs.size)
        val lines = ArrayList<List<Long>>()
        for (s in segs.indices) {
            if (used[s]) continue
            used[s] = true
            val line = ArrayDeque(listOf(segs[s].first, segs[s].second))
            fun extend(atEnd: Boolean) {
                while (true) {
                    val tip = if (atEnd) line.last() else line.first()
                    val next = adj[tip]?.firstOrNull { !used[it] } ?: return
                    used[next] = true
                    val (a, b) = segs[next]
                    val other = if (a == tip) b else a
                    if (atEnd) line.addLast(other) else line.addFirst(other)
                }
            }
            extend(true); extend(false)
            lines += line.toList()
        }
        return lines
    }
}
