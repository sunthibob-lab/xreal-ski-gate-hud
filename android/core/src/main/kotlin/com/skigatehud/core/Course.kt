package com.skigatehud.core

import kotlin.math.PI
import kotlin.math.cos

/** Gate colours. Slalom courses alternate red and blue; FINISH marks the end of a set. */
enum class GateColor { RED, BLUE, FINISH }

/**
 * One gate. Slalom gates are drawn as a single turning pole at [centerX] (metres, − = left of
 * the viewer, + = right); [widthM] is used only for the finish gate (two poles and a banner). [distanceM] is how far ahead of the
 * viewer the gate starts; on the treadmill the gates move towards the viewer, the viewer does not move.
 */
data class Gate(
    val index: Int,
    val distanceM: Double,
    val centerX: Double,
    val widthM: Double,
    val color: GateColor,
)

/** An immutable set of gates plus a finish arch. */
class Course(val gates: List<Gate>, val finish: Gate) {

    /** Distance at which the set is complete (the finish arch has reached the viewer). */
    val lengthM: Double get() = finish.distanceM

    /**
     * Lateral position of a line through every gate centre at [distanceM], eased between gates
     * (cosine interpolation): the left/right weave drawn as faint markers.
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
}
