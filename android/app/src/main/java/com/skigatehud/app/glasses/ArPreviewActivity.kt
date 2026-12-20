package com.skigatehud.app.glasses

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.Presentation
import android.content.Intent
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.util.Log
import android.view.Choreographer
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.skigatehud.app.AppPrefs
import com.skigatehud.app.CourseGLView
import com.skigatehud.app.CourseViewActivity
import com.skigatehud.app.OrientationTracker
import com.skigatehud.app.R
import com.skigatehud.app.Ui
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.map.HillMapActivity
import com.skigatehud.app.terrain.TerrainState
import com.skigatehud.app.ui.SectionActivity
import com.skigatehud.app.ui.Style
import com.skigatehud.core.CameraPose
import com.skigatehud.core.SceneFrame
import com.skigatehud.core.geo.ArPreview
import com.skigatehud.core.geo.BuckHill
import com.skigatehud.core.geo.Enu
import com.skigatehud.core.geo.Geo
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.HillModel
import com.skigatehud.core.geo.LocalProjection
import com.skigatehud.core.glasses.SeeThroughSpec
import java.io.File
import java.util.Locale

/**
 * AR Preview tab: the saved course's red and blue gates in true size and perspective, from a
 * viewpoint on the real terrain, on pure black for the see-through glasses.
 *
 * Honest limits, shown on screen at all times:
 *  - HEAD-RELATIVE, not world-locked: this Android path gets no head tracking from the Air 2
 *    (that needs the XREAL SDK in the Unity build), so the gates move with your head;
 *  - the viewpoint is a map position (or GPS ± metres), so the overlay is a preview of the plan,
 *    not a marker on the real snow;
 *  - stationary only: the gates disappear while GPS shows you moving.
 */
class ArPreviewActivity : SectionActivity(), Choreographer.FrameCallback {
    override val section = Section.AR

    var course: GeoCourse? = null; private set
    private var courseFile: File? = null
    var proj = LocalProjection(BuckHill.CENTER); private set
    /**
     * Set while showing a virtual Alpine Factory course: a made-up slope (its own pitch), no real
     * terrain, no GPS viewpoint, and never selected as the hill course.
     */
    var indoorGround: com.skigatehud.core.geo.Ground? = null; private set
    val isIndoor get() = indoorGround != null
    val terrain = TerrainState(this, maxCells = 40) { onTerrain() }
    var viewpoints: List<ArPreview.Viewpoint> = emptyList(); private set
    var vpIndex = 0; private set
    /** View direction offsets from the viewpoint's heading, set by dragging. */
    var yawOffset = 0.0; private set
    var pitch = -6.0; private set
    /** Next rebuild sets [pitch] to [ArPreview.suggestedPitchDeg] (new course / viewpoint / "Face the course"). */
    private var autoPitch = true
    var useCompass = false; private set
    var gpsViewpoint: ArPreview.Viewpoint? = null; private set
    var result: ArPreview.Result? = null; private set
    var locked = false; private set
    @Volatile private var frame: SceneFrame = SceneFrame(CameraPose(0f, 2f, 0f, 0f, 2f, -10f), emptyList())

    /** The 3D view on this screen: a GL view or a Canvas view, depending on [method]. */
    private lateinit var glView: View
    private lateinit var hudPhone: TextView
    private lateinit var courseText: TextView
    private lateinit var vpText: TextView
    private lateinit var glassesText: TextView
    private lateinit var gateText: TextView
    private lateinit var calText: TextView
    private lateinit var stereoChip: TextView
    private lateinit var compassChip: TextView
    private lateinit var panel: View
    private var presentation: Presentation? = null
    private var glassesGl: View? = null
    /** Rendering method (chosen in the transparency test after a confirmed check on the glasses; GL black by default). */
    lateinit var method: com.skigatehud.core.TransparencyTest.Method; private set
    private val hideHud = Runnable { if (fullScreen) hudPhone.visibility = View.INVISIBLE }
    private var glassesHud: TextView? = null
    private var orientation: OrientationTracker? = null
    var fullScreen = false; private set

    val tracking get() = if (useCompass) ArPreview.Tracking.PHONE_COMPASS else ArPreview.Tracking.HEAD_RELATIVE
    val viewpoint get() = gpsViewpoint ?: viewpoints.getOrNull(vpIndex)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        orientation = OrientationTracker(this).takeIf { it.available }
        buildUi()
        loadCourse(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); setIntent(intent); loadCourse(intent)
    }

    private fun loadCourse(i: Intent) {
        i.getStringExtra(EXTRA_INDOOR_COURSE)?.let { name ->
            com.skigatehud.app.indoor.IndoorStore.courseFile(this, name)?.let { setIndoorCourse(it); return }
        }
        val f = i.getStringExtra(HillMapActivity.EXTRA_COURSE_FILE)?.let { File(Storage.coursesDir(this), it) }?.takeIf { it.isFile }
            ?: Storage.selectedCourseFile(this)
        setCourse(f)
    }

    /** Shows a virtual indoor course (visualisation only) on its own made-up slope. */
    fun setIndoorCourse(f: File) {
        val c = com.skigatehud.app.indoor.IndoorStore.loadCourse(f)?.takeIf { it.gates.isNotEmpty() } ?: run { setCourse(null); return }
        course = c; courseFile = f
        gpsViewpoint = null; vpIndex = 0; yawOffset = 0.0; pitch = -6.0; autoPitch = true
        proj = LocalProjection(com.skigatehud.core.indoor.IndoorCourse.ORIGIN)
        indoorGround = com.skigatehud.core.indoor.IndoorCourse.ground(c)
        viewpoints = ArPreview.viewpoints(c, proj)
        rebuild()
    }

    fun setCourse(f: File?) {
        indoorGround = null
        val c = f?.let { Storage.loadCourse(it) }?.takeIf { it.gates.isNotEmpty() }
        course = c; courseFile = f.takeIf { c != null }
        gpsViewpoint = null; vpIndex = 0; yawOffset = 0.0; pitch = -6.0; autoPitch = true
        if (c != null) {
            val center = c.start ?: c.gates.first().point
            proj = if (BuckHill.contains(center)) LocalProjection(BuckHill.CENTER) else LocalProjection(center)
            val radius = (c.gates.map { it.point } + listOfNotNull(c.start, c.finish)).maxOf { Geo.distanceM(center, it) } + 150
            if (BuckHill.contains(center)) terrain.request(BuckHill.CENTER, BuckHill.RADIUS_M) else terrain.request(center, radius)
            terrain.bind(proj, proj.toLocal(center), 50.0)
            viewpoints = ArPreview.viewpoints(c, proj)
            Storage.selectCourse(this, f!!)
        } else viewpoints = emptyList()
        rebuild()
    }

    private fun onTerrain() { if (isIndoor) return; terrain.bind(proj, viewpoint?.pos ?: Enu(0.0, 0.0), 50.0); rebuild() }

    // ------------------------------------------------------------------ scene

    private val glassesFovY: Float get() = ArPreview.verticalFovDeg(SeeThroughSpec.AIR2_DIAGONAL_FOV_DEG, 1920, 1080).toFloat()

    /** Rebuilds the scene from the current viewpoint and direction. */
    fun rebuild() {
        val c = course; val vp = viewpoint
        if (c == null || vp == null) {
            frame = SceneFrame(CameraPose(0f, 2f, 0f, 0f, 2f, -10f), emptyList()); result = null
            refresh(); requestRender(); return
        }
        val heading = if (useCompass) orientation?.takeIf { it.ready }?.headingDeg() ?: vp.headingDeg else vp.headingDeg + yawOffset
        val ground = indoorGround ?: terrain.ground ?: HillModel.FLAT
        fun build() = ArPreview.build(c, proj, ground, vp.pos, AppPrefs.eyeHeightM, heading, pitch, glassesFovY, 16f / 9f,
            if (AppPrefs.sideBySide) IPD_M else 0f, AppPrefs.calibration)
        var r = build()
        if (autoPitch && (indoorGround ?: terrain.ground) != null) {
            // Look at the visible gates ahead (their median elevation angle), not at a fixed −6°.
            pitch = ArPreview.suggestedPitchDeg(r.gates, fallbackDeg = pitch); autoPitch = false
            r = build()
        }
        result = r
        frame = if (locked) r.frame.copy(boxes = emptyList()) else r.frame
        refresh(); requestRender()
    }

    private fun View.render() { if (this is CourseGLView) requestRender() else invalidate() }
    private fun View.frames(): Long = (this as? CourseGLView)?.renderer?.frameCount ?: (this as? CanvasSceneView)?.framesDrawn ?: 0L
    private val transparentMethod get() = method == com.skigatehud.core.TransparencyTest.Method.GL_ALPHA

    /** A view drawing [frame] with the chosen [method]. Nothing but the gates; the background is cleared, not painted. */
    private fun makeSceneView(ctx: android.content.Context): View = when (method) {
        com.skigatehud.core.TransparencyTest.Method.GL_BLACK -> CourseGLView(ctx).apply { attachOnDemand { frame } }
        com.skigatehud.core.TransparencyTest.Method.GL_ALPHA -> CourseGLView(ctx).apply { makeTranslucent(); attachOnDemand { frame } }
        com.skigatehud.core.TransparencyTest.Method.CANVAS_BLACK -> CanvasSceneView(ctx) { frame }
    }

    private fun requestRender() { if (::glView.isInitialized) glView.render(); glassesGl?.render() }

    override fun doFrame(frameTimeNanos: Long) {
        val q = LocationHub.quality()
        val kmh = LocationHub.recorder.lastSpeed.kmh
        val lock = q.usable && kmh != null && kmh >= CourseViewActivity.LOCK_KMH
        if (lock != locked) { locked = lock; rebuild() }
        if (useCompass && orientation?.ready == true) rebuild()
        Choreographer.getInstance().postFrameCallback(this)
    }

    // ------------------------------------------------------------------ UI

    private var glassesRow: LinearLayout? = null

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        val ctx = this
        method = AppPrefs.glassesMethod
        glView = makeSceneView(this)
        hudPhone = Style.text(this, "", 12f, Color.argb(220, 230, 235, 240), Style.MEDIUM).apply { id = R.id.arModeText; setPadding(Style.dp(ctx, 10), Style.dp(ctx, 8), Style.dp(ctx, 10), 0) }
        val stage = FrameLayout(this).apply {
            setBackgroundColor(if (transparentMethod) Color.TRANSPARENT else Color.BLACK)
            addView(glView, FrameLayout.LayoutParams(-1, -1))
            addView(hudPhone, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
            setOnTouchListener { _, e -> onStageTouch(e) }
        }
        fun small(label: String, kind: Style.Kind = Style.Kind.SECONDARY, onClick: () -> Unit) =
            Style.button(this, label, null, kind, 52) { onClick() }.apply { textSize = 15f; setPadding(Style.dp(ctx, 6), 0, Style.dp(ctx, 6), 0) }
        fun chip(onClick: () -> Unit) = Style.text(ctx, "", 15f, Style.TEXT, Style.MEDIUM).apply {
            gravity = Gravity.CENTER; val p = Style.dp(ctx, 12); setPadding(p, p, p, p); isClickable = true; setOnClickListener { onClick() }
            background = Style.rounded(Style.SURFACE2, 14f, ctx)
        }
        fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, top) }
        fun pair(a: View, b: View) = Style.hbox(this).apply {
            addView(a, LinearLayout.LayoutParams(0, -2, 1f)); addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 6) })
        }
        courseText = Style.text(this, "", 20f, Style.TEXT, Style.CONDENSED)
        vpText = Style.text(this, "", 14f, Style.TEXT)
        glassesText = Style.text(this, "", 13f, Style.DIM)
        courseText.maxLines = 2
        gateText = Style.text(this, "", 13f, Style.DIM, android.graphics.Typeface.MONOSPACE)
        calText = Style.text(this, "", 12f, Style.DIM)
        stereoChip = chip { AppPrefs.setSideBySide(this, !AppPrefs.sideBySide); rebuild() }.apply { id = R.id.btnArStereo }
        compassChip = chip { useCompass = !useCompass; if (useCompass && orientation == null) { useCompass = false; toast("This device has no rotation sensor.") }; rebuild() }
        // Status: what works here and what this hardware does not support, said plainly.
        fun statusRow(color: Int, title: String, detail: TextView?) = Style.hbox(ctx).apply {
            gravity = Gravity.TOP
            setPadding(0, Style.dp(ctx, 6), 0, Style.dp(ctx, 6))
            addView(View(ctx).apply { background = Style.rounded(color, 5f, ctx) },
                LinearLayout.LayoutParams(Style.dp(ctx, 10), Style.dp(ctx, 10)).apply { topMargin = Style.dp(ctx, 5); marginEnd = Style.dp(ctx, 10) })
            addView(Style.vbox(ctx).apply {
                addView(Style.text(ctx, title, 15f, Style.TEXT, Style.MEDIUM))
                if (detail != null) addView(detail.apply { setPadding(0, Style.dp(ctx, 2), 0, 0) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val statusCard = Style.card(this, 14).apply {
            id = R.id.arStatusCard
            addView(Style.caption(ctx, "Connection and tracking"))
            addView(statusRow(Style.GREEN, "Gate rendering on this screen", Style.text(ctx, "Red and blue gates in true size and perspective · " + method.label, 13f, Style.DIM)))
            val confirmed = method != com.skigatehud.core.TransparencyTest.Method.GL_BLACK
            addView(statusRow(if (confirmed) Style.GREEN else Style.YELLOW,
                if (confirmed) "See-through: confirmed by you" else "See-through on the glasses: not confirmed",
                Style.text(ctx, if (confirmed) "You saw the room around the gates with this method in the transparency test."
                    else "Run the glasses transparency test (More options) to check it on your Air 2.", 13f, Style.DIM)))
            addView(Style.hbox(ctx).apply { addView(statusRow(Style.DIM, "Glasses output", glassesText), LinearLayout.LayoutParams(-1, -2)) }.also { glassesRow = it })
            addView(statusRow(Style.YELLOW, "Head-relative · not world-locked", Style.text(ctx, "Gates turn with your head. The Air 2 gives this Android view no head tracking.", 13f, Style.DIM)))
            addView(statusRow(Style.RED, "World-locked anchoring: not supported", Style.text(ctx, "Needs 6DoF glasses (Air 2 Ultra / One + Eye). The Air 2 has no cameras.", 13f, Style.DIM)))
            addView(Style.text(ctx, "Why: tap ›", 13f, Style.ACCENT, Style.MEDIUM).apply {
                setPadding(0, Style.dp(ctx, 6), 0, 0)
                setOnClickListener { android.app.AlertDialog.Builder(ctx).setTitle("Tracking on the Air 2").setMessage(R.string.ar_tracking_explain).setPositiveButton("OK", null).show() }
            })
        }
        val more = com.skigatehud.app.ui.Expandable(ctx, "More options", "Compass · side-by-side · transparency test · diagnostics · other viewers")
        more.body.apply {
            addView(compassChip, lp(2))
            addView(stereoChip, lp(8))
            addView(small("Glasses transparency test", Style.Kind.SECONDARY) { startActivity(Intent(ctx, TransparencyTestActivity::class.java)) }.apply { id = R.id.btnArTransparency }, lp(8))
            addView(Style.text(ctx, "Rendering method: " + method.label + if (method == com.skigatehud.core.TransparencyTest.Method.GL_BLACK) " (default)" else " (confirmed by you in the transparency test)", 12.5f, Style.DIM), lp(4))
            addView(small("Diagnostics") { go(Section.AR_DIAGNOSTICS) }.apply { id = R.id.btnArDiagnostics }, lp(8))
            addView(Style.caption(ctx, "Other viewers"), lp(14))
            addView(small("Inspect the course in 3D", Style.Kind.QUIET) { inspect() }.apply { id = R.id.btnArInspect }, lp(6))
            addView(small("Open in Unity viewer (3DoF)", Style.Kind.QUIET) { openUnityViewer() }.apply { id = R.id.btnArUnity }, lp(6))
            addView(Style.text(ctx, getString(R.string.ar_unity_explain), 12.5f, Style.DIM), lp(4))
            addView(Style.caption(ctx, "Gates from here"), lp(14))
            addView(gateText, lp(4))
        }
        panel = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            background = Style.gradient(Style.blend(Style.BG, Style.SURFACE, 0.6f), Style.BG, 0f, ctx)
            addView(Style.vbox(ctx).apply {
                val p = Style.dp(ctx, 14); setPadding(p, p, p, p)
                addView(Style.caption(ctx, "AR Preview · stationary only", Style.ACCENT))
                addView(Style.hbox(ctx).apply {
                    addView(courseText, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(Style.text(ctx, "Change", 14f, Style.ACCENT, Style.MEDIUM).apply {
                        val pp = Style.dp(ctx, 8); setPadding(pp, pp, pp, pp); setOnClickListener { chooseCourse() }
                    })
                }, lp(4))
                addView(Style.button(ctx, "Show on glasses (full screen)", R.drawable.ic_glasses, Style.Kind.PRIMARY, 60) { setFullScreen(true) }.apply { id = R.id.btnArGlasses; textSize = 16f }, lp(10))
                addView(Style.button(ctx, "Calibrate", R.drawable.ic_target, Style.Kind.SECONDARY, 60) { go(Section.AR_CALIBRATE) }.apply { id = R.id.btnArCalibrate }, lp(8))
                addView(calText, lp(6))
                addView(statusCard, lp(12))
                addView(Style.card(ctx, 14).apply {
                    addView(Style.caption(ctx, "Viewpoint"))
                    addView(vpText, lp(6))
                    addView(pair(small("◀ Previous") { stepViewpoint(-1) }, small("Next ▶") { stepViewpoint(1) }.apply { id = R.id.btnArViewpoint }), lp(8))
                    addView(pair(small("My GPS position", Style.Kind.QUIET) { useGps() }, small("Face the course", Style.Kind.QUIET) { yawOffset = 0.0; autoPitch = true; rebuild() }), lp(6))
                    addView(Style.text(ctx, "Drag the view to look around (that only turns the virtual view).", 12.5f, Style.DIM), lp(6))
                }, lp(12))
                addView(more.view, lp(12))
                addView(Style.text(ctx, getString(R.string.ar_safety), 12.5f, Style.YELLOW), lp(12))
            })
        }
        setSectionContent(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(stage, LinearLayout.LayoutParams(0, -1, 1f))
            addView(panel, LinearLayout.LayoutParams(Style.dp(ctx, 320), -1))
        })
    }

    private var lastX = 0f; private var lastY = 0f; private var downX = 0f; private var downY = 0f

    private fun onStageTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lastX = e.x; lastY = e.y; downX = e.x; downY = e.y }
            MotionEvent.ACTION_MOVE -> {
                if (!useCompass) {
                    val h = glView.height.coerceAtLeast(1)
                    val degPerPx = glassesFovY / h
                    yawOffset -= (e.x - lastX) * degPerPx
                    pitch = (pitch + (e.y - lastY) * degPerPx).coerceIn(-45.0, 30.0)
                    rebuild()
                }
                lastX = e.x; lastY = e.y
            }
            MotionEvent.ACTION_UP -> if (fullScreen && kotlin.math.hypot(e.x - downX, e.y - downY) < Style.dp(this, 10)) setFullScreen(false)
        }
        return true
    }

    /** Mirror mode: the black AR view fills the whole screen (the glasses show the same picture). Tap to leave. */
    private var mirrorChecked = false

    fun setFullScreen(on: Boolean) {
        fullScreen = on
        // The status line is light text: show it for 3 s, then leave only the gates.
        hudPhone.removeCallbacks(hideHud); hudPhone.visibility = View.VISIBLE
        if (on) hudPhone.postDelayed(hideHud, 3000)
        panel.visibility = if (on) View.GONE else View.VISIBLE
        setChromeVisible(!on)
        if (on) toast("Glasses view: only the gates on black. Tap to show the controls.")
        refresh()
    }

    fun stepViewpoint(d: Int) {
        if (viewpoints.isEmpty()) return
        gpsViewpoint = null
        vpIndex = (vpIndex + d + viewpoints.size) % viewpoints.size
        yawOffset = 0.0; autoPitch = true
        terrain.bind(proj, viewpoints[vpIndex].pos, 50.0)
        rebuild()
    }

    /** Viewpoint at the current GPS position, facing the nearest gate. Labelled with its ± accuracy. */
    fun useGps() {
        if (isIndoor) { toast("Virtual indoor courses are not placed anywhere real, so there is no GPS viewpoint."); return }
        if (!LocationHub.hasPermission(this)) { Ui.requestLocation(this); return }
        val c = course ?: return
        val f = LocationHub.displayFix() ?: run { toast("No GPS position yet."); return }
        val e = proj.toLocal(f.point)
        if (c.gates.none { Geo.distanceM(it.point, f.point) < 1500 }) { toast("You are ${Ui.distance(Geo.distanceM(f.point, c.gates.first().point))} from this course."); return }
        val near = c.gates.map { proj.toLocal(it.point) }.minByOrNull { kotlin.math.hypot(it.east - e.east, it.north - e.north) }!!
        val h = (Math.toDegrees(kotlin.math.atan2(near.east - e.east, near.north - e.north)) + 360) % 360
        gpsViewpoint = ArPreview.Viewpoint("My GPS position", e, h, fromGps = true, accuracyM = f.accuracyM)
        yawOffset = 0.0; autoPitch = true
        terrain.bind(proj, e, 50.0)
        rebuild()
    }

    private fun chooseCourse() {
        if (isIndoor) {
            val items = com.skigatehud.app.indoor.IndoorStore.listCourses(this).mapNotNull { f -> com.skigatehud.app.indoor.IndoorStore.loadCourse(f)?.let { f to it } }
            AlertDialog.Builder(this).setTitle("Virtual indoor course")
                .setItems((items.map { (_, c) -> "${c.name} · ${c.gates.size} gates" } + "Hill courses instead…").toTypedArray()) { _, i ->
                    if (i < items.size) setIndoorCourse(items[i].first) else { indoorGround = null; chooseCourse() }
                }
                .setNegativeButton("Close", null).show()
            return
        }
        val items = Storage.listCourses(this).mapNotNull { f -> Storage.loadCourse(f)?.takeIf { it.gates.isNotEmpty() }?.let { f to it } }
        if (items.isEmpty()) { toast("No saved courses yet: create one in the Course Creator."); return }
        AlertDialog.Builder(this).setTitle("Course for the AR preview")
            .setItems(items.map { (_, c) -> "${c.name} · ${c.gates.size} gates" }.toTypedArray()) { _, i -> setCourse(items[i].first) }
            .setNegativeButton("Close", null).show()
    }

    private fun compass(b: Double) = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((b + 22.5) % 360) / 45).toInt()]

    fun refresh() {
        if (!::courseText.isInitialized) return
        val c = course; val vp = viewpoint; val r = result
        courseText.text = if (c != null && isIndoor) "${c.name} · VIRTUAL INDOOR (not the facility setup)" else c?.name ?: "No course"
        val heading = r?.frame?.camera?.let { cam -> (Math.toDegrees(kotlin.math.atan2((cam.targetX - cam.eyeX).toDouble(), -(cam.targetZ - cam.eyeZ).toDouble())) + 360) % 360 }
        vpText.text = when {
            c == null -> "Save a course in the Course Creator first, then come back here."
            vp == null -> ""
            else -> buildString {
                append(vp.label)
                if (vp.fromGps) append(vp.accuracyM?.let { String.format(Locale.US, " (GPS ±%.0f m: the view may be off by that much)", it) } ?: " (GPS, accuracy unknown)")
                if (isIndoor) {
                    append(String.format(Locale.US, "\nVirtual %.0f° slope: a visualisation, not placed anywhere real", c.slopeDeg ?: 0.0))
                    heading?.let { append(String.format(Locale.US, "\nEyes %.1f m above the virtual snow", AppPrefs.eyeHeightM)) }
                    return@buildString
                }
                val p = proj.toGeo(vp.pos)
                append(String.format(Locale.US, "\n%.6f, %.6f", p.lat, p.lon))
                terrain.ground?.let { g -> (g as? com.skigatehud.core.geo.TerrainGround)?.elevationAt(vp.pos)?.let { append(String.format(Locale.US, " · ground %.1f m", it)) } }
                    ?: append(" · no terrain: flat ground assumed")
                heading?.let { append(String.format(Locale.US, "\nFacing %.0f° %s · eyes %.1f m above the snow", it, compass(it), AppPrefs.eyeHeightM)) }
            }
        }
        compassChip.text = if (useCompass) "Aim with phone compass: on (±10° or worse)" else "Aim with phone compass: off"
        stereoChip.text = if (AppPrefs.sideBySide) "Side-by-side 3D: on (glasses in SBS mode)" else "Side-by-side 3D: off (same image to both eyes)"
        val disp = presentationDisplay()
        (glassesRow?.getChildAt(0) as? LinearLayout)?.getChildAt(0)?.background = Style.rounded(if (disp != null) Style.GREEN else Style.YELLOW, 5f, this)
        glassesText.text = if (disp != null) "Showing on ${disp.name} (${disp.mode.physicalWidth}×${disp.mode.physicalHeight}) as a separate display. Black = see-through."
            else "No separate glasses display found. In mirror mode the glasses show this screen: use Full screen."
        gateText.text = when {
            locked -> "Hidden: GPS shows you moving. Stop to see the preview."
            r == null -> ""
            else -> String.format(Locale.US, "%d of %d gates drawn (%d hidden by the slope), %d in the glasses' view\n",
                r.gates.count { !it.hiddenBySlope }, r.gates.size, r.gates.count { it.hiddenBySlope }, r.gates.count { it.inView && !it.hiddenBySlope }) +
                r.gates.joinToString("\n") { ArPreview.describe(it) }
        }
        calText.text = "Calibration: " + AppPrefs.calibration.describe() + if (AppPrefs.calibration.isDefault) "" else " (chosen by eye, applied here)"
        publishStatus(heading, disp)
        val hud = if (c == null || vp == null) "" else String.format(Locale.US, "%s · %s · HEAD-RELATIVE", vp.label, heading?.let { "facing %.0f° %s".format(Locale.US, it, compass(it)) } ?: "")
        hudPhone.text = if (locked) "Moving: preview hidden" else hud
        glassesHud?.text = if (locked) "" else hud
    }

    /** Shares what this screen is doing with the AR diagnostics page (values computed here or reported by Android). */
    private fun publishStatus(heading: Double?, disp: Display?) {
        val c = course; val vp = viewpoint; val r = result
        ArStatus.last = ArStatus.Snapshot(
            updatedMs = System.currentTimeMillis(), courseName = c?.name, viewpointLabel = vp?.label,
            viewpointLatLon = vp?.let { val p = proj.toGeo(it.pos); String.format(Locale.US, "%.6f, %.6f", p.lat, p.lon) },
            viewpointFromGps = vp?.fromGps == true, gpsAccuracyM = vp?.accuracyM,
            groundElevationM = r?.eyeGroundM, headingDeg = heading, pitchDeg = pitch, tracking = tracking.label,
            stereo = AppPrefs.sideBySide, calibrated = !AppPrefs.calibration.isDefault,
            outputDisplay = disp?.let { "${it.name} (display ${it.displayId}, ${it.mode.physicalWidth}×${it.mode.physicalHeight})" },
            gatesTotal = r?.gates?.size ?: 0, gatesDrawn = r?.gates?.count { !it.hiddenBySlope } ?: 0,
            gatesInView = r?.gates?.count { it.inView && !it.hiddenBySlope } ?: 0, hiddenWhileMoving = locked,
            phoneFrames = glView.frames(), glassesFrames = glassesGl?.frames(), fullScreen = fullScreen, method = method.label)
    }

    /** Opens the course in the Course Creator's 3D inspection view. */
    fun inspect() {
        val f = courseFile ?: run { toast("No saved course to inspect."); return }
        if (isIndoor) {
            startActivity(Intent(this, com.skigatehud.app.indoor.IndoorCourseActivity::class.java).putExtra(com.skigatehud.app.indoor.IndoorCourseActivity.EXTRA_FILE, f.name))
            return
        }
        go(Section.MAP) { putExtra(HillMapActivity.EXTRA_COURSE_FILE, f.name); putExtra(HillMapActivity.EXTRA_INSPECT, true) }
    }

    /**
     * Starts the separate Unity viewer (package [UNITY_PACKAGE]) with this course, if it is installed.
     * The Unity viewer reads head rotation through the XREAL XR plugin; it is built separately in the
     * Unity Editor and has not been run on hardware by this project.
     */
    fun openUnityViewer() {
        val c = course ?: run { toast("No course loaded."); return }
        val launch = packageManager.getLaunchIntentForPackage(UNITY_PACKAGE)
        if (launch == null) {
            AlertDialog.Builder(this).setTitle("Unity viewer not installed")
                .setMessage(getString(R.string.ar_unity_missing, UNITY_PACKAGE))
                .setPositiveButton("OK", null).show()
            return
        }
        launch.putExtra(EXTRA_COURSE_GPX, com.skigatehud.core.geo.Gpx.writeCourse(c)).putExtra(EXTRA_EYE_HEIGHT, AppPrefs.eyeHeightM.toFloat())
        startActivity(launch)
    }

    // ------------------------------------------------------------------ glasses display

    private fun presentationDisplay(): Display? =
        getSystemService(DisplayManager::class.java)?.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)?.firstOrNull()

    private fun showOnGlasses() {
        if (presentation != null) return
        val d = presentationDisplay() ?: return
        val ctx = this
        presentation = object : Presentation(this, d) {
            override fun onCreate(savedInstanceState: Bundle?) {
                super.onCreate(savedInstanceState)
                window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val gl = makeSceneView(context)
                if (transparentMethod) window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
                val hud = Style.text(context, "", 12f, Color.argb(200, 230, 235, 240), Style.MEDIUM).apply { setPadding(Style.dp(ctx, 16), Style.dp(ctx, 10), 0, 0) }
                setContentView(FrameLayout(context).apply {
                    setBackgroundColor(if (transparentMethod) Color.TRANSPARENT else Color.BLACK)
                    addView(gl, FrameLayout.LayoutParams(-1, -1)); addView(hud, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
                })
                glassesGl = gl; glassesHud = hud
            }
            override fun onStart() { super.onStart(); (glassesGl as? CourseGLView)?.onResume() }
            override fun onStop() { (glassesGl as? CourseGLView)?.onPause(); super.onStop() }
        }.apply { setOnDismissListener { presentation = null; glassesGl = null; glassesHud = null }; show() }
        Log.i(LocationHub.TAG, "AR preview on presentation display ${d.name}")
        refresh()
    }

    override fun onResume() {
        super.onResume()
        (glView as? CourseGLView)?.onResume()
        if (transparentMethod) window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        orientation?.start()
        if (LocationHub.hasPermission(this)) LocationHub.acquire(this, this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showOnGlasses()
        // Mirror mode: the glasses show this whole screen, so the grey side panel and rail would
        // glow in the glasses as an opaque rectangle. Start with only the black 3D view.
        if (presentation == null && !mirrorChecked) { mirrorChecked = true; setFullScreen(true) }
        rebuild()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onPause() {
        Choreographer.getInstance().removeFrameCallback(this)
        LocationHub.release(this)
        orientation?.stop()
        (glView as? CourseGLView)?.onPause()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onPause()
    }

    override fun onDestroy() { presentation?.dismiss(); presentation = null; super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (fullScreen) setFullScreen(false) else @Suppress("DEPRECATION") super.onBackPressed() }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    companion object {
        /** Typical adult eye distance; only used for the optional side-by-side mode. */
        const val IPD_M = 0.063f
        /** The Unity viewer's application id (unity/XrealSkiGates, Editor/SkiGatesSetup.cs). */
        const val UNITY_PACKAGE = "com.skigatehud.xreal"
        /** Must match GeoViewerApp.ExtraCourseGpx / ExtraEyeHeight in the Unity project. */
        /** File name of a virtual Alpine Factory course (IndoorStore). */
        const val EXTRA_INDOOR_COURSE = "com.skigatehud.extra.INDOOR_COURSE"
        const val EXTRA_COURSE_GPX = "com.skigatehud.extra.COURSE_GPX"
        const val EXTRA_EYE_HEIGHT = "com.skigatehud.extra.EYE_HEIGHT_M"
    }
}
