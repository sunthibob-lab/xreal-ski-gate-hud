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
    /** Optional real terrain surface, drawn under the boxes. */
    val terrain: com.skigatehud.core.geo.TerrainMesh? = null,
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
 * Converts a [RunSnapshot] into a renderer-agnostic [SceneFrame].
 * World space: +X right, +Y up, skier travels towards -Z; course distance d maps to z = -d.
 */
object SceneBuilder {

    fun build(s: RunSnapshot, animTimeSeconds: Double): SceneFrame {
        val d = s.distanceM
        val course = s.course

        // Camera rides with the skier; the look-ahead point follows the skier's
        // heading (lateral vs forward speed), so steering visibly turns the view.
        val eyeX = s.lateralM.toFloat()
        val forward = kotlin.math.max(s.speedKmh / 3.6, 1.0)
        val headingTan = (s.lateralVelocityMps / forward).coerceIn(-1.0, 1.0)
        val aheadX = (s.lateralM + headingTan * 20.0 * 0.6).toFloat()
        val camera = CameraPose(
            eyeX, SceneStyle.EYE_HEIGHT, (-d).toFloat(),
            aheadX, 1.0f, (-(d + 20.0)).toFloat(),
        )

        val boxes = ArrayList<BoxItem>(128)
        addSnowMarkers(boxes, course, d)

        val pulse = (0.85 + 0.15 * sin(animTimeSeconds * 2 * PI * 1.2)).toFloat()
        for (g in course.gates) {
            val rel = g.distanceM - d
            if (rel < -3.0 || rel > SceneStyle.VIEW_AHEAD_M) continue
            val isNext = s.nextGate?.index == g.index
            addGate(boxes, g, if (isNext) pulse else 0.82f, SceneStyle.colorOf(g.color), SceneStyle.colorOf(g.color))
            if (isNext) addTargetBar(boxes, g)
        }
        val f = course.finish
        if (f.distanceM - d in -3.0..SceneStyle.VIEW_AHEAD_M) {
            addGate(boxes, f, 0.95f, SceneStyle.WHITE, SceneStyle.FINISH_BANNER, poleHeight = 3.2f, panelHeight = 0.7f)
        }
        return SceneFrame(camera, boxes)
    }

    private fun addGate(
        out: MutableList<BoxItem>, g: Gate, intensity: Float,
        poleColor: FloatArray, panelColor: FloatArray,
        poleHeight: Float = SceneStyle.POLE_HEIGHT, panelHeight: Float = SceneStyle.PANEL_HEIGHT,
    ) {
        val z = (-g.distanceM).toFloat()
        val half = (g.widthM / 2).toFloat()
        val cx = g.centerX.toFloat()
        val t = SceneStyle.POLE_THICKNESS
        for (side in floatArrayOf(-1f, 1f)) {
            out += BoxItem(cx + side * half, poleHeight / 2, z, t, poleHeight, t,
                poleColor[0], poleColor[1], poleColor[2], intensity)
        }
        // Horizontal marker panel hung between the pole tops.
        out += BoxItem(cx, poleHeight - panelHeight / 2 - 0.05f, z, half * 2 - t, panelHeight, 0.04f,
            panelColor[0], panelColor[1], panelColor[2], intensity * 0.9f)
    }

    /** Thin white bar above the next gate's panel: an unambiguous "this one" cue. */
    private fun addTargetBar(out: MutableList<BoxItem>, g: Gate) {
        val w = SceneStyle.WHITE
        out += BoxItem(g.centerX.toFloat(), SceneStyle.POLE_HEIGHT + 0.12f, (-g.distanceM).toFloat(),
            g.widthM.toFloat() + 0.3f, 0.1f, 0.1f, w[0], w[1], w[2], 1f)
    }

    /** Faint dashes either side of the line give speed/parallax cues without clutter. */
    private fun addSnowMarkers(out: MutableList<BoxItem>, course: Course, d: Double) {
        val spacing = 6.0
        var m = kotlin.math.floor(d / spacing) * spacing
        val end = d + 90.0
        val c = SceneStyle.SNOW_MARK
        while (m < end) {
            if (m > d - 2) {
                val x = course.lateralAt(m).toFloat()
                for (side in floatArrayOf(-1f, 1f)) {
                    out += BoxItem(x + side * 7f, 0.02f, (-m).toFloat(), 0.12f, 0.04f, 1.6f,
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
