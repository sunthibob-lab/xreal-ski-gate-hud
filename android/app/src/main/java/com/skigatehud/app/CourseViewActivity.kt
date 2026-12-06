package com.skigatehud.app

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.core.CameraPose
import com.skigatehud.core.HudFormat
import com.skigatehud.core.SceneFrame
import com.skigatehud.core.geo.DemoData
import com.skigatehud.core.geo.Enu
import com.skigatehud.core.geo.Geo
import com.skigatehud.core.geo.GeoCameras
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.GeoOverlay
import com.skigatehud.core.geo.GeoSceneBuilder
import com.skigatehud.core.geo.LocalProjection
import com.skigatehud.core.geo.ReplayTrack
import com.skigatehud.core.gps.FixSource
import com.skigatehud.core.gps.RecordedRun
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Real-time 3D view of a geo-referenced gate course (OpenGL ES 3.0):
 *  - OVERVIEW: orbit the whole course (drag to rotate, pinch to zoom)
 *  - LOOK AROUND: stand still and look; orientation from this device's
 *    rotation sensor (or drag). Rotation only, no 6DoF.
 *  - REPLAY: a recorded run played back through the course.
 * Hidden while GPS shows you moving (> 5 km/h), except in REPLAY.
 */
class CourseViewActivity : Activity(), LocationHub.Listener, Choreographer.FrameCallback {

    enum class Mode { OVERVIEW, LOOK, REPLAY }

    /** Everything the GL thread needs for one frame; replaced atomically. */
    private class SceneInput(
        val course: GeoCourse, val proj: LocalProjection, val camera: CameraPose,
        val overlay: GeoOverlay, val fogEnd: Float, val fov: Float, val hidden: Boolean,
        val ground: com.skigatehud.core.geo.Ground, val mesh: com.skigatehud.core.geo.TerrainMesh?,
    )

    private val terrain: com.skigatehud.app.terrain.TerrainState = com.skigatehud.app.terrain.TerrainState(this) { onTerrainChanged() }

    private fun onTerrainChanged() {
        bindTerrain()
        if (::terrainText.isInitialized) { terrainText.text = terrain.status; terrainText.setTextColor(terrain.level.color) }
    }
    private lateinit var terrainText: TextView

    @Volatile private var input: SceneInput? = null
    private lateinit var glView: CourseGLView
    private lateinit var infoText: TextView
    private lateinit var modeText: TextView
    private lateinit var lockOverlay: TextView
    private lateinit var seek: SeekBar
    private lateinit var btnPlay: Button
    private lateinit var btnRate: Button
    private lateinit var btnSensor: Button
    private lateinit var orientation: OrientationTracker

    private lateinit var course: GeoCourse
    private lateinit var proj: LocalProjection
    private var local: List<Enu> = emptyList()
    private var run: RecordedRun? = null
    private var replay: ReplayTrack? = null

    var mode = Mode.OVERVIEW
        private set
    private var orbitYaw = 20.0; private var orbitPitch = 35.0; private var orbitDist = 100.0
    private var lookHeading = 180.0; private var lookPitch = -8.0
    private var useSensor = true
    private var replayTime = 0.0; private var playing = false; private var rate = 1.0
    private var chaseOffset = 0.0
    private var lastFrameNanos = 0L
    private var lastLock: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        orientation = OrientationTracker(this)
        loadData()
        buildUi()
        mode = if (replay != null) Mode.REPLAY else Mode.OVERVIEW
        playing = replay != null
        updateModeUi()
    }

    private fun loadData() {
        val runFile = intent.getStringExtra(EXTRA_RUN_FILE)?.let { File(it) }
        val content = runFile?.takeIf { it.exists() }?.let { runCatching { Storage.load(it) }.getOrNull() }
        run = content?.run
        course = content?.course ?: (if (runFile == null) Storage.selectedCourse(this) else null) ?: GeoCourse("", emptyList())
        val origin = course.gates.firstOrNull()?.point ?: run?.points?.firstOrNull()?.fix?.point
            ?: LocationHub.lastFix?.point ?: DemoData.SAMPLE_START
        proj = LocalProjection(origin.copy(altM = null))
        local = course.gates.map { proj.toLocal(it.point) }
        replay = run?.takeIf { it.points.size >= 2 }?.let { ReplayTrack(it, proj) }
        val all = local + (replay?.samples?.map { it.pos } ?: emptyList())
        val center = GeoCameras.center(all.ifEmpty { listOf(Enu(0.0, 0.0)) })
        orbitDist = GeoCameras.fitDistance(all, center)
        if (course.gates.size >= 2) lookHeading = course.directionDeg(0)
        val r = all.maxOfOrNull { kotlin.math.hypot(it.east - center.east, it.north - center.north) } ?: 0.0
        terrain.request(proj.toGeo(center), maxOf(700.0, r + 400.0))
        bindTerrain()
    }

    private fun bindTerrain() {
        val all = local + (replay?.samples?.map { it.pos } ?: emptyList())
        val c = GeoCameras.center(all.ifEmpty { listOf(Enu(0.0, 0.0)) })
        val r = all.maxOfOrNull { kotlin.math.hypot(it.east - c.east, it.north - c.north) } ?: 0.0
        terrain.bind(proj, c, maxOf(350.0, r + 200.0))
    }

    private fun h(e: Enu): Float = (terrain.ground?.heightAt(e) ?: 0.0).toFloat()

    /** Lifts a camera built for flat ground onto the terrain, never below the surface. */
    private fun onTerrain(c: CameraPose, eyeLift: Float, targetLift: Float, minClear: Float): CameraPose {
        if (terrain.ground == null) return c
        val ground = h(Enu(c.eyeX.toDouble(), -c.eyeZ.toDouble()))
        return c.copy(eyeY = maxOf(c.eyeY + eyeLift, ground + minClear), targetY = c.targetY + targetLift)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        val pad = Ui.dp(this, 12)
        glView = CourseGLView(this)
        glView.attach { t: Double -> frame(t) }
        infoText = Ui.text(this, "", 14f, R.color.hud_text, bold = true)
        modeText = Ui.text(this, "", 13f, R.color.hud_dim)
        val disclaimer = Ui.text(this, getString(R.string.view_disclaimer), 12f, R.color.warn)
        terrainText = Ui.text(this, terrain.status, 12f, R.color.hud_dim).apply {
            setOnClickListener { com.skigatehud.app.terrain.TerrainState.showSources(this@CourseViewActivity) }
        }
        lockOverlay = Ui.text(this, getString(R.string.view_moving_lock), 26f, R.color.warn, bold = true).apply {
            gravity = Gravity.CENTER; setBackgroundColor(getColor(R.color.black)); visibility = View.GONE
        }
        seek = SeekBar(this).apply {
            max = 1000
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser) replay?.let { replayTime = it.durationS * p / 1000.0 }
                }
                override fun onStartTrackingTouch(s: SeekBar) = Unit
                override fun onStopTrackingTouch(s: SeekBar) = Unit
            })
        }
        btnPlay = Ui.button(this, "PAUSE") { playing = !playing; if (playing && replay != null && replayTime >= replay!!.durationS) replayTime = 0.0; updateModeUi() }
        btnRate = Ui.button(this, "1×") { rate = when (rate) { 1.0 -> 2.0; 2.0 -> 4.0; 4.0 -> 0.5; else -> 1.0 }; updateModeUi() }
        btnSensor = Ui.button(this, "SENSOR") { useSensor = !useSensor; updateModeUi() }
        val buttons = Ui.row(this,
            Ui.button(this, "OVERVIEW") { setMode(Mode.OVERVIEW) },
            Ui.button(this, "LOOK AROUND") { setMode(Mode.LOOK) },
            Ui.button(this, "REPLAY") { if (replay != null) setMode(Mode.REPLAY) }.apply { isEnabled = replay != null },
            btnSensor, btnPlay, btnRate,
            Ui.button(this, "BACK") { finish() })

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, 0)
            addView(infoText); addView(modeText); addView(disclaimer); addView(terrainText)
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(pad, 0, pad, pad)
            addView(seek); addView(buttons)
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(getColor(R.color.black))
            addView(glView, FrameLayout.LayoutParams(-1, -1))
            addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
            addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            addView(lockOverlay, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(root)

        val scale = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                orbitDist = (orbitDist / d.scaleFactor).coerceIn(10.0, 3000.0); return true
            }
        })
        var lx = 0f; var ly = 0f
        glView.setOnTouchListener { _, e ->
            scale.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lx = e.x; ly = e.y }
                MotionEvent.ACTION_MOVE -> if (e.pointerCount == 1) {
                    val dx = (e.x - lx) / glView.width * 180.0; val dy = (e.y - ly) / glView.height * 90.0
                    when (mode) {
                        Mode.OVERVIEW -> { orbitYaw -= dx; orbitPitch = (orbitPitch + dy).coerceIn(8.0, 88.0) }
                        Mode.LOOK -> if (!(useSensor && orientation.ready)) { lookHeading -= dx * 0.6; lookPitch = (lookPitch + dy * 0.6).coerceIn(-60.0, 60.0) }
                        Mode.REPLAY -> chaseOffset -= dx
                    }
                    lx = e.x; ly = e.y
                }
                MotionEvent.ACTION_UP -> glView.performClick()
            }
            true
        }
    }

    private fun setMode(m: Mode) { mode = m; updateModeUi(); log("mode $m") }

    private fun updateModeUi() {
        val isReplay = mode == Mode.REPLAY
        seek.visibility = if (isReplay) View.VISIBLE else View.GONE
        btnPlay.visibility = if (isReplay) View.VISIBLE else View.GONE
        btnRate.visibility = if (isReplay) View.VISIBLE else View.GONE
        btnPlay.text = if (playing) "PAUSE" else "PLAY"
        btnRate.text = if (rate == 0.5) "0.5×" else "${rate.roundToInt()}×"
        btnSensor.visibility = if (mode == Mode.LOOK && orientation.available) View.VISIBLE else View.GONE
        btnSensor.text = if (useSensor) "SENSOR: ON" else "SENSOR: OFF"
    }

    override fun onResume() {
        super.onResume()
        Ui.hideSystemBars(this)
        glView.onResume()
        orientation.displayRotation = Ui.displayRotation(this)
        orientation.start()
        LocationHub.addListener(this)
        if (LocationHub.hasPermission(this)) LocationHub.acquire(this, this)
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onPause() {
        Choreographer.getInstance().removeFrameCallback(this)
        orientation.stop()
        LocationHub.removeListener(this)
        LocationHub.release(this)
        glView.onPause()
        super.onPause()
    }

    override fun onLocationUpdate() = Unit // read every frame

    /** True while live GPS shows the user moving: the course view is then hidden. */
    fun movingLock(): Boolean {
        if (mode == Mode.REPLAY) return false
        val q = LocationHub.quality()
        val kmh = LocationHub.recorder.lastSpeed.kmh ?: return false
        return q.usable && kmh >= LOCK_KMH
    }

    override fun doFrame(frameTimeNanos: Long) {
        val dt = if (lastFrameNanos == 0L) 0.0 else ((frameTimeNanos - lastFrameNanos) / 1e9).coerceIn(0.0, 0.1)
        lastFrameNanos = frameTimeNanos
        val locked = movingLock()
        if (locked != lastLock) { lastLock = locked; lockOverlay.visibility = if (locked) View.VISIBLE else View.GONE; log("lock=$locked") }

        var overlay = GeoOverlay()
        val camera: CameraPose
        var fov = 40f
        var fogEnd = (orbitDist * 2.5).toFloat().coerceIn(150f, 4000f)
        when (mode) {
            Mode.OVERVIEW -> {
                val all = local + (replay?.samples?.map { it.pos } ?: emptyList())
                val c = GeoCameras.center(all.ifEmpty { listOf(Enu(0.0, 0.0)) })
                camera = onTerrain(GeoCameras.orbit(c, orbitDist, orbitYaw, orbitPitch), h(c), h(c), 4f)
                overlay = GeoOverlay(track = replay?.samples ?: emptyList(), viewer = viewerPos()?.first, viewerAccuracyM = viewerPos()?.second)
                fov = 50f
                modeText.text = "OVERVIEW · drag to rotate · pinch to zoom"
            }
            Mode.LOOK -> {
                val vp = viewerPos()
                val eye = vp?.first ?: startViewpoint()
                val look = if (useSensor && orientation.ready) GeoCameras.lookFrom(eye, orientation.forwardEnu(), orientation.upEnu())
                    else GeoCameras.lookHeading(eye, lookHeading, lookPitch)
                camera = onTerrain(look, h(eye), h(eye), 1.5f)
                overlay = GeoOverlay(viewer = null)
                fogEnd = 300f
                modeText.text = (if (vp != null) String.format(Locale.US, "LOOK AROUND · from your GPS position ±%.0f m", vp.second)
                    else "LOOK AROUND · from above gate 1 (no usable GPS near this course)") +
                    (if (useSensor && orientation.ready) String.format(Locale.US, " · device heading %.0f° (Beam Pro/phone sensor, not head tracking)", orientation.headingDeg())
                    else " · drag to look")
            }
            Mode.REPLAY -> {
                val r = replay!!
                if (playing) {
                    replayTime += dt * rate
                    if (replayTime >= r.durationS) { replayTime = r.durationS; playing = false; updateModeUi() }
                }
                val st = r.at(replayTime)
                camera = onTerrain(GeoCameras.chase(st.pos, st.headingDeg + chaseOffset), h(st.pos), h(st.pos), 3f)
                overlay = GeoOverlay(track = r.samples, skier = st.pos)
                fogEnd = 350f
                seek.progress = if (r.durationS > 0) (replayTime / r.durationS * 1000).roundToInt() else 0
                val p = run!!.points[st.index].fix
                modeText.text = String.format(Locale.US, "REPLAY %s / %s · %s km/h · recorded GPS ±%s m%s",
                    HudFormat.time(st.timeS), HudFormat.time(r.durationS), st.speedKmh?.roundToInt()?.toString() ?: "--",
                    p.accuracyM?.roundToInt()?.toString() ?: "?", if (p.source == FixSource.SIMULATED) " · SIMULATED DEMO DATA" else "")
            }
        }
        infoText.text = when {
            course.gates.isEmpty() && run == null -> getString(R.string.view_no_course)
            course.gates.isEmpty() -> "${run!!.name} · no course attached"
            else -> String.format(Locale.US, "%s · %d gates · %.0f m", course.name, course.gates.size, course.lengthM)
        }
        input = SceneInput(course, proj, camera, overlay, fogEnd, fov, locked, terrain.ground ?: com.skigatehud.core.geo.HillModel.FLAT, terrain.mesh)
        Choreographer.getInstance().postFrameCallback(this)
    }

    /** Built on the GL thread from the latest [SceneInput]. */
    private fun frame(t: Double): SceneFrame {
        val i = input ?: return SceneFrame(CameraPose(0f, 2f, 0f, 0f, 0f, -10f), emptyList())
        if (i.hidden) return SceneFrame(i.camera, emptyList())
        return GeoSceneBuilder.build(i.course, i.proj, i.camera, i.overlay, t, fogEnd = i.fogEnd, fovYDeg = i.fov,
            hill = i.ground, terrain = i.mesh)
    }

    /** The user's position if GPS is usable and within 3 km of the course. */
    private fun viewerPos(): Pair<Enu, Double>? {
        val q = LocationHub.quality()
        val f = LocationHub.lastFix ?: return null
        if (!q.usable || Geo.distanceM(proj.origin, f.point) > 3000) return null
        return proj.toLocal(f.point) to (f.accuracyM ?: 0.0)
    }

    /** 20 m uphill of gate 1 (opposite the course direction), for indoor use. */
    private fun startViewpoint(): Enu {
        val g = local.firstOrNull() ?: return Enu(0.0, 0.0)
        val d = course.directionDeg(0) * PI / 180
        return Enu(g.east - 20 * sin(d), g.north - 20 * cos(d))
    }

    private fun log(event: String) = Log.i(LocationHub.TAG, "view $event | mode=$mode gates=${course.gates.size} replay=${replay != null}")

    companion object {
        const val EXTRA_RUN_FILE = "run_file"
        /** Above this live GPS speed the course view is hidden. */
        const val LOCK_KMH = 5.0

    }
}
