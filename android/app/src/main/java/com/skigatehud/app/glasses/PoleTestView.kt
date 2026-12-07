package com.skigatehud.app.glasses

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import com.skigatehud.app.ui.Style
import com.skigatehud.core.glasses.SeeThroughSpec
import com.skigatehud.core.glasses.SeeThroughSpec.Visible
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Two real-size slalom poles (Ø 27 mm × 1.80 m, red and blue, 1 m apart) on pure black.
 *
 * On the XREAL Air 2's optical see-through display black pixels emit no light, so the real world
 * stays visible around the poles. Nothing else is drawn: no background, no frame, no camera image.
 *
 * Honest limits, also shown in the app: this is the plain-Android path (no XREAL SDK). It is a
 * shaded picture of a round pole, sized for its distance, but the SAME picture goes to both eyes
 * and it is fixed to your view (no head tracking). True stereo with 3DoF head tracking needs the
 * Unity + XREAL SDK test scene (docs/SEE_THROUGH_TEST.md).
 */
class PoleTestView(context: Context) : View(context) {
    var distanceIndex = SeeThroughSpec.DEFAULT_DISTANCE
        set(v) { field = v.coerceIn(0, SeeThroughSpec.DISTANCES_M.size - 1); invalidate() }
    var visible = Visible.BOTH
        set(v) { field = v; invalidate() }
    /** Small dim help line at the bottom; null hides it (the frame is then only poles on black). */
    var hint: String? = null
        set(v) { field = v; invalidate() }

    val distanceM get() = SeeThroughSpec.DISTANCES_M[distanceIndex]

    private val pole = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cap = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 170, 178, 186); typeface = Style.CONDENSED; textAlign = Paint.Align.CENTER
    }

    init {
        setBackgroundColor(Color.BLACK)
        contentDescription = "See-through test: red and blue pole on black"
    }

    /** Where each pole is drawn for a [w] × [h] frame, assuming the frame fills the Air 2's 46° view. */
    fun poleRects(w: Int, h: Int): List<Pair<Int, RectF>> {
        val ppd = SeeThroughSpec.pixelsPerDegree(w, h)
        val d = distanceM
        val pw = max(2f, (SeeThroughSpec.angularSizeDeg(SeeThroughSpec.POLE_DIAMETER_M, d) * ppd).toFloat())
        val ph = (SeeThroughSpec.angularSizeDeg(SeeThroughSpec.POLE_HEIGHT_M, d) * ppd).toFloat()
        // Centre offset of each pole: half the gap, as an angle.
        val off = (Math.toDegrees(Math.atan(SeeThroughSpec.POLE_GAP_M / 2 / d)) * ppd).toFloat()
        val cx = w / 2f; val cy = h / 2f
        val out = ArrayList<Pair<Int, RectF>>()
        if (visible == Visible.BOTH || visible == Visible.RED) out += Style.GATE_RED to RectF(cx - off - pw / 2, cy - ph / 2, cx - off + pw / 2, cy + ph / 2)
        if (visible == Visible.BOTH || visible == Visible.BLUE) out += Style.GATE_BLUE to RectF(cx + off - pw / 2, cy - ph / 2, cx + off + pw / 2, cy + ph / 2)
        return out
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for ((color, r) in poleRects(width, height)) {
            // Lit from the upper left: dim edge, bright highlight, darker far edge. Never black:
            // black would be invisible on the glasses.
            pole.shader = LinearGradient(r.left, 0f, r.right, 0f,
                intArrayOf(shade(color, 0.42f), shade(color, 1.0f), shade(color, 0.85f), shade(color, 0.38f)),
                floatArrayOf(0f, 0.3f, 0.55f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(r, pole)
            // Rounded top seen slightly from below: a thin lighter ellipse.
            val ch = max(1f, r.width() * 0.35f)
            cap.color = shade(color, 1.0f)
            canvas.drawOval(RectF(r.left, r.top - ch / 2, r.right, r.top + ch / 2), cap)
        }
        hint?.let {
            text.textSize = (height * 0.032f).coerceAtLeast(14f)
            canvas.drawText(it, width / 2f, height - text.textSize, text)
        }
    }

    /** Renders the current frame (without the hint) and counts pixels: is everything but the poles pure black? */
    fun pixelCheck(w: Int = width, h: Int = height): SeeThroughSpec.PixelCheck {
        if (w <= 0 || h <= 0) return SeeThroughSpec.PixelCheck(0, 0, 0)
        val savedHint = hint; hint = null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val oldW = width; val oldH = height
        if (oldW != w || oldH != h) { measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)); layout(0, 0, w, h) }
        draw(Canvas(bmp))
        if (oldW != w || oldH != h) layout(0, 0, oldW, oldH)
        hint = savedHint
        val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h); bmp.recycle()
        // Poles plus a 2 px margin for anti-aliasing and the cap.
        val zones = poleRects(w, h).map { (_, r) -> RectF(r.left - 2, r.top - r.width() - 2, r.right + 2, r.bottom + 2) }
        var black = 0; var outside = 0
        for (y in 0 until h) for (x in 0 until w) {
            val c = px[y * w + x]
            if (c and 0xFFFFFF == 0) { black++; continue }
            if (zones.none { it.contains(x + 0.5f, y + 0.5f) }) outside++
        }
        return SeeThroughSpec.PixelCheck(w * h, black, outside)
    }

    private fun shade(c: Int, k: Float) = Color.rgb((Color.red(c) * k).roundToInt(), (Color.green(c) * k).roundToInt(), (Color.blue(c) * k).roundToInt())
}
