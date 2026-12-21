package com.skigatehud.app.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.skigatehud.app.ui.Style
import com.skigatehud.core.ScreenMath
import com.skigatehud.core.geo.Contours
import com.skigatehud.core.geo.Enu
import com.skigatehud.core.geo.FeatureKind
import com.skigatehud.core.geo.TrailMapBase

/**
 * The base layer of the 2D trail map, drawn on the CPU under the runs, lifts and names:
 * shaded relief of the real lidar terrain, contour lines, trees, buildings, parking, the tubing
 * hill and the ski-area boundary from OpenStreetMap, and the base-area marker. Everything is in
 * ground metres and drawn through the orthographic view of [screenMath].
 */
class TrailBaseMap(context: Context, private val screenMath: () -> ScreenMath?) : View(context) {

    class Feature(val kind: FeatureKind, val name: String?, val points: List<Enu>)

    /** The data to draw. Paths are built once per change, in ground coordinates (x = east, y = north). */
    class Data(
        val relief: TrailMapBase.Raster?,
        val features: List<Feature>,
        val boundary: List<List<Enu>>,
        val contours: List<Contours.Line>,
        /** Main Chalet centre, or null when the map data has no such building. */
        val baseArea: Enu?,
        val baseAreaName: String?,
        /** Centre of the runs, to keep the base-area label off them. */
        val runsCenter: Enu? = null,
    )

    var data: Data? = null
        set(v) { field = v; build(); invalidate() }
    var showContours = true
        set(v) { field = v; invalidate() }
    var showNames = true
        set(v) { field = v; invalidate() }
    /** Screen box of the base-area marker and label from the last draw (the run names keep clear of it). */
    var baseLabel: android.graphics.RectF? = null; private set

    private val d = resources.displayMetrics.density
    private var bitmap: Bitmap? = null
    private class Shape(val kind: FeatureKind, val name: String?, val path: Path, val center: Enu)
    private var shapes: List<Shape> = emptyList()
    private var boundary: List<Path> = emptyList()
    private var minor: Path = Path(); private var major: Path = Path()

    private val m = Matrix(); private val bm = Matrix(); private val tmp = Path()
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Style.CONDENSED }
    private val halo = Paint(text).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }

    /** Area outside the terrain data: a calm dark slate, so the lidar square doesn't look like snow. */
    val outside = Color.parseColor("#1E293B")

    private fun build() {
        val dt = data ?: run { bitmap = null; shapes = emptyList(); boundary = emptyList(); return }
        bitmap = dt.relief?.let { Bitmap.createBitmap(it.pixels, it.width, it.height, Bitmap.Config.ARGB_8888) }
        fun path(pts: List<Enu>, close: Boolean) = Path().apply {
            moveTo(pts[0].east.toFloat(), pts[0].north.toFloat())
            for (i in 1 until pts.size) lineTo(pts[i].east.toFloat(), pts[i].north.toFloat())
            if (close) close()
        }
        shapes = dt.features.filter { it.points.size >= 3 }.map { Shape(it.kind, it.name, path(it.points, true), TrailMapBase.centroid(it.points)) }
            // Trees first, then parking, tubing hill, buildings on top.
            .sortedBy { when (it.kind) { FeatureKind.WOOD -> 0; FeatureKind.PARKING -> 1; FeatureKind.SLED -> 2; FeatureKind.BUILDING -> 3 } }
        boundary = dt.boundary.filter { it.size >= 2 }.map { path(it, false) }
        minor = Path(); major = Path()
        for (c in dt.contours) if (c.points.size >= 2) (if (c.elevationM % 25.0 == 0.0) major else minor).addPath(path(c.points, false))
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(outside)
        val sm = screenMath() ?: return
        val dt = data ?: return
        val a = sm.groundAffine()
        m.setValues(floatArrayOf(a[0].toFloat(), a[1].toFloat(), a[2].toFloat(), a[3].toFloat(), a[4].toFloat(), a[5].toFloat(), 0f, 0f, 1f))
        val mpp = sm.metersPerPx

        // Shaded relief.
        val r = dt.relief
        bitmap?.let { b ->
            if (r != null) {
                bm.setValues(floatArrayOf(r.resM.toFloat(), 0f, r.east0.toFloat(), 0f, -r.resM.toFloat(), r.north0.toFloat(), 0f, 0f, 1f))
                bm.postConcat(m)
                canvas.drawBitmap(b, bm, bmpPaint)
            }
        }
        // Contours: 5 m faint, 25 m stronger; thin out when zoomed far out.
        if (showContours) {
            if (mpp < 2.2) { minor.transform(m, tmp); line.color = Color.argb(60, 70, 86, 110); line.strokeWidth = 0.8f * d; canvas.drawPath(tmp, line) }
            major.transform(m, tmp); line.color = Color.argb(105, 70, 86, 110); line.strokeWidth = 1.2f * d; canvas.drawPath(tmp, line)
        }
        // Outlines.
        for (s in shapes) {
            s.path.transform(m, tmp)
            when (s.kind) {
                FeatureKind.WOOD -> { fill.color = Color.argb(120, 92, 140, 104); canvas.drawPath(tmp, fill)
                    line.color = Color.argb(110, 58, 104, 72); line.strokeWidth = 0.8f * d; canvas.drawPath(tmp, line) }
                FeatureKind.PARKING -> { fill.color = Color.argb(200, 168, 176, 188); canvas.drawPath(tmp, fill)
                    line.color = Color.argb(200, 120, 130, 145); line.strokeWidth = 1f * d; canvas.drawPath(tmp, line) }
                FeatureKind.SLED -> { fill.color = Color.argb(70, 255, 176, 32); canvas.drawPath(tmp, fill)
                    line.color = Color.argb(150, 214, 140, 20); line.strokeWidth = 1.2f * d; canvas.drawPath(tmp, line) }
                FeatureKind.BUILDING -> { fill.color = if (s.name != null) Color.parseColor("#4B5568") else Color.parseColor("#7A8597"); canvas.drawPath(tmp, fill)
                    line.color = Color.parseColor("#2F3747"); line.strokeWidth = 1f * d; canvas.drawPath(tmp, line) }
            }
        }
        // Ski-area boundary: dashed.
        line.color = Color.argb(200, 31, 95, 224); line.strokeWidth = 1.8f * d; line.pathEffect = DashPathEffect(floatArrayOf(7 * d, 5 * d), 0f)
        for (p in boundary) { p.transform(m, tmp); canvas.drawPath(tmp, line) }
        line.pathEffect = null

        val pts = FloatArray(2)
        fun screen(e: Enu): Pair<Float, Float> { pts[0] = e.east.toFloat(); pts[1] = e.north.toFloat(); m.mapPoints(pts); return pts[0] to pts[1] }
        // Parking "P" and building names (close-up only, so they don't crowd the runs).
        for (s in shapes) {
            val (x, y) = screen(s.center)
            if (s.kind == FeatureKind.PARKING) {
                fill.color = Style.BLUE_DEEP
                canvas.drawRoundRect(x - 9 * d, y - 9 * d, x + 9 * d, y + 9 * d, 4 * d, 4 * d, fill)
                label(canvas, "P", x, y + 5 * d, 13f, Color.WHITE, null)
            } else if (s.kind == FeatureKind.SLED && showNames && mpp < 1.6) {
                label(canvas, "Tubing hill", x, y, 11.5f, Color.parseColor("#7A4A00"), Color.argb(200, 255, 255, 255))
            } else if (s.kind == FeatureKind.BUILDING && s.name != null && showNames && mpp < 0.4 && s.name != dt.baseAreaName && clear(x, y)) {
                label(canvas, s.name, x, y - 8 * d, 11f, Color.parseColor("#1F2937"), Color.argb(220, 255, 255, 255))
            }
        }
        // Base area marker.
        baseLabel = null
        dt.baseArea?.let { e ->
            val (x, y) = screen(e)
            fill.color = Style.RED
            canvas.drawCircle(x, y, 7 * d, fill)
            line.color = Color.WHITE; line.strokeWidth = 2.5f * d; canvas.drawCircle(x, y, 7 * d, line)
            val t = "BASE AREA" + (dt.baseAreaName?.let { " · $it" } ?: "")
            text.textSize = 13 * d
            // Label on the side away from the runs (the base sits at the foot of the slope, so
            // the label goes further downhill: away from the ski area's centre).
            val (cx, _) = screen(dt.runsCenter ?: e)
            val w = text.measureText(t) + 16 * d
            var left = if (x >= cx) x + 12 * d else x - 12 * d - w
            // Keep it clear of the buttons on the right and the screen edges.
            if (left + w > width - 120 * d) left = x - 12 * d - w
            if (left < 8 * d) left = x + 12 * d
            baseLabel = android.graphics.RectF(minOf(left, x - 9 * d), y - 11 * d, maxOf(left + w, x + 9 * d), y + 11 * d)
            fill.color = Color.argb(235, 10, 19, 34)
            canvas.drawRoundRect(left, y - 10 * d, left + w, y + 10 * d, 10 * d, 10 * d, fill)
            text.color = Color.WHITE; text.textAlign = Paint.Align.LEFT
            canvas.drawText(t, left + 8 * d, y + 5 * d, text); text.textAlign = Paint.Align.CENTER
        }
    }

    /** Away from the top bar and the right-hand buttons. */
    private fun clear(x: Float, y: Float) = y > 70 * d && x < width - 130 * d && x > 20 * d && y < height - 50 * d

    private fun label(c: Canvas, s: String, x: Float, y: Float, sp: Float, color: Int, haloColor: Int?) {
        text.textSize = sp * d; text.color = color
        if (haloColor != null) { halo.textSize = text.textSize; halo.color = haloColor; halo.strokeWidth = 3 * d; c.drawText(s, x, y, halo) }
        c.drawText(s, x, y, text)
    }
}

/**
 * A small locator map for the run card: every run in grey, the selected one in its colour, the
 * base area as a red dot. Same orientation as the 2D trail map (west up, base at the bottom).
 */
class RunLocatorView(context: Context) : View(context) {
    var all: List<List<Enu>> = emptyList()
    var selected: List<List<Enu>> = emptyList()
    var selectedColor: Int = Color.WHITE
    var base: Enu? = null
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)

    fun set(all: List<List<Enu>>, selected: List<List<Enu>>, color: Int, base: Enu?) {
        this.all = all; this.selected = selected; selectedColor = color; this.base = base; invalidate()
    }

    override fun onDraw(c: Canvas) {
        f.color = Color.argb(255, 214, 223, 232); c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 10 * d, 10 * d, f)
        val pts = all.flatten() + listOfNotNull(base)
        if (pts.isEmpty()) return
        // Screen x = north, screen y = east (west up).
        val minX = pts.minOf { it.north }; val maxX = pts.maxOf { it.north }
        val minY = -pts.maxOf { it.east }; val maxY = -pts.minOf { it.east }
        val pad = 7 * d
        val k = minOf((width - 2 * pad) / (maxX - minX).coerceAtLeast(1.0), (height - 2 * pad) / (maxY - minY).coerceAtLeast(1.0))
        val ox = (width - (maxX - minX) * k) / 2; val oy = (height - (maxY - minY) * k) / 2
        fun x(e: Enu) = (ox + (e.north - minX) * k).toFloat()
        fun y(e: Enu) = (oy + (-e.east - minY) * k).toFloat()
        fun draw(lines: List<List<Enu>>) = lines.filter { it.size >= 2 }.forEach { l ->
            val path = Path(); path.moveTo(x(l[0]), y(l[0])); for (i in 1 until l.size) path.lineTo(x(l[i]), y(l[i])); c.drawPath(path, p)
        }
        p.color = Color.argb(150, 120, 132, 150); p.strokeWidth = 1.4f * d; draw(all)
        p.color = Color.WHITE; p.strokeWidth = 5f * d; draw(selected)
        p.color = selectedColor; p.strokeWidth = 3.2f * d; draw(selected)
        base?.let { f.color = Style.RED; c.drawCircle(x(it), y(it), 3.5f * d, f) }
    }
}
