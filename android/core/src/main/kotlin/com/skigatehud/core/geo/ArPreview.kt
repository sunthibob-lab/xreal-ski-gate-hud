package com.skigatehud.core.geo

import com.skigatehud.core.CameraPose
import com.skigatehud.core.SceneFrame
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Stationary AR preview of a planned course for optical see-through glasses: the red and blue
 * gates in true size and perspective, as seen from a chosen viewpoint on the real terrain,
 * drawn on pure black (black is transparent on the glasses' additive displays). Nothing else is
 * drawn: no terrain, no grid, no sky; the real mountain is what you see through the lenses.
 *
 * Tracking honesty: the virtual view direction is set by the user (drag) or not at all. The
 * gates are therefore HEAD-RELATIVE: turning your head turns the gates with it. They are not
 * world-locked, and they line up with the real slope only if you stand at the viewpoint and
 * face the stated bearing. [Tracking] says which case applies; nothing here claims more.
 */
object ArPreview {

    /** How the virtual camera follows the viewer. */
    enum class Tracking(val label: String, val explain: String) {
        HEAD_RELATIVE("Head-relative (not world-locked)",
            "The gates are fixed to the display. Turning your head moves them with you. Face the stated bearing from the viewpoint to line them up by eye."),
        PHONE_COMPASS("Phone-compass aimed (not world-locked)",
            "The view turns with the phone's compass (±10° or worse). The glasses' own head rotation is not used, so the gates still move with your head."),
    }

    /** Gates averaged for the default view direction. */
    const val AHEAD = 4

    data class Viewpoint(val label: String, val pos: Enu, val headingDeg: Double, val fromGps: Boolean = false, val accuracyM: Double? = null)

    /** A gate as seen from the viewpoint. Bearings are compass degrees; relative ones are from the view direction. */
    data class GateView(val index: Int, val distanceM: Double, val bearingDeg: Double, val relBearingDeg: Double,
                        val elevationDeg: Double, val hiddenBySlope: Boolean, val inView: Boolean)

    /**
     * Standard viewpoints: the start looking at gate 1, each gate looking at the next one, and
     * the finish looking back up the course. All on the real ground.
     */
    fun viewpoints(course: GeoCourse, projection: LocalProjection): List<Viewpoint> {
        val g = course.gates.map { projection.toLocal(it.point) }
        if (g.isEmpty()) return emptyList()
        val out = ArrayList<Viewpoint>()
        fun bearing(a: Enu, b: Enu) = (Math.toDegrees(atan2(b.east - a.east, b.north - a.north)) + 360) % 360
        // Face down the course: towards the middle of the next few gates (one gate alone sits off to the side).
        fun centroid(pts: List<Enu>) = Enu(pts.sumOf { it.east } / pts.size, pts.sumOf { it.north } / pts.size)
        course.start?.let { s -> val e = projection.toLocal(s); out += Viewpoint("Start", e, bearing(e, centroid(g.take(AHEAD)))) }
        g.forEachIndexed { i, e ->
            val ahead = g.drop(i + 1).take(AHEAD).ifEmpty { listOfNotNull(course.finish?.let(projection::toLocal)) }
            val h = if (ahead.isNotEmpty()) bearing(e, centroid(ahead)) else g.getOrNull(i - 1)?.let { bearing(it, e) } ?: 0.0
            out += Viewpoint("Gate ${i + 1}", e, h)
        }
        course.finish?.let { f -> val e = projection.toLocal(f); out += Viewpoint("Finish (looking up)", e, bearing(e, centroid(g.takeLast(AHEAD)))) }
        return out
    }

    /** True when the terrain blocks the straight line from [from] to [to] (heights relative to the ground model). */
    fun blocked(ground: Ground, from: Enu, fromH: Double, to: Enu, toH: Double, stepM: Double = 2.0): Boolean {
        val d = hypot(to.east - from.east, to.north - from.north)
        val n = (d / stepM).toInt()
        for (k in 1 until n) {
            val t = k.toDouble() / n
            val p = Enu(from.east + t * (to.east - from.east), from.north + t * (to.north - from.north))
            val h = ground.heightAt(p) ?: continue
            if (h > fromH + t * (toH - fromH) + 0.05) return true
        }
        return false
    }

    data class Result(val frame: SceneFrame, val gates: List<GateView>, val eyeHeightM: Double)

    /**
     * The scene from [eye] (on the ground, eyes [eyeHeightM] above it) looking towards [yawDeg]
     * (compass) and [pitchDeg] (up positive). Gates the slope hides are left out and reported.
     */
    fun build(course: GeoCourse, projection: LocalProjection, ground: Ground, eye: Enu, eyeHeightM: Double,
              yawDeg: Double, pitchDeg: Double, fovYDeg: Float, aspect: Float, stereoIpdM: Float = 0f): Result {
        val eyeGround = ground.heightAt(eye) ?: 0.0
        val eyeH = eyeGround + eyeHeightM
        val yaw = Math.toRadians(yawDeg); val pitch = Math.toRadians(pitchDeg)
        val fx = sin(yaw) * cos(pitch); val fn = cos(yaw) * cos(pitch); val fy = sin(pitch)
        val cam = CameraPose(LocalProjection.sceneX(eye), eyeH.toFloat(), LocalProjection.sceneZ(eye),
            (eye.east + fx * 10).toFloat(), (eyeH + fy * 10).toFloat(), (-(eye.north + fn * 10)).toFloat())
        val halfV = fovYDeg / 2.0
        val halfH = Math.toDegrees(kotlin.math.atan(kotlin.math.tan(Math.toRadians(halfV)) * aspect))
        val views = course.gates.mapIndexed { i, g ->
            val e = projection.toLocal(g.point)
            val gh = ground.heightAt(e) ?: 0.0
            val d = hypot(e.east - eye.east, e.north - eye.north)
            val b = (Math.toDegrees(atan2(e.east - eye.east, e.north - eye.north)) + 360) % 360
            var rel = b - yawDeg; while (rel > 180) rel -= 360; while (rel < -180) rel += 360
            val el = Math.toDegrees(atan2(gh + GeoSceneBuilder.POLE_M / 2 - eyeH, d))
            val hidden = d > 1.0 && blocked(ground, eye, eyeH, e, gh + GeoSceneBuilder.POLE_M)
            GateView(i, d, b, rel, el, hidden, kotlin.math.abs(rel) <= halfH && kotlin.math.abs(el - pitchDeg) <= halfV)
        }
        val skip = views.filter { it.hiddenBySlope }.map { it.index }.toSet()
        val frame = GeoSceneBuilder.build(course, projection, cam, GeoOverlay(realisticGates = true), fogEnd = 450f,
            fovYDeg = fovYDeg, hill = ground, terrain = null, seeThrough = true, skipGates = skip)
        return Result(frame.copy(stereoIpdM = stereoIpdM), views, eyeHeightM)
    }

    /** Vertical field of view of a display with [diagonalDeg] diagonal FOV and the given pixel aspect. */
    fun verticalFovDeg(diagonalDeg: Double, w: Int, h: Int): Double {
        val t = kotlin.math.tan(Math.toRadians(diagonalDeg / 2)) * h / hypot(w.toDouble(), h.toDouble())
        return Math.toDegrees(2 * kotlin.math.atan(t))
    }

    fun describe(v: GateView): String = String.format(Locale.US, "Gate %d: %.0f m, bearing %.0f°%s", v.index + 1, v.distanceM, v.bearingDeg,
        when { v.hiddenBySlope -> " · behind the slope"; !v.inView -> " · outside the view"; else -> "" })
}
