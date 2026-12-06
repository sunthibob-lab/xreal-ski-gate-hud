package com.skigatehud.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/**
 * Minimal HUD for the XREAL Air 2: a small block in one corner on black. On the Air 2's
 * optical see-through display black is transparent, so everything else stays clear.
 * It shows only speed, run timer, course name, an estimated course-progress bar and GPS
 * status: no gate guidance, no flashing, no animation. Head-locked (the Air 2 is a 3DoF
 * screen in this mode), so it is stable and doesn't need tracking.
 */
class GlassesHudView(context: Context) : View(context) {

    data class State(
        val speed: String = "--",
        val speedLevel: Style.Level = Style.Level.NONE,
        val timer: String = "0:00.0",
        val recording: Boolean = false,
        val course: String? = null,
        /** 0..1, or null when unknown (no course / off course / no GPS). */
        val progress: Double? = null,
        val gpsLevel: Style.Level = Style.Level.NONE,
        val gpsText: String = "GPS",
    )

    enum class Corner { BOTTOM_LEFT, BOTTOM_RIGHT, TOP_LEFT, TOP_RIGHT }

    var state = State()
        set(v) { field = v; invalidate() }
    var corner = Corner.BOTTOM_LEFT
        set(v) { field = v; invalidate() }
    /** Shown under the block for a few seconds after opening. */
    var hint: String? = null
        set(v) { field = v; invalidate() }

    private val d = resources.displayMetrics.density
    // Slightly below full white: bright enough outdoors, not glaring in the glasses.
    private val white = Color.argb(235, 240, 244, 248)
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Style.CONDENSED; color = white }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Style.CONDENSED; color = Color.argb(200, 200, 208, 215) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init { setBackgroundColor(Color.BLACK); contentDescription = "Glasses HUD" }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // The block is at most ~30 % of the width and ~28 % of the height.
        val bw = (width * 0.30f).coerceAtMost(330 * d)
        val bh = (height * 0.28f).coerceAtLeast(110 * d).coerceAtMost(height * 0.4f)
        val m = 24 * d
        val left = if (corner == Corner.BOTTOM_LEFT || corner == Corner.TOP_LEFT) m else width - m - bw
        val top = if (corner == Corner.TOP_LEFT || corner == Corner.TOP_RIGHT) m else height - m - bh
        val s = state

        // Speed (largest), unit.
        big.textSize = bh * 0.46f
        big.color = if (s.speed == "--") Color.argb(150, 120, 130, 140) else white
        val base = top + bh * 0.46f
        canvas.drawText(s.speed, left, base, big)
        val sw = big.measureText(s.speed)
        small.textSize = bh * 0.13f
        canvas.drawText("km/h", left + sw + 6 * d, base, small)

        // Timer on the right of the block, with a small recording dot.
        big.textSize = bh * 0.22f; big.color = white
        val tw = big.measureText(s.timer)
        canvas.drawText(s.timer, left + bw - tw, top + bh * 0.24f, big)
        fill.color = if (s.recording) Style.RED else Color.argb(150, 120, 130, 140)
        canvas.drawCircle(left + bw - tw - 10 * d, top + bh * 0.24f - bh * 0.07f, 4.5f * d, fill)

        // GPS status dot + words.
        fill.color = s.gpsLevel.color
        val gy = top + bh * 0.40f
        small.textSize = bh * 0.12f
        val gt = s.gpsText
        val gw = small.measureText(gt)
        canvas.drawCircle(left + bw - gw - 10 * d, gy - small.textSize * 0.35f, 4.5f * d, fill)
        canvas.drawText(gt, left + bw - gw, gy, small)

        // Course name and estimated progress.
        val cy = top + bh * 0.70f
        small.textSize = bh * 0.13f
        canvas.drawText(ellipsize(s.course ?: "No course", small, bw), left, cy, small)
        val py = top + bh * 0.84f
        rect.set(left, py, left + bw, py + 6 * d)
        fill.color = Color.argb(90, 150, 160, 170)
        canvas.drawRoundRect(rect, 3 * d, 3 * d, fill)
        s.progress?.let { p ->
            rect.set(left, py, left + bw * p.toFloat().coerceIn(0f, 1f), py + 6 * d)
            fill.color = Style.YELLOW // estimate colour
            canvas.drawRoundRect(rect, 3 * d, 3 * d, fill)
        }
        small.textSize = bh * 0.10f
        canvas.drawText(if (s.progress != null) "≈ course progress (GPS estimate)" else "course progress unknown", left, py + 6 * d + bh * 0.12f, small)

        hint?.let {
            small.textSize = 13 * d
            val hy = if (top > height / 2) top - 12 * d else top + bh + 26 * d
            canvas.drawText(it, left, hy, small)
        }
    }

    private fun ellipsize(t: String, p: Paint, w: Float): String {
        if (p.measureText(t) <= w) return t
        var s = t
        while (s.isNotEmpty() && p.measureText("$s…") > w) s = s.dropLast(1)
        return "$s…"
    }
}

/** A thin bar with gate ticks; yellow because course progress is always an estimate. */
class ProgressBarView(context: Context) : View(context) {
    var fraction: Double? = null
        set(v) { field = v; invalidate() }
    /** Gate positions along the course, 0..1. */
    var ticks: List<Double> = emptyList()
        set(v) { field = v; invalidate() }

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    override fun onDraw(canvas: Canvas) {
        val h = 8 * d
        val y = height / 2f - h / 2
        r.set(0f, y, width.toFloat(), y + h)
        p.color = Style.SURFACE2; canvas.drawRoundRect(r, h / 2, h / 2, p)
        fraction?.let {
            r.set(0f, y, width * it.toFloat().coerceIn(0f, 1f), y + h)
            p.color = Style.YELLOW; canvas.drawRoundRect(r, h / 2, h / 2, p)
        }
        ticks.forEachIndexed { i, t ->
            p.color = if (i % 2 == 0) Style.GATE_RED else Style.GATE_BLUE
            canvas.drawCircle((t * width).toFloat().coerceIn(5 * d, width - 5 * d), height / 2f, 5 * d, p)
        }
    }
}
