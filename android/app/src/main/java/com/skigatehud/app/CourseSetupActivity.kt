package com.skigatehud.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.text.TextUtils
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.ui.SectionActivity
import com.skigatehud.app.ui.Style
import com.skigatehud.core.CameraPose
import com.skigatehud.core.GateColor
import com.skigatehud.core.SceneFrame
import com.skigatehud.core.SceneStyle
import com.skigatehud.core.ScreenMath
import com.skigatehud.core.ScreenPt
import com.skigatehud.core.geo.CourseSummary
import com.skigatehud.core.geo.DemoData
import com.skigatehud.core.geo.Enu
import com.skigatehud.core.geo.GeoCameras
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.GeoOverlay
import com.skigatehud.core.geo.GeoPoint
import com.skigatehud.core.geo.GeoSceneBuilder
import com.skigatehud.core.geo.Ground
import com.skigatehud.core.geo.fallLineDegAt
import com.skigatehud.core.geo.TerrainMesh
import com.skigatehud.app.terrain.TerrainState
import com.skigatehud.core.geo.HillModel
import com.skigatehud.core.geo.HillSource
import com.skigatehud.core.geo.LocalProjection
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Course Setup: a 3D editor for a virtual gate course on a model of the hill.
 *  - drag the empty scene to turn the view, pinch to zoom
 *  - "Add gates", then tap the snow to place gates (red/blue alternate, numbered)
 *  - tap a gate to select it, drag it to move it, "Delete" removes it
 *  - turn the whole course (direction) and set the hill steepness
 *  - preview flies along the course; save / load / new
 *
 * The hill is real terrain (AWS Terrain Tiles elevation data, downloaded once and cached) when it
 * can be loaded; otherwise a plane from the slope you set or fitted through GPS altitudes, labelled
 * as an estimate. Gates are positions in GPS coordinates, accurate to the GPS used (± metres).
 * For use while standing still; hidden while GPS shows you moving.
 */
class CourseSetupActivity : SectionActivity(), Choreographer.FrameCallback {
    override val section = Section.COURSE

    private class SceneInput(val course: GeoCourse, val proj: LocalProjection, val camera: CameraPose,
                             val overlay: GeoOverlay, val ground: Ground, val mesh: TerrainMesh?, val hidden: Boolean)

    @Volatile private var input: SceneInput? = null
    private lateinit var glView: CourseGLView
    private lateinit var overlayView: EditorOverlay
    private lateinit var lockOverlay: TextView
    private lateinit var nameText: TextView
    private lateinit var hillText: TextView
    private lateinit var statsText: TextView
    private lateinit var directionText: TextView
    private lateinit var slopeText: TextView
    private lateinit var statusText: TextView
    private lateinit var terrainText: TextView
    private lateinit var hintText: TextView
    private lateinit var btnAdd: Button
    private lateinit var btnDelete: Button
    private lateinit var btnPreview: Button
    private lateinit var btnLessSteep: Button
    private lateinit var btnSteeper: Button
    /** Latest viewer position for the overlay pin (scene ground point). */
    private var viewerPin: Enu? = null

    var course = GeoCourse("New course", emptyList())
        private set
    lateinit var proj: LocalProjection
        private set
    var hill = HillModel.FLAT
        private set
    val terrain = TerrainState(this) { onTerrainChanged() }
    /** What gates stand on: real terrain when loaded, else the hill plane. */
    val ground: Ground get() = terrain.ground ?: hill
    private var local: List<Enu> = emptyList()
    var selected: Int = -1
        private set
    var addMode = false
        private set
    var previewing = false
        private set
    var dirty = false
        private set
    /** Saved file of the course being edited (null = not saved yet). */
    private var savedName: String? = null
    /**
     * Alpine Factory mode: editing a virtual indoor course (a visualisation on a made-up slope).
     * No terrain, no GPS pin, saved to the indoor folder and never selected for Live Run.
     */
    var indoor = false
        private set
    private var indoorFile: java.io.File? = null

    private var orbitYaw = 0.0; private var orbitPitch = 38.0; private var orbitDist = 80.0
    private var orbitCenter = Enu(0.0, 0.0)
    private var previewS = 0.0
    private var lastFrameNanos = 0L
    private var locked = false
    var camera: CameraPose = CameraPose(0f, 30f, 60f, 0f, 0f, 0f)
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val indoorName = intent.getStringExtra(EXTRA_INDOOR_FILE)
        val indoorCourse = indoorName?.let { com.skigatehud.app.indoor.IndoorStore.courseFile(this, it) }
            ?.let { f -> com.skigatehud.app.indoor.IndoorStore.loadCourse(f)?.let { f to it } }
        val sel = if (indoorName != null) null else Storage.selectedCourse(this)
        if (indoorName != null) {
            indoor = true
            val (f, c) = indoorCourse ?: (null to com.skigatehud.core.indoor.IndoorCourse.build(com.skigatehud.core.indoor.IndoorCourse.Spec()))
            indoorFile = f; setCourse(c, com.skigatehud.core.indoor.IndoorCourse.ORIGIN); savedName = f?.let { c.name }
        } else if (sel != null) { setCourse(sel, null); savedName = sel.name } else setCourse(GeoCourse("New course", emptyList(), hill = Storage.hillName(this)), defaultOrigin())
        buildUi()
        fitView()
        refreshPanel()
    }

    // ---------------------------------------------------------------- model

    private fun defaultOrigin(): GeoPoint {
        val f = LocationHub.lastFix
        return if (f != null && LocationHub.quality().usable) f.point else DemoData.SAMPLE_START
    }

    /** Starts editing [c]; the projection origin is its first gate (or [origin] for an empty course). */
    private fun setCourse(c: GeoCourse, origin: GeoPoint?) {
        course = c
        proj = LocalProjection((c.gates.firstOrNull()?.point ?: origin ?: defaultOrigin()).copy(altM = null))
        selected = -1; dirty = false
        recompute()
    }

    private fun recompute() {
        local = course.gates.map { proj.toLocal(it.point) }
        if (indoor) { hill = com.skigatehud.core.indoor.IndoorCourse.ground(course); return }
        hill = HillModel.of(course, proj)
        requestTerrain()
    }

    /** Area the course needs: its centre and how far it reaches (metres). */
    private fun courseArea(): Pair<Enu, Double> {
        val pts = local.ifEmpty { listOf(Enu(0.0, 0.0)) }
        val c = GeoCameras.center(pts)
        return c to (pts.maxOf { hypot(it.east - c.east, it.north - c.north) })
    }

    private fun requestTerrain() {
        val (c, r) = courseArea()
        terrain.request(proj.toGeo(c), maxOf(700.0, r + 400.0))
        bindTerrain()
    }

    private fun bindTerrain() {
        val (c, r) = courseArea()
        terrain.bind(proj, c, maxOf(350.0, r + 200.0))
    }

    private var viewFitToTerrain = false
    private fun onTerrainChanged() {
        bindTerrain()
        if (terrain.loaded && !viewFitToTerrain && local.isEmpty() && !previewing) { viewFitToTerrain = true; fitView() }
        refreshPanel()
        terrain.last?.let { Log.i(LocationHub.TAG, "editor terrain: ${terrain.status}") }
    }

    private fun edit(c: GeoCourse, what: String) {
        course = c; dirty = true
        recompute()
        if (selected >= course.gates.size) selected = -1
        refreshPanel()
        Log.i(LocationHub.TAG, "editor $what | gates=${course.gates.size} len=${"%.1f".format(Locale.US, course.lengthM)} slope=${course.slopeDeg} hill=${hill.source}")
    }

    /** Adds a gate at scene ground position [e] (metres east/north of the origin). */
    fun addGateAt(e: Enu) {
        edit(course.withGate(proj.toGeo(e)), "add gate")
        selected = course.gates.size - 1
    }

    fun moveGate(i: Int, e: Enu) { course = course.movedGate(i, proj.toGeo(e)); dirty = true; recompute(); refreshPanel() }

    fun deleteSelected() {
        if (selected !in course.gates.indices) return
        val i = selected; selected = -1
        edit(course.withoutGate(i), "delete gate ${i + 1}")
    }

    fun rotate(deg: Double) { if (course.gates.size >= 2) edit(course.rotated(deg), "rotate $deg") }

    fun changeSlope(delta: Double) {
        if (terrain.loaded) { toast("Steepness comes from the terrain data here. The slope setting is used only when terrain can't be loaded."); return }
        if (indoor) {
            edit(course.copy(slopeDeg = ((course.slopeDeg ?: 14.0) + delta).coerceIn(com.skigatehud.core.indoor.IndoorCourse.MIN_PITCH_DEG, com.skigatehud.core.indoor.IndoorCourse.MAX_PITCH_DEG)), "slope")
            return
        }
        val cur = course.slopeDeg ?: if (hill.source == HillSource.GPS_ALTITUDE) hill.slopeDeg.roundToInt().toDouble() else 15.0 - delta
        edit(course.copy(slopeDeg = (cur + delta).coerceIn(0.0, 45.0)), "slope")
    }

    fun select(i: Int) { selected = if (i in course.gates.indices) i else -1; refreshPanel() }

    // ---------------------------------------------------------------- UI

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        val ctx = this
        glView = CourseGLView(this)
        glView.attach { t: Double -> frame(t) }
        overlayView = EditorOverlay(this)
        lockOverlay = Style.text(this, getString(R.string.view_moving_lock), 24f, Style.YELLOW, Style.CONDENSED).apply {
            gravity = Gravity.CENTER; setBackgroundColor(Color.BLACK); visibility = View.GONE
        }
        hintText = Style.text(this, "", 15f, Style.TEXT, Style.MEDIUM).apply {
            val p = Style.dp(ctx, 12); setPadding(p, p / 2, p, p / 2)
            background = Style.rounded(Color.argb(200, 11, 14, 17), 14f, ctx)
        }
        terrainText = Style.text(this, "", 13f, Style.DIM).apply { setOnClickListener { TerrainState.showSources(this@CourseSetupActivity) } }
        statusText = Style.text(this, "", 13f, Style.DIM).apply {
            val p = Style.dp(ctx, 10); setPadding(p, p / 2, p, p / 2)
            background = Style.rounded(Color.argb(180, 11, 14, 17), 12f, ctx)
        }
        val scene = FrameLayout(this).apply {
            addView(glView, FrameLayout.LayoutParams(-1, -1))
            addView(overlayView, FrameLayout.LayoutParams(-1, -1))
            // Under the view chips (top right), so the two never overlap.
            addView(hintText, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(Style.dp(ctx, 12), Style.dp(ctx, 62), Style.dp(ctx, 12), 0) })
            addView(statusText, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(Style.dp(ctx, 12), 0, Style.dp(ctx, 12), Style.dp(ctx, 12)) })
            addView(viewChips(), FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, Style.dp(ctx, 12), Style.dp(ctx, 12), 0) })
            addView(lockOverlay, FrameLayout.LayoutParams(-1, -1))
        }

        nameText = Style.text(this, "", 22f, Style.TEXT, Style.CONDENSED).apply {
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setOnClickListener { renameDialog() }
        }
        hillText = Style.text(this, "", 14f, Style.DIM).apply { setOnClickListener { renameDialog() }; setPadding(0, Style.dp(ctx, 4), 0, 0) }
        statsText = Style.text(this, "", 15f, Style.TEXT).apply { setLineSpacing(Style.dp(ctx, 3).toFloat(), 1f) }
        directionText = Style.text(this, "", 14f, Style.DIM, Style.MEDIUM).apply { gravity = Gravity.CENTER }
        slopeText = Style.text(this, "", 14f, Style.DIM, Style.MEDIUM).apply { gravity = Gravity.CENTER }

        fun small(label: String, kind: Style.Kind = Style.Kind.SECONDARY, onClick: () -> Unit) =
            Style.button(this, label, null, kind, 48) { onClick() }.apply { textSize = 15f; setPadding(Style.dp(ctx, 6), 0, Style.dp(ctx, 6), 0) }
        fun pair(a: View, b: View) = Style.hbox(this).apply {
            addView(a, LinearLayout.LayoutParams(0, -2, 1f)); addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 6) })
        }
        fun triple(a: View, mid: View, b: View) = Style.hbox(this).apply {
            addView(a, LinearLayout.LayoutParams(Style.dp(ctx, 54), -2)); addView(mid, LinearLayout.LayoutParams(0, -2, 1f)); addView(b, LinearLayout.LayoutParams(Style.dp(ctx, 54), -2))
        }
        btnAdd = Style.button(this, "Add gates", R.drawable.ic_nav_course, Style.Kind.SECONDARY, 52) { setAddMode(!addMode) }
        btnDelete = small("Delete gate", Style.Kind.QUIET) { deleteSelected() }
        btnPreview = small("Preview") { togglePreview() }

        val panel = Style.vbox(this).apply {
            val p = Style.dp(ctx, 14); setPadding(p, p, p, p)
            addView(nameText); addView(hillText)
            addView(Style.card(ctx, 10).apply { addView(statsText) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 10) })
            addView(Style.caption(ctx, "Gates"), lp(12))
            addView(btnAdd, lp(6))
            addView(pair(btnDelete, small("Deselect", Style.Kind.QUIET) { select(-1) }), lp(6))
            addView(Style.caption(ctx, "Course direction"), lp(12))
            addView(triple(small("⟲") { rotate(-5.0) }.apply { textSize = 24f; contentDescription = "Turn course 5° left" }, directionText, small("⟳") { rotate(5.0) }.apply { textSize = 24f; contentDescription = "Turn course 5° right" }), lp(6))
            addView(Style.caption(ctx, "Hill steepness"), lp(12))
            btnLessSteep = small("−") { changeSlope(-2.0) }.apply { textSize = 24f; contentDescription = "Less steep" }
            btnSteeper = small("+") { changeSlope(2.0) }.apply { textSize = 24f; contentDescription = "Steeper" }
            addView(triple(btnLessSteep, slopeText, btnSteeper), lp(6))
            addView(Style.caption(ctx, "View"), lp(12))
            addView(btnPreview, lp(6))
            addView(Style.caption(ctx, "Terrain"), lp(12))
            addView(terrainText, lp(4))
            addView(pair(small("Reload", Style.Kind.QUIET) { reloadTerrain() }, small("Sources", Style.Kind.QUIET) { TerrainState.showSources(this@CourseSetupActivity) }), lp(6))
            addView(Style.caption(ctx, "Course file"), lp(12))
            addView(Style.button(ctx, "Save", null, Style.Kind.PRIMARY, 52) { save() }, lp(6))
            addView(pair(small("Load") { loadDialog() }, small("New") { newDialog() }), lp(6))
            addView(Style.caption(ctx, "More tools"), lp(12))
            addView(pair(small("GPS & GPX", Style.Kind.QUIET) { startActivity(Intent(ctx, CoursesActivity::class.java)) },
                small("Camera plan", Style.Kind.QUIET) { startActivity(Intent(ctx, com.skigatehud.app.cam.CameraPlanActivity::class.java)) }), lp(6))
            addView(Style.text(ctx, getString(R.string.editor_disclaimer), 12f, Style.YELLOW), lp(12))
        }

        setSectionContent(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(scene, LinearLayout.LayoutParams(0, -1, 1f))
            addView(ScrollView(ctx).apply {
                setBackgroundColor(Style.SURFACE)
                addView(panel)
            }, LinearLayout.LayoutParams(Style.dp(ctx, 270), -1))
        })
    }

    /** Camera presets, on the 3D view itself: Overview, Side, Top, From start. */
    private fun viewChips(): LinearLayout {
        val ctx = this
        fun chip(label: String, onClick: () -> Unit) = Style.text(ctx, label, 14f, Style.TEXT, Style.MEDIUM).apply {
            val h = Style.dp(ctx, 14); setPadding(h, Style.dp(ctx, 10), h, Style.dp(ctx, 10))
            background = Style.rounded(Color.argb(200, 22, 27, 33), 18f, ctx, Style.STROKE)
            isClickable = true; setOnClickListener { stopPreview(); onClick() }
        }
        return Style.hbox(this).apply {
            listOf(chip("Overview") { fitView() }, chip("Side") { preset(View3d.SIDE) },
                chip("Top") { preset(View3d.TOP) }, chip("From start") { preset(View3d.START) })
                .forEachIndexed { i, c -> addView(c, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) marginStart = Style.dp(ctx, 6) }) }
        }
    }

    private fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(this@CourseSetupActivity, top) }

    private fun setAddMode(on: Boolean) { addMode = on; if (on) stopPreview(); refreshPanel() }

    private fun refreshPanel() {
        if (!::nameText.isInitialized) return
        nameText.text = course.name + if (dirty) "  •" else ""
        hillText.text = (course.hill?.let { "Hill: $it" } ?: "Hill: not set") + " · tap to rename"
        val tg = terrain.ground
        val s = CourseSummary.of(course, tg)
        val drop = when {
            s.dropM == null -> "Elevation drop: unknown"
            s.dropSource == HillSource.TERRAIN && s.dropM!! < -0.5 ->
                String.format(Locale.US, "Goes uphill: finish %.0f m higher (terrain data)", -s.dropM!!)
            s.dropSource == HillSource.TERRAIN -> String.format(Locale.US, "Elevation drop: %.0f m (terrain data)", s.dropM)
            s.dropSource.measured -> String.format(Locale.US, "Elevation drop: ≈%.0f m (GPS altitude ±)", s.dropM)
            else -> String.format(Locale.US, "Elevation drop: ≈%.0f m (estimate from slope)", s.dropM)
        }
        val elev = if (tg != null && local.size >= 2) {
            val a = tg.elevationAt(local.first()); val b = tg.elevationAt(local.last())
            if (a != null && b != null) String.format(Locale.US, "\nStart %.0f m · finish %.0f m", a, b) else ""
        } else ""
        statsText.text = "Gates: ${s.gateCount}\nLength: ${if (s.gateCount >= 2) Ui.distance(s.lengthM) else "—"}\n$drop$elev"
        directionText.text = course.bearingDeg?.let { String.format(Locale.US, "%.0f° %s", it, compass(it)) } ?: "needs 2 gates"
        slopeText.text = when {
            tg != null && s.dropM != null && s.lengthM > 1 ->
                String.format(Locale.US, "%.0f° average (terrain)", Math.toDegrees(kotlin.math.atan(s.dropM!! / s.lengthM)))
            tg != null -> "from terrain"
            course.slopeDeg != null -> String.format(Locale.US, "%.0f° (your estimate)", course.slopeDeg)
            hill.source == HillSource.GPS_ALTITUDE -> String.format(Locale.US, "%.0f° (from GPS)", hill.slopeDeg)
            else -> "flat (unknown)"
        }
        btnAdd.text = if (addMode) "Adding: tap the snow" else "Add gates"
        btnAdd.background = Style.rounded(if (addMode) Style.GREEN else Style.SURFACE2, 14f, this, if (addMode) null else Style.STROKE)
        btnAdd.setTextColor(if (addMode) Color.parseColor("#06140E") else Style.TEXT)
        Style.setButtonIcon(btnAdd, R.drawable.ic_nav_course, if (addMode) Color.parseColor("#06140E") else Style.TEXT)
        btnDelete.isEnabled = selected in course.gates.indices
        btnDelete.text = if (selected >= 0) "Delete gate ${selected + 1}" else "Delete gate"
        btnPreview.text = if (previewing) "Stop preview" else "Preview"
        hintText.text = when {
            previewing -> "Preview: flying along the course"
            addMode -> "Tap the snow to add gate ${course.gates.size + 1} (${if (course.gates.size % 2 == 0) "red" else "blue"})"
            selected >= 0 -> "Gate ${selected + 1} selected · drag it to move"
            course.gates.isEmpty() -> "Tap “Add gates”, then tap the snow"
            else -> "Drag to turn the view · pinch to zoom · tap a gate to select it"
        }
        btnLessSteep.isEnabled = !terrain.loaded; btnSteeper.isEnabled = !terrain.loaded
        terrainText.text = terrain.status + if (terrain.loaded) " · tap for sources" else ""
        terrainText.setTextColor(terrain.level.color)
        statusText.text = (if (indoor) "VIRTUAL indoor course · ${(course.slopeDeg ?: 0.0).roundToInt()}° made-up slope · not a facility setup"
            else if (terrain.loaded) "Hill: real terrain (± several m)" else "Hill model: ${hill.source.label}") +
            (viewerText?.let { " · $it" } ?: "") + if (dirty) " · unsaved changes" else ""
        statusText.setTextColor(if (dirty) Style.YELLOW else Style.DIM)
    }

    private fun compass(b: Double) = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((b + 22.5) % 360) / 45).toInt()]

    // ---------------------------------------------------------------- camera

    enum class View3d { SIDE, TOP, START }

    /** Overview: the whole course from above and the side, looking across the slope. */
    private fun fitView() {
        val pts = local.ifEmpty { listOf(Enu(0.0, 0.0)) }
        orbitCenter = GeoCameras.center(pts)
        // The editor is wide: fitting the course across the screen needs less distance than the
        // vertical fit.
        orbitDist = if (local.isEmpty()) 320.0 else (GeoCameras.fitDistance(pts, orbitCenter) * 1.15).coerceAtLeast(60.0)
        orbitYaw = course.bearingDeg?.let { it + 90 } ?: 0.0
        orbitPitch = 32.0
        // No course yet: look down the real fall line, so "downhill" is obvious when placing gates.
        if (local.isEmpty()) terrain.ground?.fallLineDegAt(orbitCenter)?.let { orbitYaw = it; orbitPitch = 30.0 }
    }

    fun preset(v: View3d) {
        fitView()
        val b = course.bearingDeg ?: 0.0
        when (v) {
            View3d.SIDE -> { orbitYaw = b + 90; orbitPitch = 12.0 }
            View3d.TOP -> { orbitYaw = b; orbitPitch = 88.0; orbitDist *= 1.2 }
            View3d.START -> if (local.isNotEmpty()) {
                // Standing above gate 1, looking down the course.
                val h = b * PI / 180
                // Looking down a steep slope from too low squeezes the gates together: look from above.
                val ahead = (course.lengthM * 0.35).coerceIn(40.0, 150.0)
                orbitCenter = Enu(local[0].east + ahead * sin(h), local[0].north + ahead * cos(h))
                orbitYaw = b; orbitPitch = 40.0; orbitDist = ahead * 1.6
            }
        }
    }

    /** Puts a camera made for flat ground onto the ground model, never below the surface. */
    private fun raised(p: CameraPose, eye: Enu, target: Enu): CameraPose {
        val g = ground
        val ht = (g.heightAt(target) ?: 0.0).toFloat()
        val he = (g.heightAt(eye) ?: ht.toDouble()).toFloat()
        val eyeY = if (g.isTerrain) maxOf(p.eyeY + ht, he + 4f) else p.eyeY + he
        return p.copy(eyeY = eyeY, targetY = p.targetY + ht)
    }

    private fun currentCamera(): CameraPose {
        if (previewing && local.size >= 2) {
            val (pos, heading) = alongCourse(previewS)
            val p = GeoCameras.chase(pos, heading, 16.0, 6.0)
            val h = heading * PI / 180
            return raised(p, Enu(pos.east - 16 * sin(h), pos.north - 16 * cos(h)), Enu(pos.east + 10 * sin(h), pos.north + 10 * cos(h)))
        }
        val p = GeoCameras.orbit(orbitCenter, orbitDist, orbitYaw, orbitPitch)
        return raised(p, Enu(p.eyeX.toDouble(), -p.eyeZ.toDouble()), orbitCenter)
    }

    /** Position and heading [s] metres along the gate-to-gate line. */
    private fun alongCourse(s: Double): Pair<Enu, Double> {
        var rest = s
        for (i in 0 until local.size - 1) {
            val a = local[i]; val b = local[i + 1]
            val len = hypot(b.east - a.east, b.north - a.north)
            val heading = Math.toDegrees(atan2(b.east - a.east, b.north - a.north))
            if (rest <= len || i == local.size - 2) {
                val t = if (len > 0) (rest / len).coerceIn(0.0, 1.0) else 0.0
                return Enu(a.east + t * (b.east - a.east), a.north + t * (b.north - a.north)) to heading
            }
            rest -= len
        }
        return local[0] to 0.0
    }

    private fun togglePreview() { if (previewing) stopPreview() else if (local.size >= 2) { previewing = true; previewS = 0.0; addMode = false; refreshPanel() } else toast("Add at least 2 gates to preview.") }
    private fun stopPreview() { if (previewing) { previewing = false; refreshPanel() } }

    override fun onResume() {
        super.onResume()
        glView.onResume()
        if (LocationHub.hasPermission(this)) LocationHub.acquire(this, this)
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onPause() {
        Choreographer.getInstance().removeFrameCallback(this)
        LocationHub.release(this)
        glView.onPause()
        super.onPause()
    }

    override fun doFrame(frameTimeNanos: Long) {
        val dt = if (lastFrameNanos == 0L) 0.0 else ((frameTimeNanos - lastFrameNanos) / 1e9).coerceIn(0.0, 0.1)
        lastFrameNanos = frameTimeNanos
        val q = LocationHub.quality()
        val kmh = LocationHub.recorder.lastSpeed.kmh
        val lock = q.usable && kmh != null && kmh >= CourseViewActivity.LOCK_KMH
        if (lock != locked) { locked = lock; lockOverlay.visibility = if (lock) View.VISIBLE else View.GONE }
        if (previewing) {
            previewS += dt * PREVIEW_MPS
            if (previewS > course.lengthM + 10) previewS = 0.0
        }
        camera = currentCamera()
        val viewer = viewerPosition()
        viewerPin = viewer?.first.takeIf { !indoor }
        val overlay = GeoOverlay(highlightGate = selected, viewer = viewer?.first, viewerAccuracyM = viewer?.second)
        input = SceneInput(course, proj, camera, overlay, ground, terrain.mesh, locked)
        overlayView.invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun frame(t: Double): SceneFrame {
        val i = input ?: return SceneFrame(CameraPose(0f, 2f, 0f, 0f, 0f, -10f), emptyList())
        if (i.hidden) return SceneFrame(i.camera, emptyList())
        return GeoSceneBuilder.build(i.course, i.proj, i.camera, i.overlay, t, fogEnd = maxOf(600f, orbitDist.toFloat() * 3f),
            fovYDeg = FOV, hill = i.ground, terrain = i.mesh)
    }

    /** Your GPS position in the scene (and its accuracy), when it is within 3 km of the course. */
    private var viewerText: String? = null
    private fun viewerPosition(): Pair<Enu, Double?>? {
        val f = LocationHub.displayFix()
        val e = f?.let { proj.toLocal(it.point) }
        val text = when {
            f == null || e == null -> null
            hypot(e.east, e.north) > 3000 -> "you: more than 3 km away"
            f.source == com.skigatehud.core.gps.FixSource.NETWORK -> String.format(Locale.US, "you: approximate (Wi-Fi/cell) ±%.0f m", f.accuracyM ?: 0.0)
            else -> String.format(Locale.US, "you: GPS ±%.0f m", f.accuracyM ?: 0.0)
        }
        if (text != viewerText) { viewerText = text; refreshPanel() }
        if (e == null || hypot(e.east, e.north) > 3000) return null
        return e to f.accuracyM
    }

    private fun reloadTerrain() {
        if (indoor) return
        val (c, r) = courseArea()
        terrain.request(proj.toGeo(c), maxOf(700.0, r + 400.0), force = true)
    }

    fun screenMath(): ScreenMath? =
        if (overlayView.width == 0 || overlayView.height == 0) null
        else ScreenMath(camera, FOV, overlayView.width.toFloat(), overlayView.height.toFloat())

    /** Ground (hill plane) point under a screen position, or null for the sky. */
    fun groundAt(sx: Float, sy: Float): Enu? {
        val sm = screenMath() ?: return null
        val g = terrain.ground
        val (x, z) = (if (g != null) sm.hitGround(sx, sy, 4000.0) { x, z -> g.heightAt(Enu(x, -z)) }
            else sm.hitPlane(sx, sy, hill.gradEast, -hill.gradNorth, 2000.0)) ?: return null
        return Enu(x, -z)
    }

    /** Index of the gate under a screen position, or -1. */
    fun gateAt(sx: Float, sy: Float): Int {
        val sm = screenMath() ?: return -1
        var best = -1; var bestD = Style.dp(this, 34).toDouble()
        local.forEachIndexed { i, e ->
            val y = (ground.heightAt(e) ?: 0.0).toFloat()
            val a = sm.project(e.east.toFloat(), y, -e.north.toFloat()) ?: return@forEachIndexed
            val b = sm.project(e.east.toFloat(), y + SceneStyle.POLE_HEIGHT, -e.north.toFloat()) ?: return@forEachIndexed
            val d = distToSegment(sx, sy, a, b)
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }

    private fun distToSegment(px: Float, py: Float, a: ScreenPt, b: ScreenPt): Double {
        val dx = b.x - a.x; val dy = b.y - a.y
        val l2 = dx * dx + dy * dy
        val t = if (l2 < 1e-6f) 0f else (((px - a.x) * dx + (py - a.y) * dy) / l2).coerceIn(0f, 1f)
        return hypot((px - (a.x + t * dx)).toDouble(), (py - (a.y + t * dy)).toDouble())
    }

    // ---------------------------------------------------------------- touch

    private val scale by lazy {
        ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean { orbitDist = (orbitDist / d.scaleFactor).coerceIn(12.0, 2000.0); return true }
        })
    }
    private var downX = 0f; private var downY = 0f; private var lastX = 0f; private var lastY = 0f
    private var dragGate = -1; private var moved = false; private var multi = false

    fun onSceneTouch(e: MotionEvent): Boolean {
        if (locked) return true
        scale.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x; lastY = e.y; moved = false; multi = false
                dragGate = if (previewing) -1 else gateAt(e.x, e.y)
                if (dragGate >= 0) select(dragGate)
            }
            MotionEvent.ACTION_POINTER_DOWN -> { multi = true; dragGate = -1 }
            MotionEvent.ACTION_MOVE -> {
                if (hypot(e.x - downX, e.y - downY) > Style.dp(this, 8)) moved = true
                if (moved && !multi && e.pointerCount == 1) {
                    if (dragGate >= 0) groundAt(e.x, e.y)?.let { moveGate(dragGate, it) }
                    else if (!previewing) {
                        val w = overlayView.width.coerceAtLeast(1); val h = overlayView.height.coerceAtLeast(1)
                        orbitYaw -= (e.x - lastX) / w * 180.0
                        orbitPitch = (orbitPitch + (e.y - lastY) / h * 90.0).coerceIn(10.0, 88.0)
                    }
                }
                lastX = e.x; lastY = e.y
            }
            MotionEvent.ACTION_UP -> {
                if (dragGate >= 0 && moved) Log.i(LocationHub.TAG, "editor move gate ${dragGate + 1}")
                if (!moved && !multi && dragGate < 0) onTap(e.x, e.y)
                dragGate = -1
            }
            MotionEvent.ACTION_CANCEL -> dragGate = -1
        }
        return true
    }

    private fun onTap(x: Float, y: Float) {
        if (previewing) { stopPreview(); return }
        if (addMode) {
            val g = groundAt(x, y)
            if (g == null) toast("Tap on the snow (the ground), not the sky.") else addGateAt(g)
        } else select(-1)
    }

    // ---------------------------------------------------------------- files

    fun save(name: String? = null) {
        if (course.gates.isEmpty()) { toast("Add at least one gate before saving."); return }
        if (name == null && (course.name.isBlank() || course.name == "New course")) { renameDialog(saveAfter = true); return }
        if (name != null) course = course.copy(name = name)
        if (indoor) {
            val f = com.skigatehud.app.indoor.IndoorStore.saveCourse(this, course, replacing = indoorFile)
            indoorFile = f; savedName = course.name; dirty = false
            refreshPanel()
            toast("Saved virtual course “${course.name}” (a visualisation, not a facility setup).")
            return
        }
        val old = savedName
        val f = Storage.saveCourse(this, course)
        if (old != null && old != course.name) Log.i(LocationHub.TAG, "editor saved as new name (old file kept): ${f.name}")
        Storage.selectCourse(this, f)
        savedName = course.name; dirty = false
        refreshPanel()
        toast("Saved “${course.name}” and selected it for Live Run.")
        Log.i(LocationHub.TAG, "editor saved ${f.name} gates=${course.gates.size}")
    }

    private fun renameDialog(saveAfter: Boolean = false) {
        val ctx = this
        val name = EditText(this).apply { setText(course.name.takeIf { it != "New course" } ?: ""); hint = "Course name"; setSingleLine() }
        val hillIn = EditText(this).apply { setText(course.hill ?: Storage.hillName(ctx) ?: ""); hint = "Ski hill (optional)"; setSingleLine() }
        AlertDialog.Builder(this).setTitle(if (saveAfter) "Name this course" else "Course name and hill")
            .setView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; val p = Style.dp(ctx, 20); setPadding(p, Style.dp(ctx, 8), p, 0)
                addView(name); if (!indoor) addView(hillIn)
            })
            .setPositiveButton(if (saveAfter) "Save" else "OK") { _, _ ->
                val n = name.text.toString().trim().ifEmpty { "Course " + java.text.SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(java.util.Date()) }
                edit(course.copy(name = n, hill = if (indoor) com.skigatehud.core.indoor.IndoorCourse.TAG else hillIn.text.toString().trim().ifEmpty { null }), "rename")
                if (saveAfter) save(n)
            }
            .setNegativeButton("Cancel", null).show()
    }

    /** Leaving with unsaved edits asks first: save, discard or stay. */
    override fun beforeLeave(proceed: () -> Unit) {
        if (!dirty) { proceed(); return }
        AlertDialog.Builder(this).setTitle("Save changes to “${course.name}”?")
            .setMessage("Your course edits are not saved yet.")
            .setPositiveButton("Save") { _, _ -> save(); if (!dirty) proceed() }
            .setNeutralButton("Discard") { _, _ -> dirty = false; proceed() }
            .setNegativeButton("Stay", null).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = beforeLeave { @Suppress("DEPRECATION") super.onBackPressed() }

    private fun confirmDiscard(then: () -> Unit) {
        if (!dirty) { then(); return }
        AlertDialog.Builder(this).setTitle("Unsaved changes")
            .setMessage("“${course.name}” has changes that are not saved.")
            .setPositiveButton("Discard") { _, _ -> then() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun loadDialog() = confirmDiscard {
        if (indoor) {
            val items = com.skigatehud.app.indoor.IndoorStore.listCourses(this).mapNotNull { f -> com.skigatehud.app.indoor.IndoorStore.loadCourse(f)?.let { f to it } }
            if (items.isEmpty()) { toast("No saved virtual courses yet."); return@confirmDiscard }
            AlertDialog.Builder(this).setTitle("Load virtual course")
                .setItems(items.map { (_, c) -> "${c.name}  ·  ${c.gates.size} gates" }.toTypedArray()) { _, i ->
                    val (f, c) = items[i]
                    indoorFile = f; setCourse(c, com.skigatehud.core.indoor.IndoorCourse.ORIGIN); savedName = c.name; stopPreview(); addMode = false; fitView(); refreshPanel()
                }
                .setNegativeButton("Cancel", null).show()
            return@confirmDiscard
        }
        val files = Storage.listCourses(this)
        val courses = files.mapNotNull { f -> Storage.loadCourse(f)?.let { f to it } }
        if (courses.isEmpty()) { toast("No saved courses yet."); return@confirmDiscard }
        AlertDialog.Builder(this).setTitle("Load course")
            .setItems(courses.map { (_, c) -> "${c.name}  ·  ${c.gates.size} gates${c.hill?.let { " · $it" } ?: ""}" }.toTypedArray()) { _, i ->
                val (f, c) = courses[i]
                Storage.selectCourse(this, f)
                setCourse(c, null); savedName = c.name; stopPreview(); addMode = false; fitView(); refreshPanel()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun newDialog() = confirmDiscard {
        if (indoor) {
            indoorFile = null
            setCourse(com.skigatehud.core.indoor.IndoorCourse.build(com.skigatehud.core.indoor.IndoorCourse.Spec(name = "New indoor course")), com.skigatehud.core.indoor.IndoorCourse.ORIGIN)
            savedName = null; dirty = true; stopPreview(); fitView(); refreshPanel()
            return@confirmDiscard
        }
        val f = LocationHub.lastFix
        val gpsOk = f != null && LocationHub.quality().usable
        val options = arrayOf(
            if (gpsOk) String.format(Locale.US, "At my GPS position (±%.0f m)", f!!.accuracyM ?: 0.0) else "At my GPS position (no usable GPS now)",
            "Practice area (sample coordinates, not your hill)",
        )
        AlertDialog.Builder(this).setTitle("New course: where does it start?")
            .setItems(options) { _, i ->
                if (i == 0 && !gpsOk) { toast("No usable GPS position yet. Wait for “GPS good” on Home, or use the practice area."); return@setItems }
                val origin = if (i == 0) f!!.point else DemoData.SAMPLE_START
                setCourse(GeoCourse("New course", emptyList(), hill = Storage.hillName(this)), origin)
                savedName = null; stopPreview(); fitView(); setAddMode(true)
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    /** Draws gate numbers over the 3D scene and receives touches. */
    @SuppressLint("ViewConstructor")
    private inner class EditorOverlay(ctx: Context) : View(ctx) {
        private val d = resources.displayMetrics.density
        private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 14 * d; typeface = Style.CONDENSED; textAlign = Paint.Align.CENTER }
        private val bubble = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * d; color = Color.WHITE }

        init { contentDescription = "3D course editor" }

        private val pin = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Style.GREEN }
        private val pinText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#06140E"); textSize = 12 * d; typeface = Style.CONDENSED; textAlign = Paint.Align.CENTER }

        override fun onDraw(canvas: Canvas) {
            if (locked) return
            val sm = screenMath() ?: return
            // Your GPS position: a labelled pin, so it can be found at any zoom.
            viewerPin?.let { v ->
                val y = (ground.heightAt(v) ?: 0.0).toFloat()
                sm.project(v.east.toFloat(), y, -v.north.toFloat())?.let { p ->
                    canvas.drawCircle(p.x, p.y, 4 * d, pin)
                    canvas.drawLine(p.x, p.y, p.x, p.y - 18 * d, pin.apply { strokeWidth = 2 * d })
                    canvas.drawRoundRect(p.x - 18 * d, p.y - 34 * d, p.x + 18 * d, p.y - 16 * d, 9 * d, 9 * d, pin)
                    canvas.drawText("You", p.x, p.y - 21 * d, pinText)
                }
            }
            local.forEachIndexed { i, e ->
                val y = (ground.heightAt(e) ?: 0.0).toFloat()
                val top = sm.project(e.east.toFloat(), y + SceneStyle.POLE_HEIGHT + 0.9f, -e.north.toFloat()) ?: return@forEachIndexed
                val r = 12 * d
                bubble.color = if (course.gates[i].color == GateColor.RED) Style.GATE_RED else Style.GATE_BLUE
                canvas.drawCircle(top.x, top.y - r, r, bubble)
                if (i == selected) canvas.drawCircle(top.x, top.y - r, r + 3 * d, ring)
                canvas.drawText((i + 1).toString(), top.x, top.y - r + 5 * d, num)
                if (i == selected) sm.project(e.east.toFloat(), y, -e.north.toFloat())?.let { canvas.drawCircle(it.x, it.y, 16 * d, ring) }
            }
        }

        @SuppressLint("ClickableViewAccessibility") // all editor actions are also on the side panel buttons
        override fun onTouchEvent(event: MotionEvent): Boolean = onSceneTouch(event)
    }

    companion object {
        /** File name of a virtual Alpine Factory course to edit (IndoorStore); switches the editor to indoor mode. */
        const val EXTRA_INDOOR_FILE = "com.skigatehud.extra.INDOOR_FILE"
        const val FOV = 50f
        private const val PREVIEW_MPS = 12.0
    }
}
