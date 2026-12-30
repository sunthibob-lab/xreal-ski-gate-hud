package com.skigatehud.core

import kotlin.math.PI
import kotlin.math.sin

/**
 * An axis-aligned box to draw: centre, size, linear RGB colour and intensity.
 * Everything in the course (poles, panels, snow markers) is built from boxes,
 * which keeps the renderer trivial and the look clean.
 */
data class BoxItem(
    val cx: Float, val cy: Float, val cz: Float,
    val sx: Float, val sy: Float, val sz: Float,
    val r: Float, val g: Float, val b: Float,
    val intensity: Float,
    /** Rotation about the vertical axis (radians, counter-clockwise seen from above). */
    val yawRad: Float = 0f,
    /** Tilt of the box's local +X axis upward (radians), applied before [yawRad]: lays a line on a slope. */
    val tiltRad: Float = 0f,
    /** Turn about the box's own long (local +Y) axis, applied first; used to build round poles. */
    val spinRad: Float = 0f,
)

/** Camera pose and lens for one frame. */
data class CameraPose(
    val eyeX: Float, val eyeY: Float, val eyeZ: Float,
    val targetX: Float, val targetY: Float, val targetZ: Float,
    val upX: Float = 0f, val upY: Float = 1f, val upZ: Float = 0f,
)

data class SceneFrame(
    val camera: CameraPose,
    val boxes: List<BoxItem>,
    val fogStart: Float = SceneStyle.FOG_START,
    val fogEnd: Float = SceneStyle.FOG_END,
    val far: Float = SceneStyle.FAR,
    val fovYDeg: Float = SceneStyle.FOV_Y_DEG,
    /**
     * > 0: draw two side-by-side images (left eye in the left half) with the eyes this far apart,
     * for glasses switched to a side-by-side 3D mode. 0 = one image.
     */
    val stereoIpdM: Float = 0f,
    /** User calibration for see-through glasses (image shift, eye offset, horizon roll), or null. See [FrameProjection]. */
    val calibration: ArCalibration? = null,
)

/** Visual tuning shared by all renderers. */
object SceneStyle {
    const val FOV_Y_DEG = 30f
    const val NEAR = 0.1f
    const val FAR = 160f
    /** Distance range over which objects fade to black (= transparent on the glasses). */
    const val FOG_START = 55f
    const val FOG_END = 120f
    const val VIEW_AHEAD_M = 120.0
    const val EYE_HEIGHT = 1.5f  // crouched racing stance

    /** Slalom pole above the snow, metres (about a real slalom pole). */
    const val POLE_HEIGHT = 1.8f
    /**
     * Drawn pole diameter, metres. Real poles are about 3 cm; drawn at 7 cm so a pole 40 m away is
     * still about 2 px wide instead of under 1 px.
     */
    const val POLE_DIAMETER = 0.07f
    /**
     * The hinge at the base of each pole: a short dark block that stays upright; the pole pivots
     * at its top. Dark grey shows faintly (or not at all) on see-through glasses.
     */
    const val HINGE_HEIGHT = 0.14f
    const val HINGE_DIAMETER = 0.11f
    val HINGE = floatArrayOf(0.30f, 0.30f, 0.33f)
    /** The white band at the top of the next pole, metres. */
    const val CAP_HEIGHT = 0.22f
    /** Finish gate: two white poles and a banner (kept from the panel gates). */
    const val FINISH_POLE_HEIGHT = 3.2f
    const val FINISH_POLE_THICKNESS = 0.16f
    const val FINISH_BANNER_HEIGHT = 0.7f

    // Bright, saturated, high-contrast colours. Black renders transparent on XREAL glasses.
    val RED = floatArrayOf(1.0f, 0.10f, 0.08f)
    val BLUE = floatArrayOf(0.10f, 0.42f, 1.0f)
    val WHITE = floatArrayOf(0.95f, 0.95f, 0.95f)
    val FINISH_BANNER = floatArrayOf(1.0f, 0.82f, 0.10f)
    val SNOW_MARK = floatArrayOf(0.55f, 0.75f, 0.85f)

    fun colorOf(c: GateColor): FloatArray = when (c) {
        GateColor.RED -> RED
        GateColor.BLUE -> BLUE
        GateColor.FINISH -> WHITE
    }
}

/**
 * Converts a [TreadmillSnapshot] into a renderer-agnostic [SceneFrame].
 * World space: +X right, +Y up, the viewer looks towards −Z. Gates sit at z = −distance and the eye
 * moves along −Z (head-relative, no tracking): the scene is what a fixed viewer would see.
 */
object SceneBuilder {
    /**
     * Gates nearer to the eye than this are no longer drawn: closer, a whole gate would fill the
     * view and cover the HUD. A knocked pole is the exception (see [KNOCKED_POLE_CUT_M]).
     */
    const val NEAR_CUT_M = 1.5
    /** The knocked inside pole stays visible down to this distance from the eye. */
    const val KNOCKED_POLE_CUT_M = 0.4

    fun build(s: TreadmillSnapshot, animTimeSeconds: Double, hitZoneM: Double = TreadmillCourse.HIT_ZONE_M): SceneFrame {
        val d = s.distanceM
        val course = s.course
        // The eye sits HIT_ZONE_M behind the hit line, so a gate is hit (sound, flash, knock)
        // while it is still in front of you and visible.
        val eyeZ = -(d - hitZoneM)
        val camera = CameraPose(0f, SceneStyle.EYE_HEIGHT, eyeZ.toFloat(), 0f, 1.0f, (eyeZ - 20.0).toFloat())
        val ahead = minOf(SceneStyle.VIEW_AHEAD_M, TreadmillCourse.SPACING_M * TreadmillCourse.GATES_AHEAD + 1.0)
        val v = s.settings.approachMps

        val boxes = ArrayList<BoxItem>(64)
        addSnowMarkers(boxes, course, d - hitZoneM, ahead)

        val pulse = (0.85 + 0.15 * sin(animTimeSeconds * 2 * PI * 1.2)).toFloat()
        for (g in course.gates) {
            val fromEye = g.distanceM - d + hitZoneM
            if (fromEye < KNOCKED_POLE_CUT_M || fromEye > ahead) continue
            val hit = d >= g.distanceM
            val col = SceneStyle.colorOf(g.color)
            val x = g.centerX.toFloat(); val z = (-g.distanceM).toFloat()
            val outward = if (x < 0f) -1f else 1f
            if (!hit) {
                if (fromEye < NEAR_CUT_M) continue
                val isNext = s.nextGate?.index == g.index
                addPole(boxes, x, z, 0.0, outward, if (isNext) pulse else 0.82f, col, cap = isNext)
            } else {
                // The pole is hit: flash in its own colour and knock back on its base hinge.
                val sinceHit = (d - g.distanceM) / s.settings.approachMps
                val flash = GateHit.flash(sinceHit)
                addPole(boxes, x, z, GateHit.knockAngleDeg(sinceHit, GateHit.peakDegFor(g.index)), outward,
                    0.82f + GateHit.FLASH_BOOST * flash, GateHit.flashColor(g.color, flash), cap = false)
            }
        }
        val f = course.finish
        val finishFromEye = f.distanceM - d + hitZoneM
        if (finishFromEye in NEAR_CUT_M..ahead) addFinish(boxes, f)
        return SceneFrame(camera, boxes)
    }

    /**
     * One slalom pole at (x, z): a dark hinge block from the snow to [SceneStyle.HINGE_HEIGHT],
     * and the pole above it, pivoting at the hinge top, [deg] tipped away from the eye and towards
     * [outward] (0 = upright). The whole pole is [SceneStyle.POLE_HEIGHT] tall when upright. Round:
     * three square prisms turned 30° apart about their own axis make a 12-sided outline. With
     * [cap] its top [SceneStyle.CAP_HEIGHT] is white (the next gate).
     */
    fun addPole(out: MutableList<BoxItem>, x: Float, z: Float, deg: Double, outward: Float,
                intensity: Float, color: FloatArray, cap: Boolean) {
        val hinge = SceneStyle.HINGE_HEIGHT
        val len = SceneStyle.POLE_HEIGHT - hinge
        val bodyLen = if (cap) len - SceneStyle.CAP_HEIGHT else len
        roundRod(out, x, 0f, z, 0f, hinge, SceneStyle.HINGE_DIAMETER, 0.0, outward, SceneStyle.HINGE, 0.9f)
        roundRod(out, x, hinge, z, 0f, bodyLen, SceneStyle.POLE_DIAMETER, deg, outward, color, intensity)
        if (cap) roundRod(out, x, hinge, z, bodyLen, len, SceneStyle.POLE_DIAMETER * 1.05f, deg, outward, SceneStyle.WHITE, 1f)
    }

    /** A round rod from [from] to [to] metres along a pole pivoting at (x, y0, z) and tipped by [deg]. */
    private fun roundRod(out: MutableList<BoxItem>, x: Float, y0: Float, z: Float, from: Float, to: Float, dia: Float,
                         deg: Double, outward: Float, color: FloatArray, intensity: Float) {
        val (yaw, tilt) = knockAngles(deg, outward)
        val u = poleAxis(deg, outward)
        val mid = (from + to) / 2
        // A square of side s turned 0/30/60°: flats at s/2, corners at 0.71 s; s = 0.85 d averages d.
        val side = dia * 0.85f
        for (k in 0 until 3) {
            out += BoxItem(x + u[0] * mid, y0 + u[1] * mid, z + u[2] * mid, side, to - from, side,
                color[0], color[1], color[2], intensity, yawRad = yaw, tiltRad = tilt,
                spinRad = (k * PI / 6).toFloat())
        }
    }

    /** The finish: two tall white poles and a yellow banner, as before. */
    private fun addFinish(out: MutableList<BoxItem>, g: Gate) {
        val z = (-g.distanceM).toFloat(); val half = (g.widthM / 2).toFloat(); val cx = g.centerX.toFloat()
        val ph = SceneStyle.FINISH_POLE_HEIGHT; val t = SceneStyle.FINISH_POLE_THICKNESS; val bh = SceneStyle.FINISH_BANNER_HEIGHT
        val w = SceneStyle.WHITE; val b = SceneStyle.FINISH_BANNER
        for (side in floatArrayOf(-1f, 1f)) out += BoxItem(cx + side * half, ph / 2, z, t, ph, t, w[0], w[1], w[2], 0.95f)
        out += BoxItem(cx, ph - bh / 2 - 0.05f, z, half * 2 - t, bh, 0.04f, b[0], b[1], b[2], 0.95f * 0.9f)
    }

    /** Yaw and tilt of a pole tipped by [deg] away from the eye and towards [outward]. */
    private fun knockAngles(deg: Double, outward: Float): Pair<Float, Float> {
        if (deg == 0.0) return 0f to 0f
        val hx = outward * GateHit.OUTWARD_SHARE; val hz = -1.0
        val n = kotlin.math.sqrt(hx * hx + hz * hz)
        return kotlin.math.atan2(hz / n, -hx / n).toFloat() to Math.toRadians(deg).toFloat()
    }

    /** Unit vector along a pole tipped by [deg]: the box's local +Y axis (see [Mat4.boxModel]). */
    fun poleAxis(deg: Double, outward: Float): FloatArray {
        val (yaw, tilt) = knockAngles(deg, outward)
        return floatArrayOf(-kotlin.math.cos(yaw) * kotlin.math.sin(tilt), kotlin.math.cos(tilt), kotlin.math.sin(yaw) * kotlin.math.sin(tilt))
    }

    /** Faint dashes either side of the line give speed/parallax cues without clutter ([d] = eye position). */
    private fun addSnowMarkers(out: MutableList<BoxItem>, course: Course, d: Double, ahead: Double) {
        val spacing = 3.5
        var m = kotlin.math.floor(d / spacing) * spacing
        val end = d + ahead
        val c = SceneStyle.SNOW_MARK
        while (m < end) {
            if (m > d - 2) {
                val x = course.lateralAt(m).toFloat()
                for (side in floatArrayOf(-1f, 1f)) {
                    out += BoxItem(x + side * 3f, 0.02f, (-m).toFloat(), 0.12f, 0.04f, 1.6f,
                        c[0], c[1], c[2], 0.35f)
                }
            }
            m += spacing
        }
    }
}

/** CPU mirror of the fragment shader lighting so previews match the device. */
object SceneShading {
    // Light comes from above/behind the skier.
    private const val LX = 0.3f; private const val LY = 0.8f; private const val LZ = 0.52f

    fun fog(depth: Float): Float {
        val t = ((depth - SceneStyle.FOG_START) / (SceneStyle.FOG_END - SceneStyle.FOG_START)).coerceIn(0f, 1f)
        return 1f - t * t * (3 - 2 * t)
    }

    fun shade(nx: Float, ny: Float, nz: Float, depth: Float, intensity: Float): Float {
        val diffuse = maxOf(0f, nx * LX + ny * LY + nz * LZ)
        return (0.72f + 0.28f * diffuse) * intensity * fog(depth)
    }
}
