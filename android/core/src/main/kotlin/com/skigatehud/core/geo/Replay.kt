package com.skigatehud.core.geo

import com.skigatehud.core.gps.RecordedRun
import kotlin.math.atan2
import kotlin.math.hypot

/** Position of a replayed run at one moment. */
data class ReplayState(val timeS: Double, val pos: Enu, val headingDeg: Double, val speedKmh: Double?, val index: Int)

/**
 * Plays a recorded run back on its own timeline (pauses removed): segments are
 * concatenated so replay time matches the run's active time.
 */
class ReplayTrack(run: RecordedRun, val projection: LocalProjection) {
    private val times: DoubleArray
    private val pos: List<Enu>
    private val speeds: List<Double?>
    val durationS: Double

    init {
        val pts = run.points
        require(pts.isNotEmpty()) { "Run has no points" }
        val t = DoubleArray(pts.size)
        var offset = 0.0
        for (i in pts.indices) {
            if (i > 0) {
                val dt = (pts[i].fix.timeMs - pts[i - 1].fix.timeMs) / 1000.0
                offset += if (pts[i].segment != pts[i - 1].segment) 0.0 else dt.coerceAtLeast(0.0)
            }
            t[i] = offset
        }
        times = t
        pos = pts.map { projection.toLocal(it.fix.point) }
        speeds = pts.map { p -> (p.speedMps ?: p.fix.speedMps)?.times(3.6) }
        durationS = t.last()
    }

    val samples: List<TrackSample> get() = pos.indices.map { TrackSample(pos[it], speeds[it]) }

    fun at(timeS: Double): ReplayState {
        val t = timeS.coerceIn(0.0, durationS)
        var hi = times.indexOfFirst { it >= t }.let { if (it < 0) times.size - 1 else it }
        if (hi == 0) hi = minOf(1, times.size - 1)
        val lo = (hi - 1).coerceAtLeast(0)
        val span = times[hi] - times[lo]
        val f = if (span > 0) (t - times[lo]) / span else 0.0
        val p = Enu(pos[lo].east + (pos[hi].east - pos[lo].east) * f, pos[lo].north + (pos[hi].north - pos[lo].north) * f)
        return ReplayState(t, p, headingAround(lo), speeds[hi] ?: speeds[lo], lo)
    }

    /** Heading from a few metres of track around index [i] (smooths GPS zig-zag). */
    private fun headingAround(i: Int): Double {
        var a = i; var b = i
        while (a > 0 && dist(a, i) < 4) a--
        while (b < pos.size - 1 && dist(i, b) < 6) b++
        if (a == b) return 0.0
        val de = pos[b].east - pos[a].east; val dn = pos[b].north - pos[a].north
        return Geo.normalizeDeg(Math.toDegrees(atan2(de, dn)))
    }

    private fun dist(a: Int, b: Int) = hypot(pos[a].east - pos[b].east, pos[a].north - pos[b].north)
}
