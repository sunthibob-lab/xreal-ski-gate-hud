package com.skigatehud.core.gps

/** Post-run statistics, derived only from recorded GPS points. */
data class RunStats(
    val durationSeconds: Double,
    val movingSeconds: Double,
    val distanceM: Double,
    val maxSpeedKmh: Double?,
    val avgSpeedKmh: Double?,
    val avgMovingSpeedKmh: Double?,
    /** Highest minus lowest altitude of usable fixes. GPS altitude is roughly ±2-3× the horizontal error. */
    val verticalRangeM: Double?,
    /** Sum of descents, ignoring changes under [ALT_HYSTERESIS_M]. */
    val totalDescentM: Double?,
    val pointCount: Int,
    val usablePointCount: Int,
    val medianAccuracyM: Double?,
    val worstAccuracyM: Double?,
) {
    val usablePercent: Double get() = if (pointCount == 0) 0.0 else 100.0 * usablePointCount / pointCount
    /** True when too few fixes were good enough for the statistics to be trusted. */
    val lowConfidence: Boolean get() = pointCount == 0 || usablePercent < 70.0

    companion object {
        const val ALT_HYSTERESIS_M = 5.0

        fun of(run: RecordedRun): RunStats {
            val pts = run.points
            // Distance and moving time: replay the same filter the live recorder used.
            val acc = DistanceAccumulator()
            var lastSeg = -1
            val estimator = SpeedEstimator()
            val speeds = ArrayList<Double>()
            for (p in pts) {
                if (p.segment != lastSeg) { acc.breakSegment(); estimator.reset(); lastSeg = p.segment }
                val est = if (p.speedMps != null) SpeedEstimate(p.speedMps, p.speedSource) else estimator.update(p.fix)
                if (p.speedMps != null) estimator.update(p.fix)
                acc.add(p.fix, est)
                if (p.fix.isUsable()) est.mps?.let { speeds += it }
            }
            val duration = run.activeSeconds ?: pts.groupBy { it.segment }.values.sumOf { seg ->
                (seg.last().fix.timeMs - seg.first().fix.timeMs) / 1000.0
            }
            val usable = pts.filter { it.fix.isUsable() }
            val accs = pts.mapNotNull { it.fix.accuracyM }.sorted()
            val alts = usable.mapNotNull { it.fix.altitudeM }
            var descent: Double? = null
            if (alts.size >= 2) {
                var ref = alts.first(); var total = 0.0
                for (a in alts) {
                    if (a < ref - ALT_HYSTERESIS_M) { total += ref - a; ref = a }
                    else if (a > ref + ALT_HYSTERESIS_M) ref = a
                }
                descent = total
            }
            val dist = acc.distanceM
            return RunStats(
                durationSeconds = duration,
                movingSeconds = acc.movingSeconds,
                distanceM = dist,
                maxSpeedKmh = speeds.maxOrNull()?.times(3.6),
                avgSpeedKmh = if (duration > 0 && usable.isNotEmpty()) dist / duration * 3.6 else null,
                avgMovingSpeedKmh = if (acc.movingSeconds > 0) dist / acc.movingSeconds * 3.6 else null,
                verticalRangeM = if (alts.size >= 2) alts.max() - alts.min() else null,
                totalDescentM = descent,
                pointCount = pts.size,
                usablePointCount = usable.size,
                medianAccuracyM = if (accs.isEmpty()) null else accs[accs.size / 2],
                worstAccuracyM = accs.lastOrNull(),
            )
        }
    }
}
