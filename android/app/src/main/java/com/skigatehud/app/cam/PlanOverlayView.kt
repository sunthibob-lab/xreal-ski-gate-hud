package com.skigatehud.app.cam

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import com.skigatehud.core.GateColor
import com.skigatehud.core.cam.CameraCourse
import com.skigatehud.core.cam.CameraPose
import com.skigatehud.core.cam.PlanGeometry
import com.skigatehud.core.cam.Pt
import com.skigatehud.core.cam.V3
import com.skigatehud.core.cam.ViewIntrinsics
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.max

/**
 * Transparent view drawn over the camera preview: projects the virtual gates with the current
 * camera direction. Touch: tap on the snow adds a gate, tap a gate to select it, drag to move it.
 */
class PlanOverlayView(context: Context) : View(context) {

    interface Host {
        fun course(): CameraCourse
        fun pose(): CameraPose
        fun fov(): Pair<Double, Double>
        fun selected(): Int?
        fun locked(): Boolean
        fun glassesView(): Boolean
        fun onTapGround(p: V3?)
        fun onSelect(i: Int)
        fun onDrag(i: Int, p: V3)
        fun onDragEnd(i: Int)
    }

    var host: Host? = null
    var status: String = ""

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * density; color = Color.WHITE }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * density; color = Color.argb(170, 255, 255, 255)
        pathEffect = DashPathEffect(floatArrayOf(8 * density, 6 * density), 0f)
    }
    private val horizon = Paint(line).apply { color = Color.argb(110, 255, 210, 60) }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 15 * density; typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(4 * density, 0f, 0f, Color.BLACK)
    }
    private val banner = Paint(label).apply { textSize = 13 * density; color = Color.rgb(255, 176, 32) }
    private val small = Paint(label).apply { textSize = 12 * density; typeface = Typeface.MONOSPACE; color = Color.rgb(230, 230, 230) }
    private val path = Path()

    private var dragIndex: Int? = null
    private var downX = 0f; private var downY = 0f; private var moved = false

    fun intrinsics(): ViewIntrinsics? {
        val h = host ?: return null
        if (width == 0 || height == 0) return null
        val (hf, vf) = h.fov()
        return ViewIntrinsics(width.toDouble(), height.toDouble(), hf, vf)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val h = host ?: return
        val k = intrinsics() ?: return
        if (h.locked()) {
            canvas.drawColor(Color.BLACK)
            canvas.drawText("Overlay hidden while moving. Stop to plan the course.", 24 * density, height / 2f, banner)
            return
        }
        val pose = h.pose()
        val course = h.course()
        drawHorizon(canvas, pose, k)

        // Course line through the gate bases, in order.
        var prev: Pt? = null
        course.gates.indices.forEach { i ->
            val p = k.project(pose, PlanGeometry.gateBase(course, i))
            if (p != null && prev != null) canvas.drawLine(prev!!.x.toFloat(), prev!!.y.toFloat(), p.x.toFloat(), p.y.toFloat(), line)
            prev = p
        }

        // Gates, far to near so near ones cover far ones.
        val order = course.gates.indices.sortedByDescending { k.depth(pose, PlanGeometry.gateBase(course, it)) }
        val sel = h.selected()
        for (i in order) {
            val quads = PlanGeometry.gateQuads(course, i)
            var top: Pt? = null
            for (q in quads) {
                val pts = q.corners.map { k.project(pose, it) }
                if (pts.any { it == null }) continue
                path.reset()
                path.moveTo(pts[0]!!.x.toFloat(), pts[0]!!.y.toFloat())
                for (j in 1 until pts.size) path.lineTo(pts[j]!!.x.toFloat(), pts[j]!!.y.toFloat())
                path.close()
                fill.color = when (q.color) { GateColor.RED -> Color.argb(235, 255, 26, 20); else -> Color.argb(235, 26, 107, 255) }
                canvas.drawPath(path, fill)
                if (i == sel) canvas.drawPath(path, outline)
                if (q.isPanel) top = Pt((pts[0]!!.x + pts[1]!!.x) / 2, minOf(pts[0]!!.y, pts[1]!!.y))
            }
            val base = k.project(pose, PlanGeometry.gateBase(course, i))
            if (i == sel && base != null) canvas.drawCircle(base.x.toFloat(), base.y.toFloat(), 14 * density, outline)
            top?.let {
                val g = course.gates[i]
                val txt = String.format(Locale.US, "%d · %.0f m", i + 1, g.distanceM)
                canvas.drawText(txt, it.x.toFloat() - label.measureText(txt) / 2, it.y.toFloat() - 8 * density, label)
            }
        }

        if (!h.glassesView()) {
            canvas.drawText("STATIONARY PLANNING · VIRTUAL GATES, NOT ANCHORED TO THE SLOPE", 12 * density, 22 * density, banner)
        }
        var y = height - 10 * density
        for (s in status.lines().reversed()) { canvas.drawText(s, 12 * density, y, small); y -= 16 * density }
        postInvalidateDelayed(33) // ~30 fps is enough to follow the rotation sensor, and saves battery
    }

    /** Where the level horizon (pitch 0) is: a reference for "tap below this line". */
    private fun drawHorizon(canvas: Canvas, pose: CameraPose, k: ViewIntrinsics) {
        val hd = Math.toRadians(pose.headingDeg)
        val a = k.project(pose, V3(Math.sin(hd - 0.6) * 1000, Math.cos(hd - 0.6) * 1000, 0.0))
        val b = k.project(pose, V3(Math.sin(hd + 0.6) * 1000, Math.cos(hd + 0.6) * 1000, 0.0))
        if (a != null && b != null) canvas.drawLine(a.x.toFloat(), a.y.toFloat(), b.x.toFloat(), b.y.toFloat(), horizon)
    }

    @SuppressLint("ClickableViewAccessibility") // taps are also reachable through the side panel buttons
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val h = host ?: return false
        if (h.locked() || h.glassesView()) return false
        val k = intrinsics() ?: return false
        val pose = h.pose()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; moved = false
                dragIndex = PlanGeometry.hitTest(h.course(), pose, k, e.x.toDouble(), e.y.toDouble(), max(48.0, 28.0 * density))
                dragIndex?.let { h.onSelect(it) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (hypot(e.x - downX, e.y - downY) > 10 * density) moved = true
                val i = dragIndex
                if (i != null && moved) PlanGeometry.groundAt(h.course(), pose, k, e.x.toDouble(), e.y.toDouble())?.let { h.onDrag(i, it) }
            }
            MotionEvent.ACTION_UP -> {
                val i = dragIndex
                if (i != null) { if (moved) h.onDragEnd(i) }
                else if (!moved) h.onTapGround(PlanGeometry.groundAt(h.course(), pose, k, e.x.toDouble(), e.y.toDouble()))
                dragIndex = null
            }
            MotionEvent.ACTION_CANCEL -> dragIndex = null
        }
        return true
    }
}
