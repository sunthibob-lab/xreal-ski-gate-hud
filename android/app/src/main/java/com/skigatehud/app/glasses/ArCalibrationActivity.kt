package com.skigatehud.app.glasses

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.skigatehud.app.AppPrefs
import com.skigatehud.app.CourseGLView
import com.skigatehud.app.R
import com.skigatehud.app.ui.SectionActivity
import com.skigatehud.app.ui.Style
import com.skigatehud.core.ArCalibration
import com.skigatehud.core.CalibrationScene
import com.skigatehud.core.SceneFrame
import com.skigatehud.core.geo.ArPreview
import com.skigatehud.core.glasses.SeeThroughSpec
import java.util.Locale

/**
 * Stationary AR calibration: a test pattern on black (horizon line, centre cross, one red gate at a
 * chosen distance, ground bars every 5 m) and buttons to shift, roll, magnify and move it until it
 * matches what you see through the glasses. Values are chosen by eye and saved in [AppPrefs]; the AR
 * Preview applies them. Nothing is measured, and the gates stay head-relative after calibration.
 */
class ArCalibrationActivity : SectionActivity() {
    override val section = Section.AR_CALIBRATE

    /** The values being edited (saved only with [save]). */
    var working: ArCalibration = ArCalibration.DEFAULT; private set
    var testDistanceM = 10f; private set
    @Volatile private var frame: SceneFrame = CalibrationScene.build(ArCalibration.DEFAULT, 23.5f)

    private lateinit var glView: CourseGLView
    private lateinit var values: TextView
    private lateinit var glassesText: TextView
    private lateinit var distChips: List<Pair<Float, TextView>>
    private lateinit var panel: View
    private lateinit var output: GlassesOutput
    var fullScreen = false; private set

    private val fovY get() = ArPreview.verticalFovDeg(SeeThroughSpec.AIR2_DIAGONAL_FOV_DEG, 1920, 1080).toFloat()
    val unsaved get() = working != AppPrefs.calibration

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        working = AppPrefs.calibration
        output = GlassesOutput(this) { frame }
        buildUi()
        rebuild()
    }

    fun rebuild() {
        frame = CalibrationScene.build(working, fovY, if (AppPrefs.sideBySide) ArPreviewActivity.IPD_M else 0f, testDistanceM,
            eyeHeightM = AppPrefs.eyeHeightM.toFloat())
        if (::glView.isInitialized) glView.requestRender()
        output.requestRender()
        refresh()
    }

    fun adjust(f: (ArCalibration) -> ArCalibration) { working = f(working).clamped(); rebuild() }

    fun setTestDistance(m: Float) { testDistanceM = m; rebuild() }

    fun save() {
        AppPrefs.setCalibration(this, working)
        working = AppPrefs.calibration
        toast(if (working.isDefault) "Calibration cleared (defaults)." else "Calibration saved. The AR Preview uses it now.")
        refresh()
    }

    /** Back to the defaults and saved straight away (asks first unless [confirm] is false). */
    fun reset(confirm: Boolean = true) {
        val go = { working = ArCalibration.DEFAULT; save(); rebuild() }
        if (!confirm) { go(); return }
        AlertDialog.Builder(this).setTitle("Reset calibration?")
            .setMessage("All values go back to the defaults (no shift, no roll, size ×1, no distance offset) and are saved.")
            .setPositiveButton("Reset") { _, _ -> go() }.setNegativeButton("Cancel", null).show()
    }

    fun revert() { working = AppPrefs.calibration; rebuild() }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        val ctx = this
        glView = CourseGLView(this).apply { attachOnDemand { frame } }
        val stage = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(glView, FrameLayout.LayoutParams(-1, -1))
            addView(Style.text(ctx, "CALIBRATION PATTERN · BLACK = SEE-THROUGH", 12f, Color.argb(200, 230, 235, 240), Style.MEDIUM).apply {
                setPadding(Style.dp(ctx, 10), Style.dp(ctx, 8), 0, 0) }, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
            setOnClickListener { if (fullScreen) setFullScreen(false) }
        }
        fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, top) }
        fun btn(label: String, id: Int = View.NO_ID, kind: Style.Kind = Style.Kind.SECONDARY, onClick: () -> Unit) =
            Style.button(this, label, null, kind, 48) { onClick() }.apply { textSize = 15f; setPadding(Style.dp(ctx, 4), 0, Style.dp(ctx, 4), 0); this.id = id }
        fun row(vararg v: View) = Style.hbox(this).apply {
            v.forEachIndexed { i, b -> addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = Style.dp(ctx, 6) }) }
        }
        fun step(title: String, body: String, vararg controls: View) = Style.card(this, 10).apply {
            addView(Style.text(ctx, title, 15f, Style.TEXT, Style.CONDENSED))
            addView(Style.text(ctx, body, 12f, Style.DIM), lp(4))
            controls.forEach { addView(it, lp(6)) }
        }
        values = Style.text(this, "", 13f, Style.TEXT).apply { id = R.id.calValues }
        glassesText = Style.text(this, "", 12f, Style.DIM)
        distChips = listOf(5f, 10f, 20f).map { m ->
            m to Style.text(ctx, "${m.toInt()} m", 14f, Style.TEXT, Style.MEDIUM).apply {
                gravity = Gravity.CENTER; val p = Style.dp(ctx, 8); setPadding(p, p, p, p); isClickable = true; setOnClickListener { setTestDistance(m) }
            }
        }
        val c = 0.01f; val e = 0.0025f; val r = 0.25f; val s = 0.02f; val d = 0.5f
        panel = ScrollView(this).apply {
            setBackgroundColor(Style.SURFACE)
            addView(Style.vbox(ctx).apply {
                val p = Style.dp(ctx, 14); setPadding(p, p, p, p)
                addView(Style.caption(ctx, "AR calibration · stationary", Style.GATE_RED))
                addView(Style.text(ctx, getString(R.string.cal_intro), 13f, Style.DIM), lp(4))
                addView(glassesText, lp(6))
                addView(btn("Full screen (mirror mode)", kind = Style.Kind.PRIMARY) { setFullScreen(true) }, lp(6))
                addView(step("1 · Centre", getString(R.string.cal_center),
                    row(btn("◀", R.id.btnCalLeft) { adjust { it.copy(centerX = it.centerX - c) } }, btn("▶", R.id.btnCalRight) { adjust { it.copy(centerX = it.centerX + c) } },
                        btn("▲", R.id.btnCalUp) { adjust { it.copy(centerY = it.centerY + c) } }, btn("▼", R.id.btnCalDown) { adjust { it.copy(centerY = it.centerY - c) } })), lp(10))
                addView(step("2 · Left / right eye", getString(R.string.cal_eyes),
                    row(btn("Closer", R.id.btnCalEyeMinus) { adjust { it.copy(eyeShift = it.eyeShift - e) } }, btn("Apart", R.id.btnCalEyePlus) { adjust { it.copy(eyeShift = it.eyeShift + e) } })), lp(8))
                addView(step("3 · Horizon", getString(R.string.cal_horizon),
                    row(btn("↺", R.id.btnCalRollCcw) { adjust { it.copy(rollDeg = it.rollDeg - r) } }, btn("↻", R.id.btnCalRollCw) { adjust { it.copy(rollDeg = it.rollDeg + r) } })), lp(8))
                addView(step("4 · Gate size", getString(R.string.cal_size),
                    row(btn("Smaller", R.id.btnCalSizeMinus) { adjust { it.copy(sizeScale = it.sizeScale - s) } }, btn("Bigger", R.id.btnCalSizePlus) { adjust { it.copy(sizeScale = it.sizeScale + s) } }),
                    row(*distChips.map { it.second }.toTypedArray())), lp(8))
                addView(step("5 · Gate distance", getString(R.string.cal_distance),
                    row(btn("Nearer", R.id.btnCalDistMinus) { adjust { it.copy(distanceOffsetM = it.distanceOffsetM - d) } }, btn("Farther", R.id.btnCalDistPlus) { adjust { it.copy(distanceOffsetM = it.distanceOffsetM + d) } })), lp(8))
                addView(Style.caption(ctx, "Values"), lp(14))
                addView(values, lp(4))
                addView(btn("Save calibration", R.id.btnCalSave, Style.Kind.PRIMARY) { save() }, lp(8))
                addView(row(btn("Undo changes", kind = Style.Kind.QUIET) { revert() }, btn("Reset", R.id.btnCalReset, Style.Kind.QUIET) { reset() }), lp(6))
                addView(btn("Back to AR Preview", kind = Style.Kind.QUIET) { leave { go(Section.AR) } }, lp(6))
                addView(Style.text(ctx, getString(R.string.cal_limits), 12f, Style.YELLOW), lp(12))
            })
        }
        setSectionContent(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(stage, LinearLayout.LayoutParams(0, -1, 1f))
            addView(panel, LinearLayout.LayoutParams(Style.dp(ctx, 310), -1))
        })
    }

    fun refresh() {
        if (!::values.isInitialized) return
        val w = working
        values.text = String.format(Locale.US,
            "Centre: %+.0f%% across, %+.0f%% up\nEye offset: %+.2f%% (side-by-side only)\nHorizon roll: %+.2f°\nSize: ×%.2f (field of view %.1f° high)\nDistance offset: %+.1f m\nTest gate: %.0f m ahead, 4 m wide\n%s",
            w.centerX * 100, w.centerY * 100, w.eyeShift * 100, w.rollDeg, w.sizeScale, w.scaledFovYDeg(fovY), w.distanceOffsetM, testDistanceM,
            when {
                unsaved -> "Not saved yet."
                AppPrefs.calibration.isDefault -> "Saved: defaults (not calibrated)."
                else -> "Saved " + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(AppPrefs.calibrationTimeMs)) + "."
            })
        for ((m, chip) in distChips) chip.background = Style.rounded(if (m == testDistanceM) Style.SURFACE2 else Style.SURFACE, 12f, this, if (m == testDistanceM) Style.TEXT else Style.STROKE)
        val disp = output.display
        glassesText.text = (if (disp != null) "Pattern on ${disp.name} (separate display, as reported by Android)."
            else "No separate glasses display: use Full screen so mirrored glasses show only the pattern.") +
            if (AppPrefs.sideBySide) " Side-by-side 3D is on." else " Side-by-side 3D is off (step 2 has no effect)."
        output.setHud(if (unsaved) "Calibrating · not saved" else "Calibrating")
    }

    fun setFullScreen(on: Boolean) {
        fullScreen = on
        panel.visibility = if (on) View.GONE else View.VISIBLE
        (window.decorView.findViewById<View>(android.R.id.content) as? android.view.ViewGroup)?.getChildAt(0)?.let { root ->
            (root as? LinearLayout)?.getChildAt(0)?.visibility = if (on) View.GONE else View.VISIBLE
        }
        if (on) toast("Tap the pattern to leave full screen.")
    }

    private fun leave(proceed: () -> Unit) {
        if (!unsaved) { proceed(); return }
        AlertDialog.Builder(this).setTitle("Save the calibration?")
            .setPositiveButton("Save") { _, _ -> save(); proceed() }
            .setNegativeButton("Discard") { _, _ -> working = AppPrefs.calibration; proceed() }
            .setNeutralButton("Cancel", null).show()
    }

    override fun beforeLeave(proceed: () -> Unit) = leave(proceed)

    override fun onResume() {
        super.onResume()
        glView.onResume()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        output.show()
        rebuild()
    }

    override fun onPause() {
        glView.onPause()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onPause()
    }

    override fun onDestroy() { output.dismiss(); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (fullScreen) setFullScreen(false) else leave { @Suppress("DEPRECATION") super.onBackPressed() } }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
