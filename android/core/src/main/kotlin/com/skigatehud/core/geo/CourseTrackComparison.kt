package com.skigatehud.core.geo

import com.skigatehud.core.gps.RecordedRun
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * After the run: how close the recorded GPS track came to each gate of a course.
 *
 * Both sides of the comparison carry errors: the track has the receiver's accuracy at that
 * moment, a surveyed gate has its survey uncertainty, and a map-estimated gate has an unknown one.
 * The result therefore never says a gate was "passed" or "missed". It reports the closest approach,
 * the side of the gate the track was on, and whether that side is clear of the combined error.
 */
object CourseTrackComparison {
    /** Fixes worse than this are left out of the comparison. */
    const val MAX_FIX_ACCURACY_M = 20.0
    /** Farther than this from the track: the run did not come near the gate. */
    const val NEAR_M = 40.0
    /** Side counts as clear when the sideways offset exceeds this many times the combined error. */
    const val CLEAR_FACTOR = 2.0

    enum class Side { LEFT, RIGHT }

    data class GateResult(
        val index: Int,
        val gate: GeoGate,
        /** Closest approach of the track, metres, or null if the track never came within [NEAR_M]. */
        val closestM: Double?,
        /** Signed sideways offset from the gate, + = right of it facing down the course. */
        val lateralM: Double?,
        val side: Side?,
        /** Receiver accuracy (68 %) at the closest approach. */
        val trackAccuracyM: Double?,
        /** sqrt(track² + gate²); null when the gate's own error is unknown (map estimate). */
        val combinedM: Double?,
        /** Time from the first track point to the closest approach, seconds. */
        val atS: Double?,
    ) {
        val sideClear: Boolean get() = lateralM != null && combinedM != null && abs(lateralM) > CLEAR_FACTOR * combinedM

        fun describe(): String = when {
            closestM == null -> "track not within ${NEAR_M.toInt()} m"
            else -> String.format(Locale.US, "%.1f m %s", closestM, side?.name?.lowercase() ?: "") +
                (combinedM?.let { String.format(Locale.US, " · error ±%.1f m", it) } ?: " · error unknown (map estimate)") +
                when {
                    combinedM == null -> " · side not certain"
                    sideClear -> " · side clear"
                    else -> " · within error: side not certain"
                }
        }
    }

    data class Result(
        val gates: List<GateResult>,
        val usedFixes: Int,
        val droppedFixes: Int,
        /** True when the closest approaches happen in course order. */
        val inOrder: Boolean,
        /** Median time between the fixes used, seconds (null with fewer than two). */
        val fixIntervalS: Double? = null,
    ) {
        val reached get() = gates.count { it.closestM != null }

        /**
         * Time from gate 1 to the last gate, seconds, ESTIMATED from GPS: the moments of closest
         * approach. Only when the track came near every gate, in course order. Its uncertainty is
         * about one GPS fix interval ([fixIntervalS]) at each end.
         */
        val courseTimeS: Double? get() {
            if (gates.size < 2 || !inOrder || gates.any { it.atS == null }) return null
            return gates.last().atS!! - gates.first().atS!!
        }
        val sideClear get() = gates.count { it.sideClear }

        fun summary(): String = buildString {
            append("$reached of ${gates.size} gates within ${NEAR_M.toInt()} m of the track")
            append(" · side clear of GPS error at $sideClear")
            if (!inOrder && reached > 1) append(" · closest points NOT in course order")
            append(String.format(Locale.US, " · %d fixes used, %d left out (worse than ±%.0f m or no accuracy)", usedFixes, droppedFixes, MAX_FIX_ACCURACY_M))
        }
    }

    fun compare(course: GeoCourse, run: RecordedRun): Result {
        val proj = course.projection(run.points.firstOrNull()?.fix?.point) ?: return Result(emptyList(), 0, 0, true)
        val good = run.points.filter { it.fix.accuracyM?.let { a -> a <= MAX_FIX_ACCURACY_M } == true }
        val t0 = run.points.firstOrNull()?.fix?.elapsedNanos ?: 0L
        data class P(val e: Enu, val acc: Double, val t: Double, val seg: Int)
        val pts = good.map { P(proj.toLocal(it.fix.point), it.fix.accuracyM!!, (it.fix.elapsedNanos - t0) / 1e9, it.segment) }

        val results = course.gates.mapIndexed { i, g ->
            val ge = proj.toLocal(g.point)
            var best = Double.MAX_VALUE; var bx = 0.0; var by = 0.0; var bAcc = 0.0; var bT = 0.0
            fun consider(x: Double, y: Double, acc: Double, t: Double) {
                val d = hypot(x - ge.east, y - ge.north)
                if (d < best) { best = d; bx = x; by = y; bAcc = acc; bT = t }
            }
            if (pts.size == 1) consider(pts[0].e.east, pts[0].e.north, pts[0].acc, pts[0].t)
            for ((a, b) in pts.zipWithNext()) {
                if (a.seg != b.seg) { consider(a.e.east, a.e.north, a.acc, a.t); continue }
                val dx = b.e.east - a.e.east; val dy = b.e.north - a.e.north
                val l2 = dx * dx + dy * dy
                val u = if (l2 < 1e-9) 0.0 else (((ge.east - a.e.east) * dx + (ge.north - a.e.north) * dy) / l2).coerceIn(0.0, 1.0)
                consider(a.e.east + u * dx, a.e.north + u * dy, a.acc + u * (b.acc - a.acc), a.t + u * (b.t - a.t))
            }
            if (best > NEAR_M) GateResult(i, g, null, null, null, null, null, null)
            else {
                // Course direction at the gate as a unit vector (east, north); right = (n, -e).
                val dir = Math.toRadians(course.directionDeg(i))
                val fe = sin(dir); val fn = cos(dir)
                val lateral = (bx - ge.east) * fn - (by - ge.north) * fe
                val gateErr: Double? = when (g.source) {
                    GateSource.SURVEYED -> g.survey?.uncertaintyM
                    GateSource.PLANNED -> 0.0 // comparing with the plan itself
                    GateSource.MAP_ESTIMATE -> null
                }
                GateResult(i, g, best, lateral, if (lateral >= 0) Side.RIGHT else Side.LEFT, bAcc,
                    gateErr?.let { sqrt(bAcc * bAcc + it * it) }, bT)
            }
        }
        val times = results.mapNotNull { it.atS }
        val gaps = pts.zipWithNext().map { (a, b) -> b.t - a.t }.filter { it > 0 }.sorted()
        return Result(results, pts.size, run.points.size - pts.size, times.zipWithNext().all { (a, b) -> b >= a },
            gaps.getOrNull(gaps.size / 2))
    }
}

/** Best gate-1-to-last-gate times on one course, from recorded runs (GPS estimates, never invented). */
object CourseTimes {
    data class Entry(val runId: String, val runName: String, val startTimeMs: Long, val timeS: Double, val uncertaintyS: Double?) {
        fun describe(): String = String.format(Locale.US, "%.1f s", timeS) + (uncertaintyS?.let { String.format(Locale.US, " ±%.1f s", it) } ?: "")
    }

    /** One entry per run that came near every gate of [course] in order, fastest first. */
    fun of(course: GeoCourse, runs: List<Pair<String, RecordedRun>>): List<Entry> = runs.mapNotNull { (id, run) ->
        val r = CourseTrackComparison.compare(course, run)
        r.courseTimeS?.let { Entry(id, run.name, run.startTimeMs, it, r.fixIntervalS) }
    }.sortedBy { it.timeS }
}
