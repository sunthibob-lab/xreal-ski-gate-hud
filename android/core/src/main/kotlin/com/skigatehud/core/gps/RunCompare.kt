package com.skigatehud.core.gps

/** One saved run as the history screen lists it. Everything comes from recorded GPS points. */
data class RunSummary(
    val id: String,
    val name: String,
    val startTimeMs: Long,
    val hill: String?,
    val courseName: String?,
    val stats: RunStats,
) {
    companion object {
        fun of(id: String, run: RecordedRun) = RunSummary(id, run.name, run.startTimeMs, run.hill, run.courseName, RunStats.of(run))
    }
}

/** Difference [b] minus [a] for each number, or null when either run lacks it. */
data class RunDelta(
    val durationS: Double,
    val distanceM: Double,
    val maxSpeedKmh: Double?,
    val avgSpeedKmh: Double?,
    val descentM: Double?,
    /** True when either run had too few good fixes: the comparison is not trustworthy. */
    val lowConfidence: Boolean,
) {
    companion object {
        fun of(a: RunStats, b: RunStats): RunDelta {
            fun d(x: Double?, y: Double?) = if (x != null && y != null) y - x else null
            return RunDelta(
                durationS = b.durationSeconds - a.durationSeconds,
                distanceM = b.distanceM - a.distanceM,
                maxSpeedKmh = d(a.maxSpeedKmh, b.maxSpeedKmh),
                avgSpeedKmh = d(a.avgSpeedKmh, b.avgSpeedKmh),
                descentM = d(a.totalDescentM, b.totalDescentM),
                lowConfidence = a.lowConfidence || b.lowConfidence,
            )
        }
    }
}

/** Personal bests over runs with trustworthy GPS ([RunStats.lowConfidence] runs are left out). */
data class PersonalBests(
    val maxSpeed: RunSummary?,
    val avgSpeed: RunSummary?,
    val distance: RunSummary?,
    val descent: RunSummary?,
    /** Runs left out because their GPS was too poor. */
    val excluded: Int,
) {
    companion object {
        fun of(runs: List<RunSummary>): PersonalBests {
            val ok = runs.filter { !it.stats.lowConfidence }
            return PersonalBests(
                maxSpeed = ok.filter { it.stats.maxSpeedKmh != null }.maxByOrNull { it.stats.maxSpeedKmh!! },
                avgSpeed = ok.filter { it.stats.avgSpeedKmh != null }.maxByOrNull { it.stats.avgSpeedKmh!! },
                distance = ok.filter { it.stats.distanceM > 0 }.maxByOrNull { it.stats.distanceM },
                descent = ok.filter { it.stats.totalDescentM != null }.maxByOrNull { it.stats.totalDescentM!! },
                excluded = runs.size - ok.size,
            )
        }

        /**
         * Chronological series of one metric for a progress chart: (start time, value) for runs
         * with trustworthy GPS that have the value.
         */
        fun series(runs: List<RunSummary>, metric: (RunStats) -> Double?): List<Pair<Long, Double>> =
            runs.filter { !it.stats.lowConfidence }.sortedBy { it.startTimeMs }
                .mapNotNull { r -> metric(r.stats)?.let { r.startTimeMs to it } }
    }
}
