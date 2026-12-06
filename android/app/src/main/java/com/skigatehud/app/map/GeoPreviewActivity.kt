package com.skigatehud.app.map

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.skigatehud.app.CourseViewActivity
import com.skigatehud.app.OrientationTracker
import com.skigatehud.app.R
import com.skigatehud.app.Ui
import com.skigatehud.app.cam.CameraDiagnostics
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.terrain.TerrainState
import com.skigatehud.app.ui.Style
import com.skigatehud.core.GateColor
import com.skigatehud.core.cam.CameraPose
import com.skigatehud.core.cam.GeoArPreview
import com.skigatehud.core.cam.V3
import com.skigatehud.core.cam.ViewIntrinsics
import com.skigatehud.core.geo.BuckHill
import com.skigatehud.core.geo.Enu
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.GeoPoint
import com.skigatehud.core.geo.LocalProjection
import java.io.File
import java.util.Locale

/**
 * Camera preview of a saved course: red/blue poles drawn over the live Beam Pro camera picture
 * at their saved map positions, placed from YOUR GPS position, the device's compass/rotation
 * sensor and the terrain heights. Nothing is tracked in the camera image, so the poles are only
 * as well placed as GPS and compass: the screen says how far off they may be, and never claims
 * they are anchored. Stationary use only: hidden while GPS shows you moving.
 */
class GeoPreviewActivity : Activity(), LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    override fun getLifecycle(): Lifecycle = registry

    enum class Position(val label: String) { GPS("My GPS position"), START("I'm standing at the start"), FINISH("I'm standing at the finish") }

    private lateinit var previewView: PreviewView
    private lateinit var poleOverlay: Overlay
    private lateinit var status: TextView
    private lateinit var alignText: TextView
    private lateinit var posText: TextView
    private lateinit var tracker: OrientationTracker
    private val main = Handler(Looper.getMainLooper())

    var course: GeoCourse? = null; private set
    private val proj = LocalProjection(BuckHill.CENTER)
    private val terrain = TerrainState(this, maxCells = 40) { }
    var position = Position.GPS; private set
    var headingTrim = 0.0; private set
    var cameraState = "starting"; private set
    private var fov = ViewIntrinsics.DEFAULT_HFOV to ViewIntrinsics.DEFAULT_VFOV

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tracker = OrientationTracker(this)
        course = intent.getStringExtra(HillMapActivity.EXTRA_COURSE_FILE)?.let { File(Storage.coursesDir(this), it) }?.let { Storage.loadCourse(it) }
        terrain.request(BuckHill.CENTER, BuckHill.RADIUS_M)
        val ctx = this
        previewView = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
            setBackgroundColor(Color.BLACK)
        }
        poleOverlay = Overlay(this)
        alignText = Style.text(this, "", 16f, Style.YELLOW, Style.CONDENSED).apply {
            val p = Style.dp(ctx, 10); setPadding(p, p / 2, p, p / 2); background = Style.rounded(Color.argb(210, 11, 14, 17), 12f, ctx)
        }
        val box = FrameLayout(this).apply {
            addView(previewView, FrameLayout.LayoutParams(-1, -1))
            addView(poleOverlay, FrameLayout.LayoutParams(-1, -1))
            addView(alignText, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = Style.dp(ctx, 10) })
        }
        status = Style.text(this, "", 13f, Style.DIM)
        posText = Style.text(this, "", 14f, Style.TEXT, Style.MEDIUM)
        fun b(label: String, kind: Style.Kind = Style.Kind.SECONDARY, f: () -> Unit) = Style.button(this, label, null, kind, 48) { f() }.apply { textSize = 15f }
        val panel = Style.vbox(this).apply {
            val p = Style.dp(ctx, 14); setPadding(p, p, p, p)
            addView(Style.caption(ctx, "Camera preview · approximate", Style.YELLOW))
            addView(Style.text(ctx, course?.name ?: "No course", 20f, Style.TEXT, Style.CONDENSED))
            addView(Style.text(ctx, getString(R.string.preview_explain), 13f, Style.DIM), lp(6))
            addView(Style.caption(ctx, "Where are you?"), lp(12))
            addView(posText, lp(4))
            for (pos in Position.entries) addView(b(pos.label, Style.Kind.QUIET) { position = pos; refresh() }, lp(6))
            addView(Style.caption(ctx, "Compass correction"), lp(12))
            addView(Style.hbox(ctx).apply {
                addView(b("◀ 2°") { headingTrim -= 2; refresh() }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(b("Reset") { headingTrim = 0.0; refresh() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 6) })
                addView(b("2° ▶") { headingTrim += 2; refresh() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 6) })
            }, lp(6))
            addView(status, lp(12))
            addView(b("Back to map", Style.Kind.PRIMARY) { finish() }, lp(12))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setBackgroundColor(Color.BLACK)
            addView(box, LinearLayout.LayoutParams(0, -1, 1f))
            addView(ScrollView(ctx).apply { setBackgroundColor(Style.SURFACE); addView(panel) }, LinearLayout.LayoutParams(Style.dp(ctx, 290), -1))
        })
        registry.currentState = Lifecycle.State.CREATED
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else { cameraState = "waiting for camera permission"; requestPermissions(arrayOf(Manifest.permission.CAMERA), 41) }
    }

    private fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(this@GeoPreviewActivity, top) }

    override fun onStart() { super.onStart(); registry.currentState = Lifecycle.State.STARTED }
    override fun onResume() {
        super.onResume(); registry.currentState = Lifecycle.State.RESUMED
        Ui.hideSystemBars(this)
        tracker.displayRotation = Ui.displayRotation(this); tracker.start()
        if (LocationHub.hasPermission(this)) LocationHub.acquire(this, this)
        ticker.run()
    }
    override fun onPause() {
        main.removeCallbacks(ticker); tracker.stop(); LocationHub.release(this)
        registry.currentState = Lifecycle.State.STARTED; super.onPause()
    }
    override fun onStop() { registry.currentState = Lifecycle.State.CREATED; super.onStop() }
    override fun onDestroy() { registry.currentState = Lifecycle.State.DESTROYED; super.onDestroy() }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startCamera() else cameraState = "camera permission denied"
    }

    private fun startCamera() {
        if (CameraDiagnostics.cameraDisabledByPolicy(this)) { cameraState = "camera disabled by device policy"; return }
        cameraState = "opening back camera"
        val future = try { ProcessCameraProvider.getInstance(this) } catch (e: Exception) { cameraState = "camera failed: ${e.message}"; return }
        future.addListener({
            try {
                val provider = future.get()
                if (!provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) { cameraState = "no back camera available to apps"; return@addListener }
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview)
                cameraState = "live camera"
            } catch (e: Exception) { cameraState = "camera failed: ${e.javaClass.simpleName}: ${e.message}"; Log.e(LocationHub.TAG, "preview camera", e) }
        }, mainExecutor)
    }

    private val ticker = object : Runnable { override fun run() { refresh(); poleOverlay.invalidate(); main.postDelayed(this, 66) } }

    private fun locked(): Boolean {
        val kmh = LocationHub.recorder.lastSpeed.kmh ?: return false
        return LocationHub.quality().usable && kmh >= CourseViewActivity.LOCK_KMH
    }

    /** Viewer position and its horizontal accuracy (null = unknown). */
    fun viewer(): Pair<GeoPoint, Double?>? {
        val c = course ?: return null
        return when (position) {
            Position.GPS -> LocationHub.displayFix()?.let { it.point to it.accuracyM }
            // Your own claim: as accurate as you are standing on the spot (assume 1 m).
            Position.START -> (c.start ?: c.gates.firstOrNull()?.point)?.let { it to 1.0 }
            Position.FINISH -> (c.finish ?: c.gates.lastOrNull()?.point)?.let { it to 1.0 }
        }
    }

    fun pose(): CameraPose = (if (tracker.ready) CameraPose.of(tracker.forwardEnu(), tracker.upEnu()) else CameraPose.look(0.0, -10.0)).yawed(headingTrim)

    private var lastAlignment: GeoArPreview.Alignment? = null
    fun refresh() {
        val v = viewer()
        val c = course
        posText.text = when {
            c == null -> "No course loaded."
            v == null -> "No position yet (${position.label})."
            else -> position.label + (v.second?.let { String.format(Locale.US, " · ±%.0f m", it) } ?: " · accuracy unknown") +
                if (position == Position.GPS && !BuckHill.contains(v.first)) "\nYou are not at Buck Hill: the gates are far away." else ""
        }
        val spots = spots()
        val nearest = spots.minOfOrNull { it.distanceM }
        val al = if (v == null || nearest == null) GeoArPreview.Alignment.UNRELIABLE
            else GeoArPreview.alignment(nearest, v.second, if (tracker.ready) HEADING_ERR_DEG else null)
        lastAlignment = al
        alignText.text = if (locked()) "Moving: preview hidden" else al.label
        alignText.setTextColor(when (al) { GeoArPreview.Alignment.CLOSE -> Style.GREEN; GeoArPreview.Alignment.APPROXIMATE -> Style.YELLOW; else -> Style.RED })
        status.text = buildString {
            append("Camera: $cameraState")
            append("\nCompass: ").append(if (tracker.ready) String.format(Locale.US, "%.0f° (±%.0f° assumed%s)", pose().headingDeg, HEADING_ERR_DEG,
                if (headingTrim != 0.0) String.format(Locale.US, ", corrected %+.0f°", headingTrim) else "") else "no rotation sensor reading")
            nearest?.let { d ->
                val acc = v?.second ?: 10.0
                append(String.format(Locale.US, "\nNearest gate %.0f m: may be off by ~%.0f m sideways", d, GeoArPreview.lateralErrorM(d, acc, HEADING_ERR_DEG)))
            }
            append("\nTerrain: ").append(terrain.status)
            append("\nNot anchored: poles move with sensor errors.")
        }
    }

    private fun spots(): List<GeoArPreview.GateSpot> {
        val c = course ?: return emptyList(); val v = viewer() ?: return emptyList()
        terrain.bind(proj, proj.toLocal(v.first), 50.0)
        return GeoArPreview.gateSpots(c, v.first, terrain.ground, proj)
    }

    @SuppressLint("ViewConstructor")
    private inner class Overlay(ctx: Context) : View(ctx) {
        private val d = resources.displayMetrics.density
        private val pole = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        private val band = Paint(Paint.ANTI_ALIAS_FLAG)
        private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 13 * d; typeface = Style.CONDENSED; textAlign = Paint.Align.CENTER }

        override fun onDraw(canvas: Canvas) {
            if (locked() || width == 0) return
            val k = ViewIntrinsics(width.toDouble(), height.toDouble(), fov.first, fov.second)
            val p = pose()
            val c = course ?: return
            val v = viewer() ?: return
            val acc = v.second ?: 10.0
            // Far gates first, so near ones are drawn on top.
            for (s in spots().sortedByDescending { it.distanceM }) {
                val g = c.gates[s.index]
                val col = if (g.color == GateColor.RED) Style.GATE_RED else Style.GATE_BLUE
                val dir = Math.toRadians(c.directionDeg(s.index))
                val half = g.widthM / 2
                val rx = Math.cos(dir) * half; val ry = -Math.sin(dir) * half
                val bases = listOf(V3(s.pos.x - rx, s.pos.y - ry, s.pos.z), V3(s.pos.x + rx, s.pos.y + ry, s.pos.z))
                val pts = bases.map { b -> k.project(p, b) to k.project(p, V3(b.x, b.y, b.z + 1.8)) }
                if (pts.any { it.first == null || it.second == null }) continue
                val errPx = GeoArPreview.pixelError(s.distanceM, acc, HEADING_ERR_DEG, width.toDouble(), fov.first).toFloat()
                if (lastAlignment != GeoArPreview.Alignment.CLOSE) {
                    band.color = Color.argb(60, Color.red(col), Color.green(col), Color.blue(col))
                    val mx = pts.map { it.first!!.x }.average().toFloat(); val top = pts.minOf { it.second!!.y }.toFloat(); val bot = pts.maxOf { it.first!!.y }.toFloat()
                    canvas.drawRoundRect(mx - errPx, top, mx + errPx, bot, 12 * d, 12 * d, band)
                }
                pole.color = col
                pole.strokeWidth = (3.0 * d * (30.0 / s.distanceM.coerceAtLeast(5.0))).toFloat().coerceIn(1.5f * d, 8 * d)
                for ((a, b) in pts) canvas.drawLine(a!!.x.toFloat(), a.y.toFloat(), b!!.x.toFloat(), b.y.toFloat(), pole)
                val t0 = pts[0].second!!; val t1 = pts[1].second!!
                pole.alpha = 170
                canvas.drawLine(t0.x.toFloat(), t0.y.toFloat() + pole.strokeWidth * 2, t1.x.toFloat(), t1.y.toFloat() + pole.strokeWidth * 2, pole.apply { strokeWidth *= 3 })
                pole.alpha = 255
                canvas.drawText("${s.index + 1}", ((t0.x + t1.x) / 2).toFloat(), (minOf(t0.y, t1.y) - 8 * d).toFloat(), num)
            }
        }
    }

    companion object {
        /** Assumed compass error: Android reports no number for it, and 10° is typical near steel. */
        const val HEADING_ERR_DEG = 10.0
    }
}
