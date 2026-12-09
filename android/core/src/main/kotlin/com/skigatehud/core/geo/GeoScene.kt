package com.skigatehud.core.geo

import com.skigatehud.core.BoxItem
import com.skigatehud.core.CameraPose
import com.skigatehud.core.SceneFrame
import com.skigatehud.core.SceneStyle
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** A point of a track to draw, in local metres, with an optional speed for colouring. */
data class TrackSample(val pos: Enu, val speedKmh: Double?)

/** Optional extras drawn with a course. */
data class GeoOverlay(
    val track: List<TrackSample> = emptyList(),
    /** Replay skier marker. */
    val skier: Enu? = null,
    /** The viewer's GPS position and its accuracy radius (stationary mode). */
    val viewer: Enu? = null,
    val viewerAccuracyM: Double? = null,
    /** Index of a gate to highlight (course editor), or -1. */
    val highlightGate: Int = -1,
    /** Map lines: runs, lifts, the course line. */
    val lines: List<MapLine> = emptyList(),
    /** Start and finish markers (two-point courses) and the course direction there (degrees). */
    val start: Enu? = null,
    val finish: Enu? = null,
    val startHeadingDeg: Double = 0.0,
    val finishHeadingDeg: Double = 0.0,
    /**
     * Gate drawing scale: 1 = true size (27 mm poles, 1.8 m above the snow). The map enlarges gates
     * when zoomed out so they stay visible; the UI says so.
     */
    val gateScale: Float = 1f,
    /** Draw true-size racing gates (round poles, hinge, panel) instead of the classic boxes. */
    val realisticGates: Boolean = false,
)

/** A line on the map: draped on the ground, or [elevatedM] above it (a lift cable). */
data class MapLine(
    val points: List<Enu>,
    val color: FloatArray,
    val widthM: Float = 1.5f,
    val intensity: Float = 0.9f,
    val elevatedM: Double = 0.0,
)

/**
 * Builds a renderer-agnostic [SceneFrame] for a geo course: gates at their
 * projected positions, facing the course direction, on a flat reference
 * plane (y = 0). GPS altitude is not used for gate height: it is too noisy.
 */
object GeoSceneBuilder {
    const val EYE_HEIGHT = 1.7f
    /** Racing pole height above the snow, metres. */
    const val POLE_M = 1.8f

    fun build(
        course: GeoCourse, projection: LocalProjection, camera: CameraPose,
        overlay: GeoOverlay = GeoOverlay(), animTimeSeconds: Double = 0.0,
        fogEnd: Float = 400f, fovYDeg: Float = SceneStyle.FOV_Y_DEG,
        hill: Ground = HillModel.FLAT,
        /** Terrain surface to draw (built from [hill] when it is terrain); the grid is left out then. */
        terrain: TerrainMesh? = null,
        /** See-through glasses: only the gates and markers, no grid or north arrow (black = transparent). */
        seeThrough: Boolean = false,
        /** Gates to leave out (e.g. hidden behind the slope from the viewpoint). */
        skipGates: Set<Int> = emptySet(),
    ): SceneFrame {
        val boxes = ArrayList<BoxItem>(256)
        val local = course.gates.map { projection.toLocal(it.point) }
        if (terrain == null && !seeThrough) addGrid(boxes, local + overlay.track.map { it.pos } + listOfNotNull(overlay.viewer, overlay.skier))
        if (!seeThrough) addNorthArrow(boxes, local.firstOrNull() ?: overlay.viewer ?: Enu(0.0, 0.0))

        val pulse = (0.85 + 0.15 * sin(animTimeSeconds * 2 * PI * 1.2)).toFloat()
        val lifted = ArrayList<BoxItem>()
        for (l in overlay.lines) if (l.elevatedM > 0) addCable(lifted, l, hill) else addGroundLine(boxes, l)
        overlay.start?.let { addStartFinish(boxes, it, overlay.startHeadingDeg * PI / 180, overlay.gateScale, finish = false) }
        overlay.finish?.let { addStartFinish(boxes, it, overlay.finishHeadingDeg * PI / 180, overlay.gateScale, finish = true) }
        course.gates.forEachIndexed { i, g ->
            if (i in skipGates) return@forEachIndexed
            val e = local[i]
            val dir = course.directionDeg(i) * PI / 180.0
            val color = SceneStyle.colorOf(g.color)
            val hi = i == overlay.highlightGate
            if (overlay.realisticGates) addRacingGate(boxes, e, dir, g.widthM, color, if (hi) pulse else 0.9f, overlay.gateScale)
            else addGate(boxes, e, dir, g.widthM, color, if (hi) pulse else 0.85f)
            if (hi) boxes += BoxItem(LocalProjection.sceneX(e), SceneStyle.POLE_HEIGHT + 0.25f, LocalProjection.sceneZ(e),
                g.widthM.toFloat() + 0.4f, 0.12f, 0.12f, 0.95f, 0.95f, 0.95f, 1f, yawRad = (-dir).toFloat())
        }
        addTrack(boxes, overlay.track)
        overlay.skier?.let { addMarker(boxes, it, 1.8f, floatArrayOf(0.95f, 0.95f, 0.95f), floatArrayOf(1f, 0.82f, 0.1f)) }
        overlay.viewer?.let { v ->
            addMarker(boxes, v, 0.4f, floatArrayOf(0.21f, 0.88f, 0.63f), floatArrayOf(0.21f, 0.88f, 0.63f))
            overlay.viewerAccuracyM?.let { addRing(boxes, v, it) }
        }
        val flat = hill is HillModel && hill.source == HillSource.NONE
        val placed = (if (flat) boxes else boxes.map { onHill(it, hill) }) + lifted
        return SceneFrame(camera, placed, fogStart = fogEnd * 0.55f, fogEnd = fogEnd, far = fogEnd * 1.3f, fovYDeg = fovYDeg,
            terrain = terrain)
    }

    /** Two poles plus a panel. [dirRad] is the course direction (clockwise from north). */
    private fun addGate(out: MutableList<BoxItem>, e: Enu, dirRad: Double, widthM: Double, color: FloatArray, intensity: Float) {
        val rx = cos(dirRad); val rz = sin(dirRad) // scene-space "right" of the course direction
        val half = widthM / 2
        val cx = LocalProjection.sceneX(e); val cz = LocalProjection.sceneZ(e)
        val t = SceneStyle.POLE_THICKNESS; val ph = SceneStyle.POLE_HEIGHT; val pan = SceneStyle.PANEL_HEIGHT
        val yaw = (-dirRad).toFloat()
        for (side in doubleArrayOf(-1.0, 1.0)) {
            out += BoxItem((cx + side * half * rx).toFloat(), ph / 2, (cz + side * half * rz).toFloat(), t, ph, t,
                color[0], color[1], color[2], intensity, yaw)
        }
        out += BoxItem(cx, ph - pan / 2 - 0.05f, cz, (widthM - t).toFloat(), pan, 0.04f,
            color[0], color[1], color[2], intensity * 0.9f, yaw)
    }

    /**
     * A racing gate as on a real hill, giant-slalom style: round poles (27 mm, here an octagon of
     * two boxes) 1.8 m above the snow with a dark hinge just above the snow, two per side, each pair
     * carrying a 0.75 × 0.5 m panel. [scale] enlarges everything for zoomed-out map views.
     */
    private fun addRacingGate(out: MutableList<BoxItem>, e: Enu, dirRad: Double, widthM: Double, color: FloatArray, intensity: Float, scale: Float) {
        val rx = cos(dirRad); val rz = sin(dirRad)
        val sc = scale.coerceIn(1f, 30f)
        val half = maxOf(widthM / 2, 0.4 * sc)
        val cx = LocalProjection.sceneX(e); val cz = LocalProjection.sceneZ(e)
        val t = 0.03f * sc * 1.6f; val ph = POLE_M * minOf(sc, 4f)
        val yaw = (-dirRad).toFloat()
        val hinge = floatArrayOf(0.12f, 0.12f, 0.13f)
        // Giant-slalom style: on each side a pair of poles PANEL_M apart with a panel between them;
        // the outer poles are [widthM] apart. Narrow gates keep a gap between the two panels.
        val panelW = minOf(PANEL_M * minOf(sc, 4f), (half * 0.45).toFloat())
        val panH = 0.5f * minOf(sc, 4f)
        for (side in doubleArrayOf(-1.0, 1.0)) {
            for (off in doubleArrayOf(half, half - panelW)) {
                val px = (cx + side * off * rx).toFloat(); val pz = (cz + side * off * rz).toFloat()
                for (k in 0..1) out += BoxItem(px, ph / 2, pz, t, ph, t, color[0], color[1], color[2], intensity, yaw + k * (PI / 4).toFloat())
                out += BoxItem(px, 0.22f * minOf(sc, 4f), pz, t * 1.35f, 0.09f * minOf(sc, 4f), t * 1.35f, hinge[0], hinge[1], hinge[2], 1f, yaw)
                out += BoxItem(px, ph + 0.02f, pz, t * 1.1f, 0.04f * minOf(sc, 4f), t * 1.1f, 0.9f, 0.9f, 0.9f, intensity, yaw)
            }
            val mid = side * (half - panelW / 2)
            val mx = (cx + mid * rx).toFloat(); val mz = (cz + mid * rz).toFloat()
            out += BoxItem(mx, ph - panH / 2 - 0.05f * minOf(sc, 4f), mz, panelW - t, panH, 0.02f * sc, color[0], color[1], color[2], intensity * 0.95f, yaw)
            // White stripe along the panel's top edge, like the sponsor margin on real panels.
            out += BoxItem(mx, ph - 0.07f * minOf(sc, 4f), mz, panelW - t, 0.05f * minOf(sc, 4f), 0.025f * sc, 0.95f, 0.95f, 0.95f, intensity * 0.9f, yaw)
        }
    }

    /** Width of a giant-slalom panel (the gap between the two poles carrying it), metres. */
    const val PANEL_M = 0.75f

    /** Start (green) or finish (yellow, chequered banner) arch across the course line. */
    private fun addStartFinish(out: MutableList<BoxItem>, e: Enu, dirRad: Double, scale: Float, finish: Boolean) {
        val sc = scale.coerceIn(1f, 6f)
        val rx = cos(dirRad); val rz = sin(dirRad)
        val half = 3.0 * sc; val h = 3.0f * sc; val t = 0.12f * sc
        val cx = LocalProjection.sceneX(e); val cz = LocalProjection.sceneZ(e)
        val yaw = (-dirRad).toFloat()
        val c = if (finish) SceneStyle.FINISH_BANNER else floatArrayOf(0.18f, 0.83f, 0.54f)
        for (side in doubleArrayOf(-1.0, 1.0))
            out += BoxItem((cx + side * half * rx).toFloat(), h / 2, (cz + side * half * rz).toFloat(), t, h, t, 0.92f, 0.92f, 0.92f, 1f, yaw)
        val n = if (finish) 8 else 1
        val w = (2 * half / n).toFloat()
        for (k in 0 until n) {
            val off = -half + w * (k + 0.5)
            val col = if (finish && k % 2 == 1) floatArrayOf(0.08f, 0.08f, 0.08f) else c
            out += BoxItem((cx + off * rx).toFloat(), h - 0.35f * sc, (cz + off * rz).toFloat(), w, 0.6f * sc, 0.05f * sc, col[0], col[1], col[2], 1f, yaw)
        }
        // Line on the snow between the posts.
        out += BoxItem(cx, 0.02f, cz, (2 * half).toFloat(), 0.04f, 0.3f * sc, c[0], c[1], c[2], 0.9f, yaw)
    }

    /** A line draped on the ground: short segments that [onHill] lays onto the slope. */
    private fun addGroundLine(out: MutableList<BoxItem>, l: MapLine) {
        val pts = Polyline.resample(l.points, 6.0)
        for ((a, b) in pts.zipWithNext()) {
            val dx = b.east - a.east; val dn = b.north - a.north
            val len = hypot(dx, dn)
            if (len < 0.05) continue
            out += BoxItem(((a.east + b.east) / 2).toFloat(), 0.03f, (-(a.north + b.north) / 2).toFloat(),
                (len + l.widthM * 0.3).toFloat(), 0.05f, l.widthM, l.color[0], l.color[1], l.color[2], l.intensity, yawRad = atan2(dn, dx).toFloat())
        }
    }

    /**
     * A lift: a straight cable [MapLine.elevatedM] above the ground at each end, with a tower at
     * every mapped node. Placed in absolute heights (these boxes skip [onHill]).
     */
    private fun addCable(out: MutableList<BoxItem>, l: MapLine, hill: Ground) {
        val hs = l.points.map { hill.heightAt(it) ?: 0.0 }
        val lift = if (hill.isTerrain) 0.15 else 0.0
        for (i in 0 until l.points.size - 1) {
            val a = l.points[i]; val b = l.points[i + 1]
            val ya = hs[i] + l.elevatedM; val yb = hs[i + 1] + l.elevatedM
            val dx = b.east - a.east; val dn = b.north - a.north
            val len = hypot(dx, dn)
            if (len < 0.1) continue
            val tilt = kotlin.math.atan((yb - ya) / len)
            out += BoxItem(((a.east + b.east) / 2).toFloat(), ((ya + yb) / 2 + lift).toFloat(), (-(a.north + b.north) / 2).toFloat(),
                (len / cos(tilt)).toFloat(), l.widthM, l.widthM, l.color[0], l.color[1], l.color[2], l.intensity,
                yawRad = atan2(dn, dx).toFloat(), tiltRad = tilt.toFloat())
        }
        l.points.forEachIndexed { i, p ->
            val h = l.elevatedM.toFloat()
            out += BoxItem(p.east.toFloat(), (hs[i] + lift + h / 2).toFloat(), (-p.north).toFloat(), 0.6f, h, 0.6f, 0.55f, 0.58f, 0.62f, 0.9f)
        }
    }

    /** Faint 10 m reference grid around everything visible: shows scale, not terrain. */
    private fun addGrid(out: MutableList<BoxItem>, pts: List<Enu>) {
        if (pts.isEmpty()) return
        val step = 10.0
        val minE = floor((pts.minOf { it.east } - 30) / step) * step; val maxE = ceil((pts.maxOf { it.east } + 30) / step) * step
        val minN = floor((pts.minOf { it.north } - 30) / step) * step; val maxN = ceil((pts.maxOf { it.north } + 30) / step) * step
        if ((maxE - minE) / step + (maxN - minN) / step > 160) return // huge area: skip the grid
        val c = SceneStyle.SNOW_MARK
        var x = minE
        while (x <= maxE) {
            out += BoxItem(x.toFloat(), 0f, (-(minN + maxN) / 2).toFloat(), (maxN - minN).toFloat(), 0.01f, 0.05f, c[0], c[1], c[2], 0.22f,
                yawRad = (PI / 2).toFloat())
            x += step
        }
        var n = minN
        while (n <= maxN) {
            out += BoxItem(((minE + maxE) / 2).toFloat(), 0f, (-n).toFloat(), (maxE - minE).toFloat(), 0.01f, 0.05f, c[0], c[1], c[2], 0.22f)
            n += step
        }
    }

    /**
     * Places a box built for flat ground onto the hill plane: everything is raised to the hill
     * height at its centre, and flat ground lines (grid, track, rings) are also tilted along
     * their length so they lie on the slope. Poles stay vertical.
     */
    private fun onHill(b: BoxItem, hill: Ground): BoxItem {
        val c = Enu(b.cx.toDouble(), -b.cz.toDouble())
        val hd = hill.heightAt(c) ?: 0.0
        // Terrain: sit a little above the surface so the mesh doesn't hide ground lines.
        val h = (hd + if (hill.isTerrain) 0.15 else 0.0).toFloat()
        val ground = b.sy <= 0.1f && b.cy - b.sy / 2 <= 0.05f
        if (!ground) return b.copy(cy = b.cy + h)
        val ce = cos(b.yawRad.toDouble()); val sn = sin(b.yawRad.toDouble())
        val half = (b.sx / 2.0).coerceIn(0.5, 20.0)
        val ha = hill.heightAt(Enu(c.east + ce * half, c.north + sn * half))
        val hb = hill.heightAt(Enu(c.east - ce * half, c.north - sn * half))
        val along = if (ha != null && hb != null) (ha - hb) / (2 * half) else 0.0
        val tilt = kotlin.math.atan(along).toFloat()
        // A tilted line is longer than its map length: stretch it so its ends stay on the grid.
        return b.copy(cy = b.cy + h, tiltRad = tilt, sx = (b.sx / cos(tilt.toDouble())).toFloat())
    }

    /** Small yellow arrow on the ground pointing true north, 6 m west of [at]. */
    private fun addNorthArrow(out: MutableList<BoxItem>, at: Enu) {
        val x = (at.east - 6).toFloat(); val z = (-at.north).toFloat()
        val y = SceneStyle.FINISH_BANNER
        out += BoxItem(x, 0.03f, z, 0.25f, 0.05f, 3f, y[0], y[1], y[2], 0.9f)
        for (s in floatArrayOf(-1f, 1f)) {
            out += BoxItem(x + s * 0.35f, 0.03f, z - 1.2f, 0.2f, 0.05f, 1.1f, y[0], y[1], y[2], 0.9f, yawRad = s * 0.6f)
        }
    }

    private fun speedColor(kmh: Double?): FloatArray {
        if (kmh == null) return floatArrayOf(0.5f, 0.5f, 0.5f)
        val t = (kmh / 60.0).coerceIn(0.0, 1.0).toFloat() // green (slow) -> yellow -> white (fast)
        return if (t < 0.5f) floatArrayOf(0.21f + t * 1.5f, 0.88f, 0.63f - t) else floatArrayOf(0.96f, 0.88f + (t - 0.5f) * 0.2f, 0.13f + (t - 0.5f) * 1.6f)
    }

    private fun addTrack(out: MutableList<BoxItem>, track: List<TrackSample>) {
        if (track.size < 2) return
        var last = track.first()
        for (s in track.drop(1)) {
            val dx = s.pos.east - last.pos.east; val dn = s.pos.north - last.pos.north
            val len = hypot(dx, dn)
            if (len < 1.5 && s !== track.last()) continue
            val c = speedColor(s.speedKmh)
            val yaw = atan2(dn, dx).toFloat() // segment along local X, rotated to point at the next sample
            out += BoxItem(((last.pos.east + s.pos.east) / 2).toFloat(), 0.06f, (-(last.pos.north + s.pos.north) / 2).toFloat(),
                len.toFloat(), 0.08f, 0.25f, c[0], c[1], c[2], 0.9f, yawRad = yaw)
            last = s
        }
    }

    private fun addMarker(out: MutableList<BoxItem>, e: Enu, height: Float, body: FloatArray, top: FloatArray) {
        val x = LocalProjection.sceneX(e); val z = LocalProjection.sceneZ(e)
        out += BoxItem(x, height / 2, z, 0.35f, height, 0.35f, body[0], body[1], body[2], 1f)
        out += BoxItem(x, height + 0.15f, z, 0.45f, 0.3f, 0.45f, top[0], top[1], top[2], 1f)
    }

    /** GPS accuracy circle on the ground (radius = reported 68% accuracy). */
    private fun addRing(out: MutableList<BoxItem>, e: Enu, radius: Double) {
        val r = radius.coerceIn(1.0, 60.0)
        val n = 24
        val seg = (2 * PI * r / n * 1.05).toFloat()
        for (i in 0 until n) {
            val a = 2 * PI * i / n
            val x = (e.east + r * cos(a)).toFloat(); val z = (-(e.north + r * sin(a))).toFloat()
            out += BoxItem(x, 0.04f, z, 0.12f, 0.04f, seg, 0.21f, 0.88f, 0.63f, 0.7f, yawRad = (a).toFloat())
        }
    }
}

/** Camera helpers for the course viewer. Scene axes: +X east, +Y up, -Z north. */
object GeoCameras {
    /** Overview camera circling [center]; yaw 0 = looking north, pitch = degrees down from horizontal. */
    fun orbit(center: Enu, distanceM: Double, yawDeg: Double, pitchDeg: Double): CameraPose {
        val yaw = yawDeg * PI / 180; val pitch = pitchDeg.coerceIn(5.0, 89.0) * PI / 180
        val horiz = distanceM * cos(pitch)
        val ex = center.east - horiz * sin(yaw); val en = center.north - horiz * cos(yaw)
        return CameraPose(ex.toFloat(), (distanceM * sin(pitch)).toFloat(), (-en).toFloat(),
            center.east.toFloat(), 0f, (-center.north).toFloat())
    }

    /**
     * First-person view from [eye] using a world-frame orientation: [forward]
     * and [up] are (east, north, up) vectors, e.g. from Android's rotation
     * vector sensor. Rotation only: the eye never moves (no 6DoF).
     */
    fun lookFrom(eye: Enu, forward: DoubleArray, up: DoubleArray, eyeHeight: Float = GeoSceneBuilder.EYE_HEIGHT): CameraPose {
        val fl = sqrt(forward[0] * forward[0] + forward[1] * forward[1] + forward[2] * forward[2]).takeIf { it > 1e-6 } ?: 1.0
        val x = eye.east.toFloat(); val z = (-eye.north).toFloat()
        return CameraPose(x, eyeHeight, z,
            (x + forward[0] / fl * 10).toFloat(), (eyeHeight + forward[2] / fl * 10).toFloat(), (z - forward[1] / fl * 10).toFloat(),
            up[0].toFloat(), up[2].toFloat(), (-up[1]).toFloat())
    }

    /** First-person view with a heading (clockwise from north) and pitch (+ = up), e.g. from touch drag. */
    fun lookHeading(eye: Enu, headingDeg: Double, pitchDeg: Double, eyeHeight: Float = GeoSceneBuilder.EYE_HEIGHT): CameraPose {
        val h = headingDeg * PI / 180; val p = pitchDeg.coerceIn(-80.0, 80.0) * PI / 180
        return lookFrom(eye, doubleArrayOf(sin(h) * cos(p), cos(h) * cos(p), sin(p)), doubleArrayOf(0.0, 0.0, 1.0), eyeHeight)
    }

    /** Chase camera behind and above a replayed skier heading [headingDeg]. */
    fun chase(skier: Enu, headingDeg: Double, backM: Double = 14.0, heightM: Double = 7.0): CameraPose {
        val h = headingDeg * PI / 180
        val ex = skier.east - backM * sin(h); val en = skier.north - backM * cos(h)
        val ax = skier.east + 10 * sin(h); val an = skier.north + 10 * cos(h)
        return CameraPose(ex.toFloat(), heightM.toFloat(), (-en).toFloat(), ax.toFloat(), 0.5f, (-an).toFloat())
    }

    /** Orbit distance that fits all [pts] in a 50° (vertical FOV) overview. */
    fun fitDistance(pts: List<Enu>, center: Enu): Double =
        max(30.0, (pts.maxOfOrNull { hypot(it.east - center.east, it.north - center.north) } ?: 15.0) * 1.9)

    fun center(pts: List<Enu>): Enu = if (pts.isEmpty()) Enu(0.0, 0.0) else
        Enu((pts.minOf { it.east } + pts.maxOf { it.east }) / 2, (pts.minOf { it.north } + pts.maxOf { it.north }) / 2)
}
