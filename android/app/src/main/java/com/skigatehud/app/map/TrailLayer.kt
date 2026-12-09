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
import kotlin.math.hypot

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
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13.5f * d; typeface = Style.CONDENSED; textAlign = Paint.Align.LEFT }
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

    /** One name label: a rounded pill with an outline; returns its rect. */
    private fun pillRect(p: Paints, text: String, x: Float, y: Float, icon: Boolean): RectF {
        val w = p.text.measureText(text) + (if (icon) 22f else 0f) * p.d
        val h = 19f * p.d
        return RectF(x - w / 2 - 7 * p.d, y - h / 2, x + w / 2 + 7 * p.d, y + h / 2)
    }

    fun drawPill(c: Canvas, p: Paints, r: RectF, text: String, bg: Int, fg: Int, border: Int, liftStyle: LiftStyle? = null, selected: Boolean = false) {
        val rad = r.height() / 2
        p.fill.color = border; c.drawRoundRect(r.left - 1.5f * p.d, r.top - 1.5f * p.d, r.right + 1.5f * p.d, r.bottom + 1.5f * p.d, rad + 1.5f * p.d, rad + 1.5f * p.d, p.fill)
        if (selected) { p.fill.color = Color.WHITE; c.drawRoundRect(r.left - 3.5f * p.d, r.top - 3.5f * p.d, r.right + 3.5f * p.d, r.bottom + 3.5f * p.d, rad + 3.5f * p.d, rad + 3.5f * p.d, p.fill)
            p.fill.color = border; c.drawRoundRect(r.left - 1.5f * p.d, r.top - 1.5f * p.d, r.right + 1.5f * p.d, r.bottom + 1.5f * p.d, rad + 1.5f * p.d, rad + 1.5f * p.d, p.fill) }
        p.fill.color = bg; c.drawRoundRect(r, rad, rad, p.fill)
        var tx = r.left + 7 * p.d
        if (liftStyle != null) { liftIcon(c, p, liftStyle, tx + 7 * p.d, r.centerY(), 7.5f * p.d); tx += 18 * p.d }
        p.text.color = fg
        c.drawText(text, tx, r.centerY() + p.text.textSize * 0.35f, p.text)
    }

    /**
     * Places labels greedily, most important first (the selected run, then longer runs, then
     * lifts): each label tries several points along its line and is skipped if every spot
     * would overlap a label already placed or leave the screen.
     */
    fun drawLabels(
        c: Canvas, p: Paints, w: Int, h: Int, reserved: List<RectF>,
        trails: List<DrawnTrail>, lifts: List<DrawnLift>, selectedKey: String?, showNames: Boolean, showLifts: Boolean,
        at: (Enu, Float) -> ScreenPt?,
    ): List<Pair<RectF, String>> {
        val placed = ArrayList<RectF>(reserved)
        val hits = ArrayList<Pair<RectF, String>>()
        val margin = 3 * p.d
        fun fits(r: RectF) = r.left >= 4 * p.d && r.top >= 4 * p.d && r.right <= w - 4 * p.d && r.bottom <= h - 4 * p.d &&
            placed.none { RectF.intersects(it, RectF(r.left - margin, r.top - margin, r.right + margin, r.bottom + margin)) }
        fun candidates(lines: List<List<Enu>>, elev: Float): List<ScreenPt> {
            val out = ArrayList<ScreenPt>()
            for (f in doubleArrayOf(0.5, 0.35, 0.65, 0.2, 0.8)) for (pts in lines.sortedByDescending { Polyline.length(it) }) {
                if (pts.size < 2) continue
                at(Polyline.at(pts, Polyline.length(pts) * f).first, elev)?.let { out += it }
            }
            return out
        }
        val order = trails.sortedWith(compareByDescending<DrawnTrail> { it.key == selectedKey }.thenByDescending { it.name != null }.thenByDescending { it.lengthM })
        for (t in order) {
            val sel = t.key == selectedKey
            if (!showNames && !sel) continue
            if (t.name == null && !sel) continue
            val text = (if (t.rating == Rating.BLACK) "◆ " else "") + t.label
            val pts = candidates(t.lines, 1.5f)
            // Above the line first, then below it.
            val rects = listOf(-13f, 13f).flatMap { off -> pts.map { pillRect(p, text, it.x, it.y + off * p.d, false) } }
            // The selected run always gets its label: the first free spot, else the first spot on screen.
            val forced = if (sel && rects.none { fits(it) }) rects.firstOrNull() else null
            for (r in rects) {
                if (!fits(r) && r !== forced) continue
                val bg = color(t.rating)
                val fg = if (t.rating == Rating.PARK) Color.rgb(30, 20, 5) else Color.WHITE
                drawPill(c, p, r, text, bg, fg, if (t.rating == Rating.BLACK) Color.WHITE else Color.argb(230, 10, 19, 34), selected = sel)
                placed += r; hits += r to t.key; break
            }
        }
        if (showLifts && showNames) for (l in lifts) {
            val elev = if (l.style == LiftStyle.CHAIR) 8f else 1.2f
            for (r in listOf(-14f, 14f).flatMap { off -> candidates(l.lines, elev).map { s -> pillRect(p, l.name, s.x, s.y + off * p.d, true) } }) {
                if (!fits(r)) continue
                drawPill(c, p, r, l.name, Color.WHITE, Color.rgb(20, 24, 34), Color.argb(220, 10, 19, 34), l.style)
                placed += r; hits += r to l.key; break
            }
        }
        return hits
    }

    /** Legend card: difficulty symbols (left) and lift line styles (right). Returns its rect (reserved for labels). */
    fun legendRect(p: Paints, x: Float, bottom: Float): RectF = RectF(x, bottom - 104 * p.d, x + 262 * p.d, bottom)

    fun drawLegend(c: Canvas, p: Paints, r: RectF) {
        p.fill.color = Color.argb(225, 10, 19, 34)
        c.drawRoundRect(r, 12 * p.d, 12 * p.d, p.fill)
        val row = 18 * p.d
        var y = r.top + 18 * p.d
        var x = r.left + 10 * p.d
        p.small.color = Style.DIM
        c.drawText("TRAILS", x, y, p.small)
        for (rt in listOf(Rating.GREEN, Rating.BLUE, Rating.BLACK, Rating.PARK)) {
            y += row
            p.line.pathEffect = null
            p.line.color = if (rt == Rating.BLACK) Color.WHITE else color(rt); p.line.strokeWidth = 7f * p.d
            c.drawLine(x, y - 4 * p.d, x + 20 * p.d, y - 4 * p.d, p.line)
            if (rt == Rating.BLACK) { p.line.color = color(rt); p.line.strokeWidth = 4.5f * p.d; c.drawLine(x, y - 4 * p.d, x + 20 * p.d, y - 4 * p.d, p.line) }
            p.small.color = Style.TEXT
            c.drawText(rt.symbol + " " + (if (rt == Rating.PARK) "Park" else rt.label), x + 27 * p.d, y, p.small)
        }
        x = r.left + 148 * p.d; y = r.top + 18 * p.d
        p.small.color = Style.DIM
        c.drawText("LIFTS", x, y, p.small)
        for (st in listOf(LiftStyle.CHAIR, LiftStyle.TOW, LiftStyle.CARPET)) {
            y += row
            when (st) {
                LiftStyle.CHAIR -> { p.line.color = LIFT_COLOR; p.line.strokeWidth = 3.2f * p.d; p.line.pathEffect = null }
                LiftStyle.TOW -> { p.line.color = LIFT_COLOR; p.line.strokeWidth = 2.6f * p.d; p.line.pathEffect = p.dash }
                else -> { p.line.color = CARPET_COLOR; p.line.strokeWidth = 5f * p.d; p.line.pathEffect = p.dots }
            }
            c.drawLine(x, y - 4 * p.d, x + 20 * p.d, y - 4 * p.d, p.line)
            p.line.pathEffect = null
            if (st == LiftStyle.CHAIR) { p.fill.color = LIFT_COLOR; c.drawCircle(x + 10 * p.d, y - 4 * p.d, 2.6f * p.d, p.fill) }
            p.small.color = Style.TEXT
            c.drawText(st.label, x + 27 * p.d, y, p.small)
        }
    }
}
