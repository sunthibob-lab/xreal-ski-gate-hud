package com.skigatehud.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Bars of one metric per run, oldest to newest; the best run is green. */
class ProgressChartView(context: Context) : View(context) {
    var points: List<Pair<Long, Double>> = emptyList()
        set(v) { field = v; invalidate() }
    var format: (Double) -> String = { String.format(Locale.US, "%.0f", it) }
    var emptyText = "Not enough runs yet"

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Style.DIM; textSize = 12 * d; typeface = Style.CONDENSED }
    private val value = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Style.TEXT; textSize = 13 * d; typeface = Style.CONDENSED }
    private val r = RectF()
    private val dateFmt = SimpleDateFormat("d MMM", Locale.getDefault())
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

    override fun onDraw(canvas: Canvas) {
        val pts = points.takeLast(12)
        if (pts.isEmpty()) {
            canvas.drawText(emptyText, 0f, height / 2f, label); return
        }
        val top = 18 * d; val bottom = height - 18 * d
        val maxV = pts.maxOf { it.second }.coerceAtLeast(1e-6)
        val slot = width / pts.size.toFloat()
        val bw = (slot * 0.6f).coerceAtMost(36 * d)
        p.color = Style.STROKE
        canvas.drawLine(0f, bottom, width.toFloat(), bottom, p)
        pts.forEachIndexed { i, (t, v) ->
            val cx = slot * (i + 0.5f)
            val h = ((bottom - top) * (v / maxV)).toFloat()
            r.set(cx - bw / 2, bottom - h, cx + bw / 2, bottom)
            p.color = if (v == maxV) Style.GREEN else Style.BLUE
            canvas.drawRoundRect(r, 4 * d, 4 * d, p)
            val s = format(v)
            canvas.drawText(s, cx - value.measureText(s) / 2, bottom - h - 4 * d, value)
            // Same day as the bar before: show the time instead of repeating the date.
            val sameDay = i > 0 && dateFmt.format(Date(pts[i - 1].first)) == dateFmt.format(Date(t))
            val ds = if (sameDay) timeFmt.format(Date(t)) else dateFmt.format(Date(t))
            canvas.drawText(ds, cx - label.measureText(ds) / 2, height - 4 * d, label)
        }
    }
}
