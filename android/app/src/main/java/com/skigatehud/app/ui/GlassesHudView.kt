package com.skigatehud.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/**
 * Minimal HUD for the XREAL Air 2: one block in a corner on black. On the Air 2's optical
 * see-through display black is transparent, so everything else stays clear.
 * Five things only, large and high-contrast: speed, run timer, course name, estimated gate
 * progress ("≈ Gate 5/14") and a GPS dot. No gate guidance, no arrows, no flashing, no animation.
 * Head-locked (the Air 2 is a 3DoF screen in this mode), so it is stable and needs no tracking.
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
        /** "≈ Gate 5/14", or null when unknown. Always an estimate from GPS position. */
        val gateText: String? = null,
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
    private val white = Color.argb(240, 242, 245, 248)
    private val dim = Color.argb(200, 190, 198, 206)
    private val off = Color.argb(150, 120, 130, 140)
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Style.CONDENSED; color = white }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Style.CONDENSED; color = dim }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    init { setBackgroundColor(Color.BLACK); contentDescription = "Glasses HUD" }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // The block is at most ~34 % of the width and ~34 % of the height: the view ahead stays clear.
        val bw = (width * 0.34f).coerceAtMost(380 * d)
        val bh = (height * 0.34f).coerceAtLeast(120 * d).coerceAtMost(height * 0.45f)
        val m = 24 * d
        val left = if (corner == Corner.BOTTOM_LEFT || corner == Corner.TOP_LEFT) m else width - m - bw
        val top = if (corner == Corner.TOP_LEFT || corner == Corner.TOP_RIGHT) m else height - m - bh
        val s = state

        // 1. Speed: the largest thing, top left of the block.
        big.textSize = bh * 0.52f
        big.color = if (s.speed == "--") off else white
        val base = top + bh * 0.50f
        canvas.drawText(s.speed, left, base, big)
        small.textSize = bh * 0.13f; small.color = dim
        canvas.drawText("km/h", left + big.measureText(s.speed) + 6 * d, base, small)

        // 2. Timer, top right, with a recording dot.
        big.textSize = bh * 0.22f; big.color = if (s.recording) white else dim
        val tw = big.measureText(s.timer)
        val ty = top + bh * 0.22f
        canvas.drawText(s.timer, left + bw - tw, ty, big)
        fill.color = if (s.recording) Style.RED else off
        canvas.drawCircle(left + bw - tw - 11 * d, ty - bh * 0.075f, 5f * d, fill)

        // 3. GPS: a coloured dot and one word, under the timer.
        small.textSize = bh * 0.14f; small.color = dim
        val gy = top + bh * 0.44f
        val gw = small.measureText(s.gpsText)
        fill.color = s.gpsLevel.color
        canvas.drawCircle(left + bw - gw - 11 * d, gy - small.textSize * 0.35f, 5f * d, fill)
        canvas.drawText(s.gpsText, left + bw - gw, gy, small)

        // 4. Course name.
        small.textSize = bh * 0.15f; small.color = dim
        canvas.drawText(ellipsize(s.course ?: "No course", small, bw), left, top + bh * 0.72f, small)

        // 5. Gate progress, estimated.
        big.textSize = bh * 0.20f; big.color = if (s.gateText != null) white else off
        canvas.drawText(s.gateText ?: "Gate –/–", left, top + bh * 0.96f, big)

        hint?.let {
            small.textSize = 13 * d; small.color = dim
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
