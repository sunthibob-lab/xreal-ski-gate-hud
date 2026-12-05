package com.skigatehud.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.random.Random

/** Gate colours. Slalom courses alternate red and blue; FINISH marks the finish arch. */
enum class GateColor { RED, BLUE, FINISH }

/** Difficulty presets. All distances in metres, speeds in km/h. */
enum class CourseLevel(
    val displayName: String,
    val gateCount: Int,
    val gateSpacingM: Double,
    val lateralOffsetM: Double,
    val gateWidthM: Double,
    val defaultSpeedKmh: Double,
    val minSpeedKmh: Double,
    val maxSpeedKmh: Double,
) {
    BEGINNER("Beginner", gateCount = 12, gateSpacingM = 16.0, lateralOffsetM = 2.0, gateWidthM = 4.5,
        defaultSpeedKmh = 25.0, minSpeedKmh = 10.0, maxSpeedKmh = 45.0),
    ADVANCED("Advanced", gateCount = 24, gateSpacingM = 11.0, lateralOffsetM = 3.6, gateWidthM = 3.5,
        defaultSpeedKmh = 45.0, minSpeedKmh = 20.0, maxSpeedKmh = 90.0);

    fun next(): CourseLevel = entries[(ordinal + 1) % entries.size]
}

/**
 * One gate: two vertical poles [widthM] apart, centred on [centerX], with a
 * horizontal panel between them. [distanceM] is measured along the course from
 * the start line.
 */
data class Gate(
    val index: Int,
    val distanceM: Double,
    val centerX: Double,
    val widthM: Double,
    val color: GateColor,
)

/** An immutable course: ordered gates plus a finish arch. */
class Course(val level: CourseLevel, val gates: List<Gate>, val finish: Gate) {

    /** Distance at which the run is complete (skier passes the finish arch). */
    val lengthM: Double get() = finish.distanceM

    /**
     * Lateral position of the ideal racing line at [distanceM]. The line goes
     * through every gate centre and eases between them (cosine interpolation),
     * producing the left/right weave of a slalom run.
     */
    fun lateralAt(distanceM: Double): Double {
        val points = gates + finish
        if (distanceM <= 0.0) return 0.0
        var prevD = 0.0
        var prevX = 0.0
        for (g in points) {
            if (distanceM <= g.distanceM) {
                val t = (distanceM - prevD) / (g.distanceM - prevD)
                val eased = (1 - cos(t * PI)) / 2
                return prevX + (g.centerX - prevX) * eased
            }
            prevD = g.distanceM
            prevX = g.centerX
        }
        return finish.centerX
    }

    companion object {
        /** First gate sits this far after the start so the skier sees it approach. */
        const val LEAD_IN_M = 25.0

        fun generate(level: CourseLevel, seed: Long = 7L): Course {
            val rnd = Random(seed)
            val gates = (0 until level.gateCount).map { i ->
                val side = if (i % 2 == 0) -1.0 else 1.0
                val jitter = (rnd.nextDouble() - 0.5) * 0.6 * level.lateralOffsetM
                val spacingJitter = (rnd.nextDouble() - 0.5) * 0.25 * level.gateSpacingM
                Gate(
                    index = i,
                    distanceM = LEAD_IN_M + i * level.gateSpacingM + if (i == 0) 0.0 else spacingJitter,
                    centerX = side * level.lateralOffsetM + jitter,
                    widthM = level.gateWidthM,
                    color = if (i % 2 == 0) GateColor.RED else GateColor.BLUE,
                )
            }
            val finish = Gate(
                index = level.gateCount,
                distanceM = gates.last().distanceM + level.gateSpacingM * 1.6,
                centerX = 0.0,
                widthM = 7.0,
                color = GateColor.FINISH,
            )
            return Course(level, gates, finish)
        }
    }
}
