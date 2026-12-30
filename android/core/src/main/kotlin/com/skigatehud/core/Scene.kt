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
    const val EYE_HEIGHT = 1.5f  // crouched racing stance; below the gate panel

    const val POLE_HEIGHT = 2.4f
    const val POLE_THICKNESS = 0.16f
    const val PANEL_HEIGHT = 0.4f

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
     * view and cover the HUD. The knocked pole is the exception (see [KNOCKED_POLE_CUT_M]).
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
            val sinceHit = if (hit) (d - g.distanceM) / v else -1.0
            if (!hit) {
                if (fromEye < NEAR_CUT_M) continue
                val isNext = s.nextGate?.index == g.index
                addGate(boxes, g, if (isNext) pulse else 0.82f, SceneStyle.colorOf(g.color), SceneStyle.colorOf(g.color))
                if (isNext) addTargetBar(boxes, g)
            } else {
                val flash = GateHit.flash(sinceHit)
                val col = GateHit.flashColor(g.color, flash)
                val intensity = 0.82f + GateHit.FLASH_BOOST * flash
                addGate(boxes, g, intensity, col, col,
                    knockDeg = GateHit.knockAngleDeg(sinceHit, GateHit.peakDegFor(g.index)),
                    flutterM = GateHit.flutterM(sinceHit).toFloat(),
                    onlyKnockedPole = fromEye < NEAR_CUT_M)
            }
        }
        val f = course.finish
        val finishFromEye = f.distanceM - d + hitZoneM
        if (finishFromEye in NEAR_CUT_M..ahead) {
            addGate(boxes, f, 0.95f, SceneStyle.WHITE, SceneStyle.FINISH_BANNER, poleHeight = 3.2f, panelHeight = 0.7f)
        }
        return SceneFrame(camera, boxes)
    }

    /**
     * A gate: two poles and a panel between them near the top. With [knockDeg] ≠ 0 the inside pole
     * (the one nearer the centre line, which you would hit) is tipped on a hinge at its base, away
     * from you and outward, and the panel's inside end swings with it.
     */
    private fun addGate(
        out: MutableList<BoxItem>, g: Gate, intensity: Float,
        poleColor: FloatArray, panelColor: FloatArray,
        poleHeight: Float = SceneStyle.POLE_HEIGHT, panelHeight: Float = SceneStyle.PANEL_HEIGHT,
        knockDeg: Double = 0.0, flutterM: Float = 0f, onlyKnockedPole: Boolean = false,
    ) {
        val z = (-g.distanceM).toFloat()
        val half = (g.widthM / 2).toFloat()
        val cx = g.centerX.toFloat()
        val t = SceneStyle.POLE_THICKNESS
        val outward = if (cx < 0f) -1f else 1f
        val innerX = cx - outward * half
        val outerX = cx + outward * half
        val panelY = poleHeight - panelHeight / 2 - 0.05f
        val knocked = (knockDeg != 0.0 || flutterM != 0f) && g.color != GateColor.FINISH
        if (knocked) out += hingedPole(innerX, z, poleHeight, t, knockDeg, outward, poleColor, intensity)
        if (onlyKnockedPole) return
        if (!knocked) out += BoxItem(innerX, poleHeight / 2, z, t, poleHeight, t, poleColor[0], poleColor[1], poleColor[2], intensity)
        out += BoxItem(outerX, poleHeight / 2, z, t, poleHeight, t, poleColor[0], poleColor[1], poleColor[2], intensity)
        if (!knocked) {
            out += BoxItem(cx, panelY, z, half * 2 - t, panelHeight, 0.04f,
                panelColor[0], panelColor[1], panelColor[2], intensity * 0.9f)
            return
        }
        // Panel from the outside pole (fixed) to the same height along the tipped inside pole, in two
        // halves whose shared middle moves up and down: the flutter. Both ends stay on the poles.
        val u = poleAxis(knockDeg, outward)
        val ax = outerX; val ay = panelY; val az = z
        val bx = innerX + u[0] * panelY; val by = u[1] * panelY; val bz = z + u[2] * panelY
        val mx = (ax + bx) / 2; val my = (ay + by) / 2 + flutterM; val mz = (az + bz) / 2
        out += segment(ax, ay, az, mx, my, mz, t / 2, panelHeight, panelColor, intensity * 0.9f)
        out += segment(bx, by, bz, mx, my, mz, t / 2, panelHeight, panelColor, intensity * 0.9f)
    }

    /**
     * A flat panel piece of [height] from pole point a to the panel's middle m: trimmed by [trim]
     * at the pole end, and 2 cm past the middle so the two halves overlap without a gap.
     */
    private fun segment(ax: Float, ay: Float, az: Float, mx: Float, my: Float, mz: Float, trim: Float,
                        height: Float, color: FloatArray, intensity: Float): BoxItem {
        val dx = mx - ax; val dy = my - ay; val dz = mz - az
        val len = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
        val ux = dx / len; val uy = dy / len; val uz = dz / len
        val start = trim; val end = len + 0.02f
        val c = (start + end) / 2
        val tilt = kotlin.math.asin(uy.coerceIn(-1f, 1f))
        val yaw = kotlin.math.atan2(-uz, ux)
        return BoxItem(ax + ux * c, ay + uy * c, az + uz * c, end - start, height, 0.04f,
            color[0], color[1], color[2], intensity, yawRad = yaw, tiltRad = tilt)
    }

    /** Yaw and tilt of a pole tipped by [deg] away from the eye and towards [outward]. */
    private fun knockAngles(deg: Double, outward: Float): Pair<Float, Float> {
        val hx = outward * GateHit.OUTWARD_SHARE; val hz = -1.0
        val n = kotlin.math.sqrt(hx * hx + hz * hz)
        return kotlin.math.atan2(hz / n, -hx / n).toFloat() to Math.toRadians(deg).toFloat()
    }

    /** Unit vector along a pole tipped by [deg]: the box's local +Y axis (see [Mat4.boxModel]). */
    fun poleAxis(deg: Double, outward: Float): FloatArray {
        val (yaw, tilt) = knockAngles(deg, outward)
        return floatArrayOf(-kotlin.math.cos(yaw) * kotlin.math.sin(tilt), kotlin.math.cos(tilt), kotlin.math.sin(yaw) * kotlin.math.sin(tilt))
    }

    /** A pole of [height] hinged at (x, 0, z), tipped by [deg] away from the eye (−Z) and slightly outward. */
    fun hingedPole(x: Float, z: Float, height: Float, thick: Float, deg: Double, outward: Float,
                   color: FloatArray, intensity: Float): BoxItem {
        val (yaw, tilt) = knockAngles(deg, outward)
        val u = poleAxis(deg, outward)
        return BoxItem(x + u[0] * height / 2, u[1] * height / 2, z + u[2] * height / 2, thick, height, thick,
            color[0], color[1], color[2], intensity, yawRad = yaw, tiltRad = tilt)
    }

    /** Thin white bar above the next gate's panel: an unambiguous "this one" cue. */
    private fun addTargetBar(out: MutableList<BoxItem>, g: Gate) {
        val w = SceneStyle.WHITE
        out += BoxItem(g.centerX.toFloat(), SceneStyle.POLE_HEIGHT + 0.12f, (-g.distanceM).toFloat(),
            g.widthM.toFloat() + 0.3f, 0.1f, 0.1f, w[0], w[1], w[2], 1f)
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
