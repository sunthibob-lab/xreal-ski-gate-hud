package com.skigatehud.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/** Thin track with a dot showing the current steering input (-1..1). */
class SteerIndicatorView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.button_stroke); strokeWidth = 4f }
    private val center = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.hud_dim); strokeWidth = 3f }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.accent) }

    var steer: Float = 0f
        set(value) { if (field != value) { field = value; invalidate() } }

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        val left = r; val right = width - r; val cy = height / 2f
        canvas.drawLine(left, cy, right, cy, track)
        val cx = (left + right) / 2
        canvas.drawLine(cx, cy - r * 0.7f, cx, cy + r * 0.7f, center)
        canvas.drawCircle(cx + steer * (right - left) / 2, cy, r * 0.8f, dot)
    }
}
