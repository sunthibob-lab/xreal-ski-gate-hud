package com.skigatehud.app.glasses

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.skigatehud.core.FrameProjection
import com.skigatehud.core.Mat4
import com.skigatehud.core.SceneFrame

/**
 * Draws a [SceneFrame] (boxes only) with a plain Android Canvas: no OpenGL and no SurfaceView, so the
 * frame is part of the normal window like any other view. Flat-shaded faces in painter's order, with
 * the same view and projection matrices as the GL renderer ([FrameProjection]), stereo included.
 * Background: pure black (#000000), or nothing at all when [transparent].
 */
class CanvasSceneView(context: Context, private val source: () -> SceneFrame) : View(context) {
    var transparent = false
        set(v) { field = v; setBackgroundColor(if (v) Color.TRANSPARENT else Color.BLACK); invalidate() }
    var framesDrawn = 0L; private set

    private val fill = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }
    private val path = Path()
    private val quads = arrayOf(intArrayOf(0, 1, 3, 2), intArrayOf(4, 5, 7, 6), intArrayOf(0, 1, 5, 4), intArrayOf(2, 3, 7, 6), intArrayOf(0, 2, 6, 4), intArrayOf(1, 3, 7, 5))
    private val shade = floatArrayOf(0.8f, 0.8f, 1f, 0.6f, 0.9f, 0.9f)

    init { setBackgroundColor(Color.BLACK) }

    override fun onDraw(canvas: Canvas) {
        framesDrawn++
        val frame = source()
        val eyes = FrameProjection.eyes(frame)
        val eyeW = width / eyes.size
        for ((k, e) in eyes.withIndex()) {
            canvas.save()
            canvas.clipRect(k * eyeW, 0, (k + 1) * eyeW, height)
            drawEye(canvas, frame, e.second, e.first, k * eyeW.toFloat(), eyeW.toFloat())
            canvas.restore()
        }
    }

    private class Face(val xs: FloatArray, val ys: FloatArray, val depth: Float, val color: Int)

    private fun drawEye(canvas: Canvas, frame: SceneFrame, c: com.skigatehud.core.CameraPose, eye: Int, x0: Float, w: Float) {
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val vp = Mat4.multiply(FrameProjection.projection(frame, w / h, eye), FrameProjection.view(frame, c))
        val faces = ArrayList<Face>()
        for (b in frame.boxes) {
            val m = Mat4.multiply(vp, Mat4.boxModel(b))
            val pts = (0 until 8).map { k -> Mat4.transform(m, if (k and 4 != 0) 0.5f else -0.5f, if (k and 2 != 0) 0.5f else -0.5f, if (k and 1 != 0) 0.5f else -0.5f) }
            if (pts.any { it[3] <= 0.05f }) continue
            val sx = FloatArray(8) { x0 + (pts[it][0] / pts[it][3] + 1) / 2 * w }
            val sy = FloatArray(8) { (1 - pts[it][1] / pts[it][3]) / 2 * h }
            val dist = Math.hypot((b.cx - c.eyeX).toDouble(), (b.cz - c.eyeZ).toDouble())
            val fog = (1 - ((dist - frame.fogStart) / (frame.fogEnd - frame.fogStart)).coerceIn(0.0, 1.0)).toFloat()
            quads.forEachIndexed { qi, q ->
                val k = b.intensity * shade[qi] * fog
                faces += Face(FloatArray(4) { sx[q[it]] }, FloatArray(4) { sy[q[it]] }, q.map { pts[it][3] }.average().toFloat(),
                    Color.rgb((b.r * k).coerceIn(0f, 1f), (b.g * k).coerceIn(0f, 1f), (b.b * k).coerceIn(0f, 1f)))
            }
        }
        for (f in faces.sortedByDescending { it.depth }) {
            path.reset(); path.moveTo(f.xs[0], f.ys[0]); for (i in 1..3) path.lineTo(f.xs[i], f.ys[i]); path.close()
            fill.color = f.color
            canvas.drawPath(path, fill)
        }
    }

    /** This view's own pixels (what it gives the window), ARGB, for the black check. */
    fun readPixels(): Triple<IntArray, Int, Int>? {
        if (width <= 0 || height <= 0) return null
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp))
        val px = IntArray(width * height)
        bmp.getPixels(px, 0, width, 0, 0, width, height)
        bmp.recycle()
        return Triple(px, width, height)
    }
}
