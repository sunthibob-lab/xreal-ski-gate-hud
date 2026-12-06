package com.skigatehud.core.cam

import com.skigatehud.core.GateColor
import com.skigatehud.core.SceneStyle
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/*
 * Camera course planning: virtual gates drawn over a live camera picture.
 *
 * Frame: local ENU in metres with the CAMERA at the origin: x = east, y = north, z = up.
 * The camera direction comes from the device rotation sensor, so this model is exact for a
 * camera that only ROTATES at a fixed spot. Walking (translation) is not measured, which is
 * why nothing here is called an "anchor".
 */

data class V3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Double) = V3(x * s, y * s, z * s)
    infix fun dot(o: V3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: V3) = V3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    val length: Double get() = sqrt(this dot this)
    fun unit(): V3 { val l = length; return if (l < 1e-12) this else this * (1.0 / l) }
}

data class Pt(val x: Double, val y: Double)

/** Where the back camera points (from the rotation sensor), as an orthonormal basis in ENU. */
class CameraPose(forward: V3, upHint: V3) {
    val f: V3 = forward.unit()
    val r: V3 = (f cross upHint).unit().let { if (it.length < 0.5) (f cross V3(0.0, 1.0, 0.0)).unit() else it }
    val u: V3 = r cross f

    /** Compass heading of the viewing direction, degrees clockwise from north. */
    val headingDeg: Double get() = norm360(Math.toDegrees(atan2(f.x, f.y)))
    /** Pitch of the viewing direction, degrees (negative = looking down). */
    val pitchDeg: Double get() = Math.toDegrees(atan2(f.z, hypot(f.x, f.y)))

    /** The same pose turned about the vertical axis by [deg] (clockwise from above). */
    fun yawed(deg: Double): CameraPose = if (deg == 0.0) this else CameraPose(rotZ(f, deg), rotZ(u, deg))

    companion object {
        fun of(forward: DoubleArray, up: DoubleArray) =
            CameraPose(V3(forward[0], forward[1], forward[2]), V3(up[0], up[1], up[2]))

        /** A pose looking at [headingDeg], tilted by [pitchDeg] (negative = down), roll 0. */
        fun look(headingDeg: Double, pitchDeg: Double): CameraPose {
            val h = Math.toRadians(headingDeg); val p = Math.toRadians(pitchDeg)
            val f = V3(sin(h) * cos(p), cos(h) * cos(p), sin(p))
            return CameraPose(f, V3(0.0, 0.0, 1.0))
        }

        /** Rotate clockwise seen from above (compass sense). */
        fun rotZ(v: V3, deg: Double): V3 {
            val a = Math.toRadians(deg)
            return V3(v.x * cos(a) + v.y * sin(a), -v.x * sin(a) + v.y * cos(a), v.z)
        }
    }
}

/**
 * Pinhole model of the preview AS DISPLAYED: a view of [viewW] x [viewH] px filled by an image
 * whose full field of view is [hFovDeg] x [vFovDeg] (scaled to fill and centre-cropped, like
 * CameraX PreviewView FILL_CENTER).
 */
data class ViewIntrinsics(val viewW: Double, val viewH: Double, val hFovDeg: Double, val vFovDeg: Double) {
    val focalPx: Double = max(
        viewW / (2 * tan(Math.toRadians(hFovDeg) / 2)),
        viewH / (2 * tan(Math.toRadians(vFovDeg) / 2)),
    )
    val cx: Double get() = viewW / 2
    val cy: Double get() = viewH / 2

    /** Horizontal field of view actually visible in the view (after cropping). */
    val visibleHFovDeg: Double get() = Math.toDegrees(2 * atan(viewW / 2 / focalPx))

    /** Camera-space depth of [p] (metres along the viewing direction). */
    fun depth(pose: CameraPose, p: V3) = p dot pose.f

    /** Screen position of world point [p], or null if it is (nearly) behind the camera. */
    fun project(pose: CameraPose, p: V3, minDepth: Double = 0.2): Pt? {
        val z = p dot pose.f
        if (z < minDepth) return null
        return Pt(cx + focalPx * (p dot pose.r) / z, cy - focalPx * (p dot pose.u) / z)
    }

    /** World direction of the viewing ray through screen pixel ([sx], [sy]). */
    fun ray(pose: CameraPose, sx: Double, sy: Double): V3 =
        (pose.f * focalPx + pose.r * (sx - cx) - pose.u * (sy - cy)).unit()

    companion object {
        /**
         * Field of view from Camera2 lens data. [focalMm]: LENS_INFO_AVAILABLE_FOCAL_LENGTHS[0];
         * [sensorWmm]/[sensorHmm]: SENSOR_INFO_PHYSICAL_SIZE (the sensor's long side is along
         * the device's long side on phones, so this is the landscape FOV). [trim] scales both
         * (user calibration).
         */
        fun fovFromLens(focalMm: Double, sensorWmm: Double, sensorHmm: Double, trim: Double = 1.0): Pair<Double, Double> {
            val h = Math.toDegrees(2 * atan(sensorWmm / (2 * focalMm))) * trim
            val v = Math.toDegrees(2 * atan(sensorHmm / (2 * focalMm))) * trim
            return h to v
        }
        /** Used when the camera reports no lens data: a typical phone main camera. */
        const val DEFAULT_HFOV = 66.0
        const val DEFAULT_VFOV = 52.0
    }
}

/**
 * The snow surface as a plane: [cameraHeightM] below the camera at the standing spot, falling
 * away at [slopeDeg] toward compass bearing [downhillDeg]. It is a user-set model, not a
 * measurement.
 */
data class GroundModel(val cameraHeightM: Double = 1.6, val slopeDeg: Double = 0.0, val downhillDeg: Double = 0.0) {
    private val ux = sin(Math.toRadians(downhillDeg))
    private val uy = cos(Math.toRadians(downhillDeg))
    private val k = tan(Math.toRadians(slopeDeg))

    /** Height (z) of the snow at horizontal position ([x], [y]). */
    fun heightAt(x: Double, y: Double): Double = -cameraHeightM - k * (x * ux + y * uy)

    fun pointAt(x: Double, y: Double) = V3(x, y, heightAt(x, y))

    /** Where the viewing ray [dir] meets the snow, or null if it never does within [maxM]. */
    fun intersect(dir: V3, maxM: Double = MAX_RANGE_M): V3? {
        val den = dir.z + k * (dir.x * ux + dir.y * uy)
        if (den >= -1e-6) return null // parallel to or rising above the surface
        val t = -cameraHeightM / den
        if (t <= 0 || t > maxM) return null
        return dir * t
    }

    /** Unit horizontal vector pointing across the slope (to the right when facing downhill). */
    fun acrossSlope() = V3(uy, -ux, 0.0)

    companion object { const val MAX_RANGE_M = 250.0 }
}

data class PlanGate(val color: GateColor, val east: Double, val north: Double, val widthM: Double = DEFAULT_WIDTH_M) {
    val distanceM: Double get() = hypot(east, north)
    val bearingDeg: Double get() = norm360(Math.toDegrees(atan2(east, north)))
    companion object { const val DEFAULT_WIDTH_M = 4.0 }
}

/** A 3D quad (4 corners in order) with a colour, ready to project. */
data class Quad(val corners: List<V3>, val color: GateColor, val gateIndex: Int, val isPanel: Boolean)

/** A camera-planned course: gates around one standing spot. Immutable; edits return copies. */
data class CameraCourse(
    val name: String,
    val gates: List<PlanGate> = emptyList(),
    val ground: GroundModel = GroundModel(),
    /** Where the plan was made (GPS), for reference only: lat, lon, accuracy (m). */
    val anchorLat: Double? = null,
    val anchorLon: Double? = null,
    val anchorAccuracyM: Double? = null,
    val createdMs: Long = 0L,
) {
    /** Colour for the next gate: alternates from the last gate, starting RED. */
    fun nextColor(): GateColor = if (gates.lastOrNull()?.color == GateColor.RED) GateColor.BLUE else GateColor.RED

    fun add(g: PlanGate) = copy(gates = gates + g)
    fun moveTo(i: Int, east: Double, north: Double) = edit(i) { it.copy(east = east, north = north) }
    fun recolor(i: Int) = edit(i) { it.copy(color = if (it.color == GateColor.RED) GateColor.BLUE else GateColor.RED) }
    fun delete(i: Int) = if (i in gates.indices) copy(gates = gates.filterIndexed { j, _ -> j != i }) else this
    /** Swap gate [i] with the one before it (earlier in the course). */
    fun moveEarlier(i: Int) = swap(i, i - 1)
    fun moveLater(i: Int) = swap(i, i + 1)

    private fun swap(i: Int, j: Int): CameraCourse {
        if (i !in gates.indices || j !in gates.indices) return this
        val m = gates.toMutableList(); val t = m[i]; m[i] = m[j]; m[j] = t
        return copy(gates = m)
    }

    private fun edit(i: Int, f: (PlanGate) -> PlanGate) =
        if (i in gates.indices) copy(gates = gates.mapIndexed { j, g -> if (j == i) f(g) else g }) else this
}

object PlanGeometry {
    val POLE_HEIGHT_M = SceneStyle.POLE_HEIGHT.toDouble()
    val PANEL_HEIGHT_M = SceneStyle.PANEL_HEIGHT.toDouble()
    val POLE_THICK_M = SceneStyle.POLE_THICKNESS.toDouble()

    /**
     * Gate [i] as quads standing vertically on the ground model: two poles and a panel spanning
     * across the slope (perpendicular to the downhill direction). Poles are flat quads facing
     * the camera, which is enough for an overlay.
     */
    fun gateQuads(course: CameraCourse, i: Int): List<Quad> {
        val g = course.gates[i]
        val across = course.ground.acrossSlope()
        val half = g.widthM / 2
        val out = ArrayList<Quad>(3)
        val tops = ArrayList<V3>(2)
        for (side in doubleArrayOf(-1.0, 1.0)) {
            val bx = g.east + across.x * half * side; val by = g.north + across.y * half * side
            val base = course.ground.pointAt(bx, by)
            val top = base + V3(0.0, 0.0, POLE_HEIGHT_M)
            tops += top
            // Thin quad: offset sideways perpendicular to the camera ray (the camera is at the origin).
            val side3 = (V3(0.0, 0.0, 1.0) cross base).unit() * (POLE_THICK_M / 2)
            out += Quad(listOf(base - side3, base + side3, top + side3, top - side3), g.color, i, isPanel = false)
        }
        val drop = V3(0.0, 0.0, -PANEL_HEIGHT_M)
        out += Quad(listOf(tops[0], tops[1], tops[1] + drop, tops[0] + drop), g.color, i, isPanel = true)
        return out
    }

    /** Ground point under the middle of gate [i]: the handle used for selecting and dragging. */
    fun gateBase(course: CameraCourse, i: Int): V3 = course.gates[i].let { course.ground.pointAt(it.east, it.north) }

    /** Index of the gate whose base or panel is nearest the screen point, within [maxPx]. */
    fun hitTest(course: CameraCourse, pose: CameraPose, k: ViewIntrinsics, sx: Double, sy: Double, maxPx: Double): Int? {
        var best: Int? = null; var bestD = maxPx
        for (i in course.gates.indices) {
            val pts = listOfNotNull(
                k.project(pose, gateBase(course, i)),
                k.project(pose, gateBase(course, i) + V3(0.0, 0.0, POLE_HEIGHT_M * 0.8)),
            )
            for (p in pts) {
                val d = hypot(p.x - sx, p.y - sy)
                if (d < bestD) { bestD = d; best = i }
            }
        }
        return best
    }

    /** Screen pixel -> point on the ground model, or null (sky, horizon, or out of range). */
    fun groundAt(course: CameraCourse, pose: CameraPose, k: ViewIntrinsics, sx: Double, sy: Double): V3? =
        course.ground.intersect(k.ray(pose, sx, sy))
}

internal fun norm360(d: Double): Double { val r = d % 360.0; return if (r < 0) r + 360.0 else r }

/** Plain-text storage for camera courses (`.camcourse`). Line based, versioned, tolerant. */
object CameraCourseFormat {
    const val HEADER = "# Ski Gate HUD camera course v1"

    fun write(c: CameraCourse): String = buildString {
        appendLine(HEADER)
        appendLine("name=${c.name.replace('\n', ' ')}")
        appendLine("created=${c.createdMs}")
        appendLine("ground=${c.ground.cameraHeightM},${c.ground.slopeDeg},${c.ground.downhillDeg}")
        if (c.anchorLat != null && c.anchorLon != null) appendLine("anchor=${c.anchorLat},${c.anchorLon},${c.anchorAccuracyM ?: ""}")
        appendLine("# gate=COLOR,east_m,north_m,width_m (metres from the standing spot)")
        c.gates.forEach { appendLine("gate=${it.color},${it.east},${it.north},${it.widthM}") }
    }

    /** Parses [text]; throws IllegalArgumentException on a file that isn't a camera course. */
    fun read(text: String, fallbackName: String = "Camera course"): CameraCourse {
        val lines = text.lineSequence().map { it.trim() }.toList()
        require(lines.firstOrNull { it.isNotEmpty() } == HEADER) { "Not a Ski Gate HUD camera course file" }
        var name = fallbackName; var created = 0L; var ground = GroundModel()
        var lat: Double? = null; var lon: Double? = null; var acc: Double? = null
        val gates = ArrayList<PlanGate>()
        for (line in lines) {
            if (line.startsWith("#") || !line.contains('=')) continue
            val key = line.substringBefore('='); val v = line.substringAfter('=')
            val parts = v.split(',').map { it.trim() }
            when (key) {
                "name" -> name = v.ifBlank { fallbackName }
                "created" -> created = v.toLongOrNull() ?: 0L
                "ground" -> {
                    val n = parts.map { it.toDouble() }
                    require(n.size == 3 && n[0] > 0 && abs(n[1]) < 60) { "Bad ground line" }
                    ground = GroundModel(n[0], n[1], n[2])
                }
                "anchor" -> { lat = parts.getOrNull(0)?.toDoubleOrNull(); lon = parts.getOrNull(1)?.toDoubleOrNull(); acc = parts.getOrNull(2)?.toDoubleOrNull() }
                "gate" -> {
                    require(parts.size >= 3) { "Bad gate line: $line" }
                    val color = GateColor.valueOf(parts[0].uppercase())
                    require(color != GateColor.FINISH) { "Unsupported gate colour" }
                    gates += PlanGate(color, parts[1].toDouble(), parts[2].toDouble(),
                        parts.getOrNull(3)?.toDoubleOrNull()?.coerceIn(0.5, 20.0) ?: PlanGate.DEFAULT_WIDTH_M)
                }
            }
        }
        return CameraCourse(name, gates, ground, lat, lon, acc, created)
    }
}
