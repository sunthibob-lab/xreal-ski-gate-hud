package com.skigatehud.core.glasses

import kotlin.math.atan
import kotlin.math.hypot

/**
 * Numbers for the see-through display test.
 *
 * The XREAL Air 2 is an optical see-through display: black pixels emit no light, so the real
 * world shows through them. The test draws two real-size slalom poles on pure black.
 */
object SeeThroughSpec {
    /** Slalom pole: 27 mm round tube, 1.80 m above the snow. */
    const val POLE_DIAMETER_M = 0.027
    const val POLE_HEIGHT_M = 1.80
    const val POLE_GAP_M = 1.0
    val DISTANCES_M = doubleArrayOf(3.0, 5.0, 8.0, 12.0)
    const val DEFAULT_DISTANCE = 1

    /** XREAL's published Air 2 figures: 46° diagonal field of view, 1920 × 1080 per eye. */
    const val AIR2_DIAGONAL_FOV_DEG = 46.0

    /** Vertical field of view of a display with [diagonalDeg] diagonal FOV and the given pixel aspect. */
    fun verticalFovDeg(diagonalDeg: Double, w: Int, h: Int): Double {
        val t = kotlin.math.tan(Math.toRadians(diagonalDeg / 2)) * h / hypot(w.toDouble(), h.toDouble())
        return Math.toDegrees(2 * atan(t))
    }

    fun angularSizeDeg(sizeM: Double, distanceM: Double) = Math.toDegrees(2 * atan(sizeM / (2 * distanceM)))

    /**
     * Pixels per degree if a [w] × [h] image fills the Air 2's whole view (presentation display,
     * or full-screen in mirror mode). An assumption, stated as such in the UI.
     */
    fun pixelsPerDegree(w: Int, h: Int) = hypot(w.toDouble(), h.toDouble()) / AIR2_DIAGONAL_FOV_DEG

    enum class Visible(val label: String) {
        BOTH("red + blue"), RED("red only"), BLUE("blue only"), NONE("none (blank frame)");
        fun next() = values()[(ordinal + 1) % values().size]
    }

    /** Result of counting the pixels of a rendered test frame. */
    data class PixelCheck(val total: Int, val pureBlack: Int, val nonBlackOutsidePoles: Int) {
        val blackShare get() = if (total == 0) 0.0 else pureBlack.toDouble() / total
        /** Everything that is not a pole is exactly (0,0,0): nothing opaque behind the poles. */
        val passed get() = total > 0 && nonBlackOutsidePoles == 0
    }
}
