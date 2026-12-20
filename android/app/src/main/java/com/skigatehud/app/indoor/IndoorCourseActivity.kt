package com.skigatehud.app.indoor

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.skigatehud.app.R
import com.skigatehud.app.Ui
import com.skigatehud.app.glasses.ArPreviewActivity
import com.skigatehud.app.glasses.CanvasSceneView
import com.skigatehud.app.ui.LabeledSlider
import com.skigatehud.app.ui.Segmented
import com.skigatehud.app.ui.Style
import com.skigatehud.app.ui.pill
import com.skigatehud.core.CameraPose
import com.skigatehud.core.SceneFrame
import com.skigatehud.core.geo.Enu
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.GeoOverlay
import com.skigatehud.core.geo.GeoSceneBuilder
import com.skigatehud.core.geo.LocalProjection
import com.skigatehud.core.indoor.IndoorCourse
import com.skigatehud.core.indoor.TrainingProfiles
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Virtual course designer for indoor training: red/blue gates on a made-up slope, drawn in 3D
 * (software renderer, so it also works where GL is unavailable). It is a visualisation for
 * planning and review; the facility's staff decide whether and how anything is set on the real
 * revolving slope, which is much shorter than most of these layouts.
 */
class IndoorCourseActivity : Activity() {
    companion object {
        /** File name in [IndoorStore.coursesDir] to open. */
        const val EXTRA_FILE = "indoor_course_file"
        /** Opened from the session plan: saving also picks the course for the active plan. */
        const val EXTRA_PICK_FOR_PLAN = "indoor_pick_for_plan"
        const val VISUAL_ONLY = "Visualisation only. The real slope's setup (gates, width, speed, pitch) is decided by facility staff and may be nothing like this."
    }

    var spec = IndoorCourse.Spec(); private set
    var course: GeoCourse = IndoorCourse.build(spec); private set
    var file: File? = null; private set
    var dirty = false; private set
    /** True when the gates were moved in the 3D editor, so they no longer follow the sliders exactly. */
    private var handEdited = false

    private val proj = LocalProjection(IndoorCourse.ORIGIN)
    private var yaw = 150.0; private var pitch = 24.0; private var dist = 80.0
    var frame: SceneFrame = SceneFrame(CameraPose(0f, 10f, 30f, 0f, 0f, 0f), emptyList()); private set

    lateinit var scene: CanvasSceneView; private set
    private lateinit var nameField: android.widget.EditText
    private lateinit var sliders: List<LabeledSlider>
    private lateinit var firstColor: Segmented
    private lateinit var summary: TextView
    private lateinit var notes: TextView
    private lateinit var review: LinearLayout
    private lateinit var title: TextView
    private lateinit var editedNote: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ctx = this
        intent.getStringExtra(EXTRA_FILE)?.let { IndoorStore.courseFile(this, it) }?.let { load(it) }
            ?: IndoorStore.listCourses(this).firstOrNull()?.takeIf { intent.getBooleanExtra(EXTRA_PICK_FOR_PLAN, false).not() }?.let { load(it) }

        // ---- 3D stage ----
        scene = CanvasSceneView(this) { frame }.apply { transparent = true; id = R.id.indoorScene; contentDescription = "3D preview of the virtual course" }
        val detector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean { dist = (dist / d.scaleFactor).coerceIn(10.0, 600.0); rebuild(); return true }
        })
        var lx = 0f; var ly = 0f
        @SuppressLint("ClickableViewAccessibility")
        val stage = FrameLayout(this).apply {
            background = Style.gradient(Color.parseColor("#1B2C4D"), Color.parseColor("#070D19"), 0f, ctx)
            addView(scene, FrameLayout.LayoutParams(-1, -1))
            setOnTouchListener { _, e ->
                detector.onTouchEvent(e)
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { lx = e.x; ly = e.y }
                    MotionEvent.ACTION_MOVE -> if (!detector.isInProgress && e.pointerCount == 1) {
                        yaw = (yaw - (e.x - lx) * 0.35 + 360) % 360
                        pitch = (pitch + (e.y - ly) * 0.25).coerceIn(6.0, 85.0)
                        lx = e.x; ly = e.y; rebuild()
                    }
                }
                true
            }
            addView(Style.vbox(ctx).apply {
                val p = Style.dp(ctx, 12); setPadding(p, p, p, p)
                addView(Style.pill(ctx, "VISUALISATION · NOT THE FACILITY SETUP", Style.YELLOW).apply { id = R.id.indoorVisualBadge })
                title = Style.text(ctx, "", 22f, Style.TEXT, Style.CONDENSED)
                addView(title, IndoorUi.lp(ctx, 6))
            }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
            addView(Style.hbox(ctx).apply {
                val p = Style.dp(ctx, 10); setPadding(p, p, p, p)
                fun view(label: String, id: Int, y: Double, pt: Double, d: Double?) = Style.button(ctx, label, null, Style.Kind.SECONDARY, 44) {
                    yaw = y; pitch = pt; dist = d ?: fitDistance(); rebuild()
                }.apply { this.id = id; textSize = 14f }
                addView(view("From the start", R.id.btnIndoorViewStart, 180.0, 14.0, null))
                addView(view("Side", R.id.btnIndoorViewSide, 270.0, 12.0, null), LinearLayout.LayoutParams(-2, -2).apply { marginStart = Style.dp(ctx, 8) })
                addView(view("Overhead", R.id.btnIndoorViewTop, 180.0, 80.0, null), LinearLayout.LayoutParams(-2, -2).apply { marginStart = Style.dp(ctx, 8) })
            }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START))
            addView(Style.text(ctx, "Drag to orbit · pinch to zoom", 13f, Style.alpha(Style.TEXT, 170)).apply {
                val p = Style.dp(ctx, 12); setPadding(p, p, p, p)
            }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END))
        }

        // ---- side panel ----
        val panel = Style.vbox(this).apply { val p = Style.dp(ctx, 16); setPadding(p, Style.dp(ctx, 12), p, Style.dp(ctx, 24)) }
        panel.addView(Style.hbox(this).apply {
            addView(Style.text(ctx, "‹  Back", 16f, Style.ACCENT, Style.MEDIUM).apply {
                id = R.id.btnIndoorBack; val p = Style.dp(ctx, 8); setPadding(0, p, Style.dp(ctx, 12), p)
                setOnClickListener { leave() }
            })
            addView(android.view.View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
            addView(IndoorUi.brandMark(ctx))
        })
        panel.addView(Style.text(this, "Virtual course", 26f, Style.TEXT, Style.CONDENSED), IndoorUi.lp(this, 4))
        panel.addView(Style.text(this, VISUAL_ONLY, 13.5f, Style.YELLOW).apply { id = R.id.indoorVisualNote }, IndoorUi.lp(this, 4))
        panel.addView(Style.hbox(this).apply {
            addView(Style.button(ctx, "Saved courses", R.drawable.ic_list, Style.Kind.SECONDARY, 48) { chooseSaved() }.apply { id = R.id.btnIndoorSaved }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(Style.button(ctx, "New", R.drawable.ic_add, Style.Kind.QUIET, 48) { confirmDiscard { newCourse() } }.apply { id = R.id.btnIndoorNew },
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = Style.dp(ctx, 8) })
        }, IndoorUi.lp(this, 12))

        nameField = IndoorUi.field(this, "Course name", spec.name, 1, R.id.indoorCourseName)
        panel.addView(IndoorUi.labelled(this, "Name", nameField), IndoorUi.lp(this, 12))

        fun m(v: Double) = if (abs(v - Math.round(v)) < 0.05) "${Math.round(v)} m" else String.format(Locale.US, "%.1f m", v)
        sliders = listOf(
            LabeledSlider(this, "Gates", IndoorCourse.MIN_GATES.toDouble(), IndoorCourse.MAX_GATES.toDouble(), 1.0, { "${it.toInt()}" }) { change(spec.copy(gateCount = it.toInt())) },
            LabeledSlider(this, "Gate spacing", IndoorCourse.MIN_SPACING_M, IndoorCourse.MAX_SPACING_M, 0.5, ::m) { change(spec.copy(spacingM = it)) },
            LabeledSlider(this, "Course width (side-to-side offset)", IndoorCourse.MIN_WIDTH_M, IndoorCourse.MAX_WIDTH_M, 0.5, ::m) { change(spec.copy(courseWidthM = it)) },
            LabeledSlider(this, "Virtual slope pitch", IndoorCourse.MIN_PITCH_DEG, IndoorCourse.MAX_PITCH_DEG, 1.0, { "${it.toInt()}°" }) { change(spec.copy(pitchDeg = it)) },
            LabeledSlider(this, "Gate width", IndoorCourse.MIN_GATE_WIDTH_M, IndoorCourse.MAX_GATE_WIDTH_M, 0.5, ::m) { change(spec.copy(gateWidthM = it)) },
        )
        val ids = listOf(R.id.indoorSliderGates, R.id.indoorSliderSpacing, R.id.indoorSliderWidth, R.id.indoorSliderPitch, R.id.indoorSliderGateWidth)
        sliders.forEachIndexed { i, s -> s.view.id = ids[i]; panel.addView(s.view, IndoorUi.lp(this, if (i == 0) 12 else 6)) }
        sliders[3].setNote("Made-up pitch for the picture; staff set the real slope's pitch.")

        firstColor = Segmented(this, listOf("Red first", "Blue first")) { i -> change(spec.copy(firstBlue = i == 1)) }
        firstColor.view.id = R.id.indoorFirstColor
        panel.addView(IndoorUi.labelled(this, "First gate", firstColor.view), IndoorUi.lp(this, 10))

        editedNote = Style.text(this, "Gates were moved in the 3D editor. Moving a slider lays them out again from the sliders.", 13f, Style.YELLOW)
        panel.addView(editedNote, IndoorUi.lp(this, 8))
        summary = Style.text(this, "", 16f, Style.TEXT, Style.CONDENSED).apply { id = R.id.indoorCourseSummary }
        notes = Style.text(this, "", 13.5f, Style.DIM)
        panel.addView(summary, IndoorUi.lp(this, 10))
        panel.addView(notes, IndoorUi.lp(this, 2))

        panel.addView(IndoorUi.row(this,
            Style.button(this, "Save", null, Style.Kind.PRIMARY, 54) { save() }.apply { id = R.id.btnIndoorSave },
            Style.button(this, "Delete", null, Style.Kind.QUIET, 54) { delete() }.apply { id = R.id.btnIndoorDelete }, gapDp = 8), IndoorUi.lp(this, 14))
        panel.addView(Style.button(this, "Edit gates in the 3D editor", R.drawable.ic_nav_course, Style.Kind.SECONDARY, 52) { openEditor() }.apply { id = R.id.btnIndoorEditor }, IndoorUi.lp(this, 8))
        panel.addView(Style.button(this, "AR preview on glasses (stationary)", R.drawable.ic_glasses, Style.Kind.SECONDARY, 52) { arPreview() }.apply { id = R.id.btnIndoorAr }, IndoorUi.lp(this, 8))

        review = Style.vbox(this).apply { id = R.id.indoorCourseReview }
        panel.addView(review, IndoorUi.lp(this, 18))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setBackgroundColor(Style.BG)
            addView(stage, LinearLayout.LayoutParams(0, -1, 1.35f))
            addView(ScrollView(ctx).apply { isFillViewport = true; addView(panel) }, LinearLayout.LayoutParams(0, -1, 1f))
        }
        setContentView(root)
        dist = fitDistance()
        syncControls()
        rebuild()
    }

    override fun onResume() {
        super.onResume(); Ui.hideSystemBars(this)
        // Coming back from the 3D editor: reload what it saved.
        file?.takeIf { it.isFile && !dirty }?.let { f -> IndoorStore.loadCourse(f)?.let { if (it != course) { applyLoaded(f, it); syncControls(); rebuild() } } }
        if (::review.isInitialized) renderReview()
    }

    // ---------------------------------------------------------------- model

    private fun load(f: File) { IndoorStore.loadCourse(f)?.let { applyLoaded(f, it) } }

    private fun applyLoaded(f: File, c: GeoCourse) {
        file = f; course = c; dirty = false
        spec = IndoorCourse.specOf(c) ?: IndoorCourse.Spec(name = c.name)
        handEdited = IndoorCourse.build(spec).gates.map { it.point } .zip(c.gates.map { it.point }).let { pairs ->
            pairs.size != c.gates.size || pairs.any { (a, b) -> com.skigatehud.core.geo.Geo.distanceM(a, b) > 0.3 }
        }
    }

    fun change(s: IndoorCourse.Spec) {
        spec = s.clamped().copy(name = nameField.text.toString().trim().ifEmpty { "Indoor course" })
        course = IndoorCourse.build(spec); dirty = true; handEdited = false
        syncControls(sliders = false); rebuild()
    }

    private fun newCourse() {
        file = null; spec = IndoorCourse.Spec(name = "Indoor course"); course = IndoorCourse.build(spec); dirty = true; handEdited = false
        dist = fitDistance(); syncControls(); rebuild()
    }

    private fun syncControls(sliders: Boolean = true) {
        if (!::summary.isInitialized) return
        if (sliders) {
            nameField.setText(spec.name)
            val v = listOf(spec.gateCount.toDouble(), spec.spacingM, spec.courseWidthM, spec.pitchDeg, spec.gateWidthM)
            this.sliders.forEachIndexed { i, s -> s.set(v[i]) }
            firstColor.select(if (spec.firstBlue) 1 else 0)
        }
        title.text = course.name + if (dirty) " ·  unsaved" else ""
        summary.text = IndoorCourse.describe(course) + String.format(Locale.US, " · %.0f m long", spec.lengthM)
        notes.text = (IndoorCourse.notes(spec) + "Real revolving slopes are far shorter than most layouts here.").joinToString("\n")
        editedNote.visibility = if (handEdited) android.view.View.VISIBLE else android.view.View.GONE
        renderReview()
    }

    private fun fitDistance(): Double = (spec.lengthM * 0.75 + spec.courseWidthM * 2 + 18).coerceIn(15.0, 400.0)

    /** Rebuilds the 3D frame from the course and the orbit camera (centred on the course's middle). */
    fun rebuild() {
        val ground = IndoorCourse.ground(course)
        val local = course.gates.map { proj.toLocal(it.point) }
        val ce = if (local.isEmpty()) Enu(0.0, 0.0) else Enu(local.map { it.east }.average(), local.map { it.north }.average())
        val cy = ground.heightAt(ce) ?: 0.0
        val yr = Math.toRadians(yaw); val pr = Math.toRadians(pitch)
        val horiz = dist * cos(pr)
        val ex = ce.east - horiz * sin(yr); val en = ce.north - horiz * cos(yr)
        // Height measured from the virtual slope under the camera, so the uphill views stay above the snow.
        val eyeGround = ground.heightAt(Enu(ex, en)) ?: cy
        val cam = CameraPose(ex.toFloat(), (maxOf(cy, eyeGround) + dist * sin(pr)).toFloat(), (-en).toFloat(), ce.east.toFloat(), cy.toFloat(), (-ce.north).toFloat())
        val start = proj.toLocal(course.start ?: IndoorCourse.ORIGIN)
        val finish = course.finish?.let { proj.toLocal(it) }
        frame = GeoSceneBuilder.build(course, proj, cam,
            GeoOverlay(start = start, finish = finish, startHeadingDeg = IndoorCourse.BEARING_DEG, finishHeadingDeg = IndoorCourse.BEARING_DEG),
            fogEnd = 900f, hill = ground)
        if (::title.isInitialized) title.text = course.name + if (dirty) " ·  unsaved" else ""
        scene.invalidate()
    }

    // ---------------------------------------------------------------- actions

    fun save(): File {
        val name = nameField.text.toString().trim().ifEmpty { "Indoor course" }
        spec = spec.copy(name = name); course = course.copy(name = name)
        val f = IndoorStore.saveCourse(this, course, replacing = file)
        file = f; dirty = false
        if (intent.getBooleanExtra(EXTRA_PICK_FOR_PLAN, false)) {
            IndoorStore.update(this) { l -> l.activePlan?.let { l.withPlan(it.copy(courseFile = f.name)) } ?: l }
        }
        Toast.makeText(this, "Saved “$name” (virtual)", Toast.LENGTH_SHORT).show()
        syncControls(sliders = false)
        return f
    }

    private fun delete() {
        val f = file ?: run { newCourse(); return }
        AlertDialog.Builder(this).setTitle("Delete “${course.name}”?")
            .setMessage("Sessions that used it keep their notes.")
            .setPositiveButton("Delete") { _, _ ->
                IndoorStore.deleteCourse(f)
                val next = IndoorStore.listCourses(this).firstOrNull()
                if (next != null) { load(next); dist = fitDistance(); syncControls(); rebuild() } else newCourse()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun chooseSaved() = confirmDiscard {
        val items = IndoorStore.listCourses(this).mapNotNull { f -> IndoorStore.loadCourse(f)?.let { f to it } }
        if (items.isEmpty()) { Toast.makeText(this, "No saved virtual courses yet.", Toast.LENGTH_SHORT).show(); return@confirmDiscard }
        AlertDialog.Builder(this).setTitle("Saved virtual courses")
            .setItems(items.map { (_, c) -> "${c.name}  ·  ${IndoorCourse.describe(c)}" }.toTypedArray()) { _, i ->
                applyLoaded(items[i].first, items[i].second); dist = fitDistance(); syncControls(); rebuild()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun openEditor() {
        val f = if (dirty || file == null) save() else file!!
        startActivity(Intent(this, com.skigatehud.app.CourseSetupActivity::class.java).putExtra(com.skigatehud.app.CourseSetupActivity.EXTRA_INDOOR_FILE, f.name))
    }

    private fun arPreview() = IndoorUi.confirmStationary(this, "AR course preview") {
        val f = if (dirty || file == null) save() else file!!
        startActivity(Intent(this, ArPreviewActivity::class.java).putExtra(ArPreviewActivity.EXTRA_INDOOR_COURSE, f.name))
    }

    private fun confirmDiscard(then: () -> Unit) {
        if (!dirty) { then(); return }
        AlertDialog.Builder(this).setTitle("Unsaved changes")
            .setMessage("“${course.name}” has changes that are not saved.")
            .setPositiveButton("Save") { _, _ -> save(); then() }
            .setNeutralButton("Discard") { _, _ -> dirty = false; then() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun leave() = confirmDiscard { finish() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = leave()

    /** Before and after training: plans and sessions that used this course, with their notes. */
    private fun renderReview() {
        val ctx = this
        review.removeAllViews()
        val name = file?.name
        review.addView(IndoorUi.sectionTitle(this, "Before & after training", "Plans and sessions that used this course."))
        if (name == null) { review.addView(Style.text(this, "Save the course to link it to a plan or session.", 14f, Style.FAINT), IndoorUi.lp(this, 6)); return }
        val log = IndoorStore.load(this)
        val plans = log.plans.filter { it.courseFile == name }
        val sessions = log.sessionsNewestFirst.filter { it.courseFile == name }
        if (plans.isEmpty() && sessions.isEmpty()) review.addView(Style.text(this, "Not used yet. Pick it in “Start a training log”.", 14f, Style.FAINT), IndoorUi.lp(this, 6))
        plans.filter { it.id == log.activePlanId }.forEach { p ->
            review.addView(IndoorUi.accentCard(this, IndoorUi.BLUE, 12).apply {
                addView(Style.caption(ctx, "Before · planned " + IndoorUi.date(p.createdMs)))
                addView(Style.text(ctx, TrainingProfiles.byId(p.profileId)?.title ?: "", 16f, Style.TEXT, Style.CONDENSED))
                p.goals.take(3).forEach { addView(Style.text(ctx, "◦  $it", 14f, Style.DIM)) }
            }, IndoorUi.lp(this, 8))
        }
        sessions.take(4).forEach { s ->
            review.addView(IndoorUi.accentCard(this, IndoorUi.RED, 12).apply {
                isClickable = true
                setOnClickListener { startActivity(Intent(ctx, SessionLogActivity::class.java).putExtra(SessionLogActivity.EXTRA_SESSION_ID, s.id)) }
                addView(Style.caption(ctx, "After · " + IndoorUi.date(s.dateMs)))
                addView(Style.text(ctx, TrainingProfiles.byId(s.profileId)?.title ?: "", 16f, Style.TEXT, Style.CONDENSED))
                if (s.wentWell.isNotBlank()) addView(Style.text(ctx, "Went well: ${s.wentWell}", 14f, Style.DIM))
                if (s.needsImprovement.isNotBlank()) addView(Style.text(ctx, "To improve: ${s.needsImprovement}", 14f, Style.DIM))
            }, IndoorUi.lp(this, 8))
        }
    }
}
