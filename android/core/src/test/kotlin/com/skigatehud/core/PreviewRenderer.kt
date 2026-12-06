package com.skigatehud.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Polygon
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.math.max

/**
 * CPU painter's-algorithm renderer for previews and demo videos. Uses the
 * app's SceneBuilder, camera and SceneShading, so frames match the GL renderer's
 * geometry and lighting. The HUD mimics the app's layout (Android Views on device).
 */
class PreviewRenderer(private val w: Int = 1280, private val h: Int = 720) {

    fun viewProj(cam: CameraPose, fovY: Float = SceneStyle.FOV_Y_DEG, far: Float = SceneStyle.FAR): FloatArray {
        val p = Mat4.perspective(fovY, w.toFloat() / h, SceneStyle.NEAR, far)
        val v = Mat4.lookAt(cam.eyeX, cam.eyeY, cam.eyeZ, cam.targetX, cam.targetY, cam.targetZ, cam.upX, cam.upY, cam.upZ)
        return Mat4.multiply(p, v)
    }

    fun toScreen(vp: FloatArray, x: Float, y: Float, z: Float): Triple<Float, Float, Float>? {
        val c = Mat4.transform(vp, x, y, z)
        if (c[3] <= SceneStyle.NEAR) return null
        return Triple((c[0] / c[3] + 1) / 2 * w, (1 - c[1] / c[3]) / 2 * h, c[3])
    }

    private val cube = listOf(
        floatArrayOf(0f, 0f, 1f) to listOf(-1, -1, 1, 1, -1, 1, 1, 1, 1, -1, 1, 1),
        floatArrayOf(0f, 0f, -1f) to listOf(-1, -1, -1, -1, 1, -1, 1, 1, -1, 1, -1, -1),
        floatArrayOf(1f, 0f, 0f) to listOf(1, -1, -1, 1, 1, -1, 1, 1, 1, 1, -1, 1),
        floatArrayOf(-1f, 0f, 0f) to listOf(-1, -1, -1, -1, -1, 1, -1, 1, 1, -1, 1, -1),
        floatArrayOf(0f, 1f, 0f) to listOf(-1, 1, -1, -1, 1, 1, 1, 1, 1, 1, 1, -1),
        floatArrayOf(0f, -1f, 0f) to listOf(-1, -1, -1, 1, -1, -1, 1, -1, 1, -1, -1, 1),
    )

    fun render(s: RunSnapshot, animTime: Double = s.elapsedSeconds, notice: String? = null): BufferedImage {
        val img = renderFrame(SceneBuilder.build(s, animTime))
        val g2 = img.createGraphics()
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        drawHud(g2, s, notice)
        g2.dispose()
        return img
    }

    /** Draws any [SceneFrame] (rotated boxes included) with the GL renderer's shading. */
    fun renderFrame(frame: SceneFrame): BufferedImage {
        val vp = viewProj(frame.camera, frame.fovYDeg, frame.far)
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g2 = img.createGraphics()
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.color = Color.BLACK; g2.fillRect(0, 0, w, h)

        data class Face(val poly: Polygon, val depth: Float, val color: Color)
        val faces = ArrayList<Face>(1024)
        val cam = frame.camera
        val model = FloatArray(16)
        for (b in frame.boxes) {
            Mat4.boxModel(b, model)
            for ((n, v) in cube) {
                val world = (0 until 4).map { k -> Mat4.transform(model, v[k * 3] / 2f, v[k * 3 + 1] / 2f, v[k * 3 + 2] / 2f) }
                val pts = world.map { toScreen(vp, it[0], it[1], it[2]) }
                if (pts.any { it == null }) continue
                // World-space face normal (rotation only; scale keeps axis directions).
                val wn = Mat4.transform(model, n[0], n[1], n[2]).let { floatArrayOf(it[0] - model[12], it[1] - model[13], it[2] - model[14]) }
                val nl = kotlin.math.sqrt(wn[0] * wn[0] + wn[1] * wn[1] + wn[2] * wn[2]).takeIf { it > 0f } ?: 1f
                val nx = wn[0] / nl; val ny = wn[1] / nl; val nz = wn[2] / nl
                val c0 = world[0]
                if ((c0[0] - cam.eyeX) * nx + (c0[1] - cam.eyeY) * ny + (c0[2] - cam.eyeZ) * nz >= 0) continue
                val depth = pts.maxOf { it!!.third }
                val shade = shadeWithFog(nx, ny, nz, depth, b.intensity, frame)
                val col = Color(clamp(b.r * shade), clamp(b.g * shade), clamp(b.b * shade))
                faces += Face(Polygon(pts.map { it!!.first.toInt() }.toIntArray(), pts.map { it!!.second.toInt() }.toIntArray(), 4), depth, col)
            }
        }
        faces.sortByDescending { it.depth }
        faces.forEach { g2.color = it.color; g2.fillPolygon(it.poly) }
        g2.dispose()
        return img
    }

    private fun shadeWithFog(nx: Float, ny: Float, nz: Float, depth: Float, intensity: Float, f: SceneFrame): Float {
        val t = ((depth - f.fogStart) / (f.fogEnd - f.fogStart)).coerceIn(0f, 1f)
        val fog = 1f - t * t * (3 - 2 * t)
        val diffuse = maxOf(0f, nx * 0.3f + ny * 0.8f + nz * 0.52f)
        return (0.72f + 0.28f * diffuse) * intensity * fog
    }

    private val text = Color(242, 242, 242)
    private val dim = Color(154, 164, 170)
    private val accent = Color(53, 224, 160)
    private val warn = Color(255, 176, 32)
    private val finishC = Color(255, 209, 26)
    private val redC = Color(255, 26, 20)
    private val blueC = Color(26, 107, 255)

    private fun drawHud(g: java.awt.Graphics2D, s: RunSnapshot, notice: String?) {
        val pad = 80
        fun label(str: String, x: Int, y: Int, right: Boolean = false) {
            g.font = Font(Font.SANS_SERIF, Font.BOLD, 17); g.color = dim
            val sw = g.fontMetrics.stringWidth(str); g.drawString(str, if (right) x - sw else x, y)
        }
        fun value(str: String, x: Int, y: Int, size: Int, color: Color = text, right: Boolean = false, center: Boolean = false) {
            g.font = Font(Font.MONOSPACED, Font.BOLD, size); g.color = color
            val sw = g.fontMetrics.stringWidth(str)
            g.drawString(str, when { right -> x - sw; center -> x - sw / 2; else -> x }, y)
        }
        label("TIME", pad, 44); value(HudFormat.time(s.elapsedSeconds), pad, 86, 40)
        val flash = s.status == RunStatus.RUNNING && s.elapsedSeconds - s.lastGatePassedAt < 0.4
        label("GATES", w - pad, 44, right = true)
        value(HudFormat.gates(s.gatesPassed, s.totalGates), w - pad, 86, 40, if (flash) accent else text, right = true)

        // Speed: big centred number + unit.
        g.font = Font(Font.MONOSPACED, Font.BOLD, 84)
        val sp = HudFormat.speed(s.speedKmh); val spw = g.fontMetrics.stringWidth(sp)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 24); val uw = g.fontMetrics.stringWidth("km/h")
        val sx = w / 2 - (spw + 8 + uw) / 2
        value(sp, sx, 98, 84); g.font = Font(Font.SANS_SERIF, Font.BOLD, 24); g.color = text; g.drawString("km/h", sx + spw + 8, 96)

        // Status pill.
        val stColor = when (s.status) { RunStatus.RUNNING -> accent; RunStatus.PAUSED -> warn; RunStatus.FINISHED -> finishC; RunStatus.READY -> text }
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 18); val st = s.status.label.toCharArray().joinToString(" ")
        val stw = g.fontMetrics.stringWidth(st)
        g.color = text; g.stroke = BasicStroke(2f); g.drawRoundRect(w / 2 - stw / 2 - 18, 112, stw + 36, 30, 28, 28)
        g.color = stColor; g.drawString(st, w / 2 - stw / 2, 134)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 15); g.color = dim
        val cs = "${s.course.level.displayName.uppercase()} · ${s.motionLabel}"; g.drawString(cs, w / 2 - g.fontMetrics.stringWidth(cs) / 2, 164)

        // Next gate.
        val gc = s.currentGateColor
        val col = when (gc) { GateColor.RED -> redC; GateColor.BLUE -> blueC; else -> finishC }
        val name = HudFormat.gateColor(gc)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 17); val lw = g.fontMetrics.stringWidth("NEXT GATE")
        g.font = Font(Font.MONOSPACED, Font.BOLD, 34); val nw = g.fontMetrics.stringWidth(name)
        val total = lw + 14 + 32 + 12 + nw; var x = w / 2 - total / 2
        label("NEXT GATE", x, h - 58); x += lw + 14
        g.color = col; g.fillRoundRect(x, h - 82, 32, 32, 8, 8); x += 44
        value(name, x, h - 55, 34, col)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 14); g.color = warn
        val ban = "INDOOR SIMULATION · STATIONARY USE ONLY"; g.drawString(ban, w / 2 - g.fontMetrics.stringWidth(ban) / 2, h - 24)

        if (notice != null) {
            g.font = Font(Font.SANS_SERIF, Font.BOLD, 34); g.color = warn
            val lines = notice.split('\n')
            lines.forEachIndexed { i, line ->
                g.drawString(line, w / 2 - g.fontMetrics.stringWidth(line) / 2, h / 2 + 40 + i * 44 - lines.size * 22)
            }
        }
    }

    private fun clamp(v: Float) = max(0f, minOf(1f, v))
}
