package com.skigatehud.app.map

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.skigatehud.app.ui.Style
import com.skigatehud.core.ScreenPt
import com.skigatehud.core.geo.BuckHillTrails
import com.skigatehud.core.geo.BuckHillTrails.LiftStyle
import com.skigatehud.core.geo.BuckHillTrails.Rating
import com.skigatehud.core.geo.Enu
import com.skigatehud.core.geo.LocalProjection
import com.skigatehud.core.geo.Polyline
import com.skigatehud.core.geo.SkiLift
import com.skigatehud.core.geo.SkiMap
import com.skigatehud.core.geo.SkiRun
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** One named run as the trail map shows it: one or more OSM lines under one official name. */
class DrawnTrail(
    val key: String,
    /** Official spelling, or the OSM name for a run the catalogue doesn't know, or null. */
    val name: String?,
    val rating: Rating,
    /** The checked catalogue entry, or null for a run that came only from a newer OSM download. */
    val trail: BuckHillTrails.Trail?,
    val runs: List<SkiRun>,
    val lines: List<List<Enu>>,
) {
    val label get() = name ?: "Unnamed run"
    val lengthM: Double = lines.sumOf { Polyline.length(it) }
    val statusText: String get() = trail?.status?.label ?: "From OpenStreetMap only: not checked against the official trail map"
    fun bounds(): Pair<Enu, Double> {
        val pts = lines.flatten()
        val minE = pts.minOf { it.east }; val maxE = pts.maxOf { it.east }
        val minN = pts.minOf { it.north }; val maxN = pts.maxOf { it.north }
        return Enu((minE + maxE) / 2, (minN + maxN) / 2) to hypot(maxE - minE, maxN - minN)
    }
}

class DrawnLift(val key: String, val name: String, val style: LiftStyle, val lift: BuckHillTrails.Lift?, val lines: List<List<Enu>>)

/**
 * The trail-map layer: groups OSM runs and lifts under their official names, and draws lifts,
 * name labels (never overlapping) and the legend on the 2D overlay above the 3D terrain.
 */
object TrailLayer {

    fun trails(map: SkiMap, proj: LocalProjection): List<DrawnTrail> {
        val groups = LinkedHashMap<String, MutableList<SkiRun>>()
        for (r in map.runs) {
            val t = BuckHillTrails.trailFor(r.osmId)
            val key = t?.let { "trail:${it.name}" } ?: "osm:${r.osmId}"
            groups.getOrPut(key) { ArrayList() } += r
        }
        return groups.map { (key, runs) ->
            val t = BuckHillTrails.trailFor(runs[0].osmId)
            DrawnTrail(key, BuckHillTrails.nameOf(runs[0]), BuckHillTrails.ratingOf(runs[0]), t, runs, runs.map { r -> r.points.map(proj::toLocal) })
        }.sortedByDescending { it.lengthM }
    }

    fun lifts(map: SkiMap, proj: LocalProjection): List<DrawnLift> {
        val groups = LinkedHashMap<String, MutableList<SkiLift>>()
        for (l in map.lifts) groups.getOrPut(BuckHillTrails.liftFor(l.osmId)?.let { "lift:${it.name}" } ?: "osm:${l.osmId}") { ArrayList() } += l
        return groups.map { (key, ls) ->
            DrawnLift(key, BuckHillTrails.nameOf(ls[0]), BuckHillTrails.styleOf(ls[0]), BuckHillTrails.liftFor(ls[0].osmId), ls.map { l -> l.points.map(proj::toLocal) })
        }
    }

    // ---- colours: the usual North American trail-map symbols

    fun color(r: Rating): Int = when (r) {
        Rating.GREEN -> Color.rgb(34, 168, 82)
        Rating.BLUE -> Color.rgb(28, 99, 235)
        Rating.BLACK -> Color.rgb(16, 16, 20)
        Rating.PARK -> Color.rgb(250, 130, 25)
        Rating.UNRATED -> Color.rgb(130, 138, 150)
    }

    fun glColor(r: Rating): FloatArray = color(r).let { floatArrayOf(Color.red(it) / 255f, Color.green(it) / 255f, Color.blue(it) / 255f) }

    const val LIFT_COLOR = 0xFFB0182E.toInt()
    const val CARPET_COLOR = 0xFF7B3FD0.toInt()

    // ---- drawing

    class Paints(val d: Float) {
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14.5f * d; typeface = Style.CONDENSED; textAlign = Paint.Align.LEFT }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12.5f * d; typeface = Style.MEDIUM; textAlign = Paint.Align.LEFT }
        val dash = DashPathEffect(floatArrayOf(7 * d, 5 * d), 0f)
        val dots = DashPathEffect(floatArrayOf(0.1f, 6 * d), 0f)
    }

    /** Lift lines: chairlift solid with tower dots, rope tow dashed, carpet dotted. [at] projects a point [h] m above the ground. */
    fun drawLift(c: Canvas, p: Paints, l: DrawnLift, at: (Enu, Float) -> ScreenPt?, dim: Boolean) {
        val elev = if (l.style == LiftStyle.CHAIR) 8f else 1.2f
        for (pts in l.lines) {
            val sp = pts.mapNotNull { at(it, elev) }
            if (sp.size < 2) continue
            val path = Path().apply { moveTo(sp[0].x, sp[0].y); sp.drop(1).forEach { lineTo(it.x, it.y) } }
            val alpha = if (dim) 110 else 255
            // White halo so the line reads over any terrain.
            p.line.pathEffect = null; p.line.color = Color.argb(alpha * 3 / 4, 255, 255, 255)
            p.line.strokeWidth = (if (l.style == LiftStyle.CHAIR) 6f else 5f) * p.d
            if (l.style != LiftStyle.CARPET) c.drawPath(path, p.line)
            when (l.style) {
                LiftStyle.CHAIR, LiftStyle.OTHER -> { p.line.color = LIFT_COLOR; p.line.strokeWidth = 3.2f * p.d }
                LiftStyle.TOW -> { p.line.color = LIFT_COLOR; p.line.strokeWidth = 2.6f * p.d; p.line.pathEffect = p.dash }
                LiftStyle.CARPET -> { p.line.color = CARPET_COLOR; p.line.strokeWidth = 5f * p.d; p.line.pathEffect = p.dots }
            }
            p.line.alpha = alpha
            c.drawPath(path, p.line)
            p.line.pathEffect = null
            if (l.style == LiftStyle.CHAIR) for (s in sp) {
                p.fill.color = Color.WHITE; c.drawCircle(s.x, s.y, 3.6f * p.d, p.fill)
                p.fill.color = LIFT_COLOR; c.drawCircle(s.x, s.y, 2.2f * p.d, p.fill)
            }
        }
    }

    /** A small lift icon in a circle: chair seat, tow handle, or carpet belt. */
    fun liftIcon(c: Canvas, p: Paints, style: LiftStyle, cx: Float, cy: Float, r: Float) {
        p.fill.color = if (style == LiftStyle.CARPET) CARPET_COLOR else LIFT_COLOR
        c.drawCircle(cx, cy, r, p.fill)
        p.line.pathEffect = null; p.line.color = Color.WHITE; p.line.strokeWidth = 1.6f * p.d
        val u = r / 6f
        when (style) {
            LiftStyle.CHAIR, LiftStyle.OTHER -> {
                c.drawLine(cx - 4 * u, cy - 3.5f * u, cx + 4 * u, cy - 4.5f * u, p.line) // cable
                c.drawLine(cx, cy - 4 * u, cx, cy + 1 * u, p.line)                  // hanger
                c.drawLine(cx - 3 * u, cy + 1 * u, cx + 2.5f * u, cy + 1 * u, p.line) // seat
                c.drawLine(cx - 3 * u, cy + 1 * u, cx - 3 * u, cy - 2 * u, p.line)    // back
            }
            LiftStyle.TOW -> {
                c.drawLine(cx - 4 * u, cy + 3 * u, cx + 4 * u, cy - 3 * u, p.line)
                c.drawLine(cx - 1.5f * u, cy + 1 * u, cx - 0.5f * u, cy + 4 * u, p.line)
            }
            LiftStyle.CARPET -> {
                c.drawLine(cx - 4 * u, cy + 2 * u, cx + 4 * u, cy - 1 * u, p.line)
                c.drawLine(cx + 1 * u, cy - 3 * u, cx + 4 * u, cy - 1 * u, p.line)
            }
        }
    }

    // ---- run lines on screen

    /** A run as projected this frame: screen polylines split where the line leaves the view or hides behind terrain. */
    class ScreenTrail(val trail: DrawnTrail, val parts: List<List<ScreenPt>>) {
        val screenLength: Float = parts.sumOf { part -> part.zipWithNext().sumOf { (a, b) -> hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()) } }.toFloat()
    }

    /**
     * Projects every run, densified every [stepM] metres. [at] gives the screen point of a ground
     * spot (null when behind the camera); [visible] says whether terrain hides it.
     */
    fun project(trails: List<DrawnTrail>, at: (Enu) -> ScreenPt?, visible: (Enu) -> Boolean, w: Int, h: Int, stepM: Double = 6.0): List<ScreenTrail> =
        trails.map { t ->
            val parts = ArrayList<List<ScreenPt>>()
            for (pts in t.lines) {
                var cur = ArrayList<ScreenPt>()
                for (e in Polyline.resample(pts, stepM)) {
                    val s = at(e)?.takeIf { visible(e) && it.x > -w && it.x < 2 * w && it.y > -h && it.y < 2 * h }
                    if (s == null) { if (cur.size >= 2) parts += cur; cur = ArrayList(); continue }
                    cur += s
                }
                if (cur.size >= 2) parts += cur
            }
            ScreenTrail(t, parts)
        }

    private fun path(part: List<ScreenPt>) = Path().apply { moveTo(part[0].x, part[0].y); for (i in 1 until part.size) lineTo(part[i].x, part[i].y) }

    /**
     * Runs as continuous coloured lines with a white casing (so they read on light snow and on
     * each other), the selected run on top with a glow; the others dimmed while one is selected.
     */
    fun drawRuns(c: Canvas, p: Paints, runs: List<ScreenTrail>, selectedKey: String?, widthDp: Float) {
        val ordered = runs.sortedBy { it.trail.key == selectedKey }
        for (r in ordered) {
            val sel = r.trail.key == selectedKey
            val dim = selectedKey != null && !sel
            val w = (if (sel) widthDp + 3.5f else widthDp) * p.d
            val col = color(r.trail.rating)
            for (part in r.parts) {
                val pa = path(part)
                p.line.pathEffect = null
                if (sel) { p.line.color = col; p.line.alpha = 80; p.line.strokeWidth = w + 12 * p.d; c.drawPath(pa, p.line) }
                p.line.color = if (r.trail.rating == Rating.BLACK && !dim) Color.WHITE else Color.argb(if (dim) 120 else 235, 255, 255, 255)
                p.line.strokeWidth = w + (if (r.trail.rating == Rating.BLACK) 4f else 3f) * p.d
                c.drawPath(pa, p.line)
                p.line.color = col; p.line.alpha = if (dim) 110 else 255; p.line.strokeWidth = w
                if (r.trail.rating == Rating.UNRATED) p.line.pathEffect = DashPathEffect(floatArrayOf(8 * p.d, 5 * p.d), 0f)
                c.drawPath(pa, p.line)
                p.line.pathEffect = null; p.line.alpha = 255
            }
        }
    }

    // ---- labels

    /** A placed label: a (possibly rotated) box, plus a leader line to its run when it sits away from it. */
    class LabelBox(
        val key: String, val text: String, val cx: Float, val cy: Float, val w: Float, val h: Float, val angleDeg: Float,
        val anchorX: Float = Float.NaN, val anchorY: Float = Float.NaN, val lift: Boolean = false,
        /** Text size in sp. */
        val textSize: Float = 14.5f,
    ) {
        val hasLeader get() = !anchorX.isNaN()
        private val ca = cos(Math.toRadians(angleDeg.toDouble())).toFloat()
        private val sa = sin(Math.toRadians(angleDeg.toDouble())).toFloat()
        fun corners(): FloatArray {
            val hw = w / 2; val hh = h / 2
            val out = FloatArray(8)
            var i = 0
            for ((dx, dy) in listOf(-hw to -hh, hw to -hh, hw to hh, -hw to hh)) {
                out[i++] = cx + dx * ca - dy * sa; out[i++] = cy + dx * sa + dy * ca
            }
            return out
        }
        fun contains(x: Float, y: Float): Boolean {
            val dx = x - cx; val dy = y - cy
            return kotlin.math.abs(dx * ca + dy * sa) <= w / 2 && kotlin.math.abs(-dx * sa + dy * ca) <= h / 2
        }
        /** Separating-axis test between two rotated boxes, [margin] px apart at least. */
        fun intersects(o: LabelBox, margin: Float): Boolean {
            val a = grow(margin).corners(); val b = o.corners()
            for (box in listOf(this, o)) {
                val axes = listOf(box.ca to box.sa, -box.sa to box.ca)
                for ((ax, ay) in axes) {
                    var minA = Float.MAX_VALUE; var maxA = -Float.MAX_VALUE; var minB = Float.MAX_VALUE; var maxB = -Float.MAX_VALUE
                    for (k in 0 until 4) {
                        val pa = a[2 * k] * ax + a[2 * k + 1] * ay; minA = minOf(minA, pa); maxA = maxOf(maxA, pa)
                        val pb = b[2 * k] * ax + b[2 * k + 1] * ay; minB = minOf(minB, pb); maxB = maxOf(maxB, pb)
                    }
                    if (maxA < minB || maxB < minA) return false
                }
            }
            return true
        }
        fun grow(m: Float) = LabelBox(key, text, cx, cy, w + 2 * m, h + 2 * m, angleDeg)
        fun bounds(): RectF { val k = corners(); return RectF(minOf(k[0], k[2], k[4], k[6]), minOf(k[1], k[3], k[5], k[7]), maxOf(k[0], k[2], k[4], k[6]), maxOf(k[1], k[3], k[5], k[7])) }
        companion object { fun of(r: RectF, key: String = "") = LabelBox(key, "", r.centerX(), r.centerY(), r.width(), r.height(), 0f) }
    }

    class LabelLayout(val placed: List<LabelBox>, val missing: List<String>)

    private fun labelText(t: DrawnTrail) = (if (t.rating == Rating.BLACK) "◆ " else "") + t.label

    /**
     * Places every name, most important first (the selected run, then verified named runs by
     * length, then lifts). Each run tries, in order:
     *  1. along its own line (rotated with it), at several points, where the line is straight
     *     enough for the label's length;
     *  2. just beside the line, level;
     *  3. a level callout further away with a leader line back to the run.
     * A label never overlaps another label, the reserved areas (buttons, cards) or the screen edge.
     * [missing] lists named runs with a visible line that still found no place.
     */
    fun layoutLabels(
        p: Paints, w: Int, h: Int, reserved: List<RectF>,
        runs: List<ScreenTrail>, lifts: List<DrawnLift>, selectedKey: String?, showNames: Boolean, showLifts: Boolean,
        at: (Enu, Float) -> ScreenPt?,
    ): LabelLayout {
        val blocked = ArrayList<LabelBox>(); reserved.forEach { blocked += LabelBox.of(it) }
        val placed = ArrayList<LabelBox>()
        val missing = ArrayList<String>()
        val margin = 3 * p.d
        val edge = 4 * p.d
        fun fits(b: LabelBox): Boolean {
            val r = b.bounds()
            if (r.left < edge || r.top < edge || r.right > w - edge || r.bottom > h - edge) return false
            return blocked.none { it.intersects(b, margin) }
        }
        fun leaderClear(ax: Float, ay: Float, b: LabelBox): Boolean {
            for (k in 1..7) {
                val t = k / 8f
                val x = ax + (b.cx - ax) * t; val y = ay + (b.cy - ay) * t
                if (blocked.any { it.contains(x, y) }) return false
            }
            return true
        }
        val order = runs.filter { it.parts.isNotEmpty() }.sortedWith(compareByDescending<ScreenTrail> { it.trail.key == selectedKey }
            .thenByDescending { it.trail.trail?.status == BuckHillTrails.Status.VERIFIED }.thenByDescending { it.trail.name != null }
            .thenByDescending { it.trail.lengthM })
        for (r0 in order) {
            val t = r0.trail
            val sel = t.key == selectedKey
            if (t.name == null && !sel) continue
            if (!showNames && !sel) continue
            // Only the part of the run that is on screen (clear of the edges) can carry its name.
            val inset = 6 * p.d
            val onScreen = ArrayList<List<ScreenPt>>()
            for (part in r0.parts) {
                var cur = ArrayList<ScreenPt>()
                for (q in part) {
                    if (q.x in inset..(w - inset) && q.y in inset..(h - inset)) cur += q
                    else { if (cur.size >= 2) onScreen += cur; cur = ArrayList() }
                }
                if (cur.size >= 2) onScreen += cur
            }
            val r = ScreenTrail(t, onScreen)
            if (r.screenLength < 14 * p.d && !sel) continue // (almost) off screen: nothing to name
            val text = labelText(t)
            // Full size first; a tight spot gets a slightly smaller label rather than none.
            var box: LabelBox? = null
            for (size in if (sel) floatArrayOf(16f, 14f) else floatArrayOf(14.5f, 12.5f)) {
                p.text.textSize = size * p.d
                val bw = p.text.measureText(text) + 16 * p.d
                val bh = (size * 1.52f) * p.d
                box = placeOne(r, text, bw, bh, ::fits, ::leaderClear, p.d)?.let { LabelBox(it.key, it.text, it.cx, it.cy, it.w, it.h, it.angleDeg, it.anchorX, it.anchorY, textSize = size) }
                if (box != null) break
            }
            if (box != null) { placed += box; blocked += box } else missing += t.key
        }
        if (showLifts && showNames) for (l in lifts) {
            p.text.textSize = 13f * p.d
            val bw = p.text.measureText(l.name) + 38 * p.d
            val bh = 21f * p.d
            val elev = if (l.style == LiftStyle.CHAIR) 8f else 1.2f
            loop@ for (f in doubleArrayOf(0.5, 0.3, 0.7)) for (pts in l.lines.filter { it.size >= 2 }) {
                val s = at(Polyline.at(pts, Polyline.length(pts) * f).first, elev) ?: continue
                for (off in floatArrayOf(-15f, 15f)) {
                    val b = LabelBox(l.key, l.name, s.x, s.y + off * p.d, bw, bh, 0f, lift = true)
                    if (fits(b)) { placed += b; blocked += b; break@loop }
                }
            }
        }
        return LabelLayout(placed, missing)
    }

    private fun placeOne(r: ScreenTrail, text: String, bw: Float, bh: Float, fits: (LabelBox) -> Boolean,
                         leaderClear: (Float, Float, LabelBox) -> Boolean, d: Float): LabelBox? {
        val key = r.trail.key
        // Walk each visible part by screen distance.
        val fractions = floatArrayOf(0.5f, 0.38f, 0.62f, 0.26f, 0.74f, 0.15f, 0.85f)
        val parts = r.parts.sortedByDescending { part -> part.zipWithNext().sumOf { (a, b) -> hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()) } }
        fun pointAt(part: List<ScreenPt>, s: Float): ScreenPt {
            var rest = s
            for (i in 0 until part.size - 1) {
                val a = part[i]; val b = part[i + 1]
                val l = hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()).toFloat()
                if (rest <= l && l > 0) { val k = rest / l; return ScreenPt(a.x + k * (b.x - a.x), a.y + k * (b.y - a.y)) }
                rest -= l
            }
            return part.last()
        }
        fun lengthOf(part: List<ScreenPt>) = part.zipWithNext().sumOf { (a, b) -> hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()) }.toFloat()
        // 1. Along the line.
        for (part in parts) {
            val len = lengthOf(part)
            if (len < bw * 1.05f) continue
            for (f in fractions) {
                val s = (len * f).coerceIn(bw / 2, len - bw / 2)
                val a = pointAt(part, s - bw / 2); val b = pointAt(part, s + bw / 2); val m = pointAt(part, s)
                // Straight enough: the middle of the line stays within the label's height of the chord.
                val cx = (a.x + b.x) / 2; val cy = (a.y + b.y) / 2
                if (hypot((m.x - cx).toDouble(), (m.y - cy).toDouble()) > bh * 0.45) continue
                var ang = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
                if (ang > 90) ang -= 180; if (ang < -90) ang += 180
                if (kotlin.math.abs(ang) > 75) continue
                val box = LabelBox(key, text, m.x, m.y, bw, bh, ang)
                if (fits(box)) return box
            }
        }
        // 2. Beside the line, level.
        val anchors = ArrayList<ScreenPt>()
        for (part in parts) { val len = lengthOf(part); for (f in fractions) anchors += pointAt(part, len * f) }
        for (s in anchors) for (off in floatArrayOf(-1f, 1f)) {
            val box = LabelBox(key, text, s.x, s.y + off * (bh / 2 + 5 * d), bw, bh, 0f)
            if (fits(box)) return box
        }
        // 3. A callout with a leader line.
        for (dist in floatArrayOf(34f, 56f, 80f, 110f, 150f, 200f)) for (s in anchors) for (k in 0 until 12) {
            val ang = Math.toRadians(-90.0 + k * 30.0)
            val bx = s.x + (cos(ang) * (dist * d + bw / 2 * kotlin.math.abs(cos(ang)))).toFloat()
            val by = s.y + (sin(ang) * (dist * d + bh / 2 * kotlin.math.abs(sin(ang)))).toFloat()
            val box = LabelBox(key, text, bx, by, bw, bh, 0f, s.x, s.y)
            if (fits(box) && leaderClear(s.x, s.y, box)) return box
        }
        return null
    }

    /** Draws a label layout: leaders first, then pills (rating colour; lifts white with an icon). */
    fun drawLabels(c: Canvas, p: Paints, layout: LabelLayout, trails: Map<String, DrawnTrail>, lifts: Map<String, DrawnLift>, selectedKey: String?) {
        for (b in layout.placed) if (b.hasLeader) {
            val t = trails[b.key]
            p.line.pathEffect = null
            p.line.color = Color.argb(200, 10, 19, 34); p.line.strokeWidth = 3.5f * p.d
            c.drawLine(b.anchorX, b.anchorY, b.cx, b.cy, p.line)
            p.line.color = Color.WHITE; p.line.strokeWidth = 1.6f * p.d
            c.drawLine(b.anchorX, b.anchorY, b.cx, b.cy, p.line)
            p.fill.color = Color.WHITE; c.drawCircle(b.anchorX, b.anchorY, 4.5f * p.d, p.fill)
            p.fill.color = t?.let { color(it.rating) } ?: LIFT_COLOR; c.drawCircle(b.anchorX, b.anchorY, 3f * p.d, p.fill)
        }
        for (b in layout.placed) {
            val sel = b.key == selectedKey
            c.save()
            c.translate(b.cx, b.cy); c.rotate(b.angleDeg)
            val r = RectF(-b.w / 2, -b.h / 2, b.w / 2, b.h / 2)
            val rad = b.h / 2
            if (b.lift) {
                val l = lifts[b.key]
                p.text.textSize = 13f * p.d
                p.fill.color = Color.argb(225, 10, 19, 34); c.drawRoundRect(grown(r, 1.5f * p.d), rad, rad, p.fill)
                p.fill.color = Color.WHITE; c.drawRoundRect(r, rad, rad, p.fill)
                l?.let { liftIcon(c, p, it.style, r.left + 13 * p.d, 0f, 8f * p.d) }
                p.text.color = Color.rgb(20, 24, 34); p.text.textAlign = Paint.Align.LEFT
                c.drawText(b.text, r.left + 26 * p.d, p.text.textSize * 0.36f, p.text)
            } else {
                val t = trails[b.key]
                val rating = t?.rating ?: Rating.UNRATED
                p.text.textSize = b.textSize * p.d
                if (sel) { p.fill.color = Color.WHITE; c.drawRoundRect(grown(r, 3.5f * p.d), rad + 3.5f * p.d, rad + 3.5f * p.d, p.fill) }
                p.fill.color = if (rating == Rating.BLACK) Color.WHITE else Color.argb(235, 10, 19, 34)
                c.drawRoundRect(grown(r, 1.5f * p.d), rad + 1.5f * p.d, rad + 1.5f * p.d, p.fill)
                p.fill.color = color(rating); c.drawRoundRect(r, rad, rad, p.fill)
                p.text.color = if (rating == Rating.PARK) Color.rgb(30, 20, 5) else Color.WHITE
                p.text.textAlign = Paint.Align.CENTER
                c.drawText(b.text, 0f, p.text.textSize * 0.36f, p.text)
            }
            p.text.textAlign = Paint.Align.LEFT
            c.restore()
        }
    }

    private fun grown(r: RectF, m: Float) = RectF(r.left - m, r.top - m, r.right + m, r.bottom + m)

    /** Legend strip: difficulty symbols on one row, lift line styles on the next. Returns its rect (reserved for labels). */
    fun legendRect(p: Paints, x: Float, bottom: Float): RectF = RectF(x, bottom - 50 * p.d, x + 352 * p.d, bottom)

    fun drawLegend(c: Canvas, p: Paints, r: RectF) {
        p.fill.color = Color.argb(215, 10, 19, 34)
        c.drawRoundRect(r, 10 * p.d, 10 * p.d, p.fill)
        val old = p.small.textSize
        p.small.textSize = 11.5f * p.d
        var x = r.left + 9 * p.d
        var y = r.top + 19 * p.d
        for (rt in listOf(Rating.GREEN, Rating.BLUE, Rating.BLACK, Rating.PARK)) {
            p.line.pathEffect = null
            p.line.color = Color.WHITE; p.line.strokeWidth = 7f * p.d
            c.drawLine(x, y - 4 * p.d, x + 16 * p.d, y - 4 * p.d, p.line)
            p.line.color = color(rt); p.line.strokeWidth = 4.5f * p.d
            c.drawLine(x, y - 4 * p.d, x + 16 * p.d, y - 4 * p.d, p.line)
            p.small.color = Style.TEXT
            val label = rt.symbol + " " + when (rt) { Rating.GREEN -> "Easy"; Rating.BLUE -> "Intermediate"; Rating.BLACK -> "Expert"; else -> "Park" }
            c.drawText(label, x + 21 * p.d, y, p.small)
            x += 21 * p.d + p.small.measureText(label) + 12 * p.d
        }
        x = r.left + 9 * p.d; y = r.top + 41 * p.d
        for (st in listOf(LiftStyle.CHAIR, LiftStyle.TOW, LiftStyle.CARPET)) {
            when (st) {
                LiftStyle.CHAIR -> { p.line.color = LIFT_COLOR; p.line.strokeWidth = 3.2f * p.d; p.line.pathEffect = null }
                LiftStyle.TOW -> { p.line.color = LIFT_COLOR; p.line.strokeWidth = 2.6f * p.d; p.line.pathEffect = p.dash }
                else -> { p.line.color = CARPET_COLOR; p.line.strokeWidth = 5f * p.d; p.line.pathEffect = p.dots }
            }
            c.drawLine(x, y - 4 * p.d, x + 20 * p.d, y - 4 * p.d, p.line)
            p.line.pathEffect = null
            if (st == LiftStyle.CHAIR) { p.fill.color = LIFT_COLOR; c.drawCircle(x + 10 * p.d, y - 4 * p.d, 2.6f * p.d, p.fill) }
            p.small.color = Style.TEXT
            c.drawText(st.label, x + 25 * p.d, y, p.small)
            x += 25 * p.d + p.small.measureText(st.label) + 16 * p.d
        }
        p.small.textSize = old
    }
}
