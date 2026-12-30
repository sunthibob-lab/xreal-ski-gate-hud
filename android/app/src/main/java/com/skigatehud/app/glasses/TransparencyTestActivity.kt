package com.skigatehud.app.glasses

import android.app.Activity
import android.app.Presentation
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.skigatehud.app.AppPrefs
import com.skigatehud.app.CourseGLView
import com.skigatehud.app.R
import com.skigatehud.app.Ui
import com.skigatehud.app.ui.Style
import com.skigatehud.core.TransparencyTest
import com.skigatehud.core.TransparencyTest.Method
import com.skigatehud.core.glasses.SeeThroughSpec
import java.util.Locale

/**
 * Minimal optical see-through test: one red and one blue 3D pole and nothing else, rendered three
 * different ways ([Method]). For each, the app reads back what it actually rendered (pure black or
 * not) and the user answers what they see through the glasses. Only a method the user has confirmed
 * ("room visible: yes") can then be chosen for the treadmill view.
 *
 * Where the test goes: a separate presentation display if Android offers one (controls stay on the
 * Beam Pro screen); otherwise this screen itself, full screen, with nothing but the poles until you
 * tap it (the glasses then mirror it).
 */
class TransparencyTestActivity : Activity() {
    var method: Method = Method.GL_BLACK; private set
    /** True while the poles fill the screen (mirror mode); false while the controls are shown. */
    var showingTest = false; private set
    var lastReport: TransparencyTest.PixelReport? = null; private set

    private lateinit var root: FrameLayout
    private lateinit var controls: View
    private lateinit var status: TextView
    private lateinit var answerBox: LinearLayout
    private lateinit var useButton: TextView
    private var testView: View? = null
    private var presentation: Presentation? = null
    private var presentationRoot: FrameLayout? = null
    private val handler = Handler(Looper.getMainLooper())

    private val fovY get() = com.skigatehud.core.glasses.SeeThroughSpec.verticalFovDeg(SeeThroughSpec.AIR2_DIAGONAL_FOV_DEG, 1920, 1080).toFloat()
    private val frame by lazy { TransparencyTest.scene(fovY) }

    val glassesDisplay: Display? get() = presentation?.display

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppPrefs.load(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        controls = buildControls()
        root.addView(controls, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        GlassesOutput.presentationDisplay(this)?.let { showPresentation(it) }
        refresh()
    }

    // ------------------------------------------------------------------ the test frame

    /** Builds the view for [m]. Exactly two poles; the background is cleared, never painted grey. */
    private fun makeTestView(m: Method, ctx: android.content.Context): View = when (m) {
        Method.GL_BLACK -> CourseGLView(ctx).apply { attachOnDemand { frame } }
        Method.GL_ALPHA -> CourseGLView(ctx).apply { makeTranslucent(); attachOnDemand { frame } }
        Method.CANVAS_BLACK -> CanvasSceneView(ctx) { frame }
    }

    /** Starts the test with [m]: on the glasses display, or full screen here. */
    fun start(m: Method) {
        method = m
        removeTestView()
        val host = presentationRoot
        if (host != null) {
            presentation?.window?.setBackgroundDrawable(ColorDrawable(if (m == Method.GL_ALPHA) Color.TRANSPARENT else Color.BLACK))
            host.setBackgroundColor(if (m == Method.GL_ALPHA) Color.TRANSPARENT else Color.BLACK)
            testView = makeTestView(m, host.context).also { host.addView(it, 0, FrameLayout.LayoutParams(-1, -1)) }
        } else {
            window.setBackgroundDrawable(ColorDrawable(if (m == Method.GL_ALPHA) Color.TRANSPARENT else Color.BLACK))
            root.setBackgroundColor(if (m == Method.GL_ALPHA) Color.TRANSPARENT else Color.BLACK)
            testView = makeTestView(m, this).also { v ->
                v.setOnClickListener { showControls() }
                root.addView(v, 0, FrameLayout.LayoutParams(-1, -1))
            }
            controls.visibility = View.GONE
            showingTest = true
            Ui.hideSystemBars(this)
        }
        (testView as? CourseGLView)?.let { it.onResume(); it.requestRender() }
        lastReport = null
        handler.postDelayed({ readBack() }, 700)
        refresh()
    }

    private fun removeTestView() {
        testView?.let { v -> (v as? CourseGLView)?.onPause(); (v.parent as? ViewGroup)?.removeView(v) }
        testView = null
    }

    fun showControls() {
        showingTest = false
        controls.visibility = View.VISIBLE
        if (presentationRoot == null) {
            // Leave the poles out of the phone screen while answering: the glasses mirror this screen.
            removeTestView(); root.setBackgroundColor(Color.BLACK); window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        }
        refresh()
    }

    /** Reads back the frame this app rendered and classifies the pixels. */
    fun readBack() {
        val v = testView ?: return
        when (v) {
            is CanvasSceneView -> v.readPixels()?.let { (px, _, _) -> onPixels(method, TransparencyTest.analyze(px)) }
            is CourseGLView -> {
                val m = method
                v.renderer?.readback = { px, _, _ -> val r = TransparencyTest.analyze(px); handler.post { onPixels(m, r) } }
                v.requestRender()
            }
        }
    }

    private fun onPixels(m: Method, r: TransparencyTest.PixelReport) {
        if (m != method) return
        lastReport = r
        record(m, "pixels", r.describe() + if (r.backgroundClean) " · background clean" else " · BACKGROUND NOT BLACK")
        refresh()
    }

    // ------------------------------------------------------------------ answers

    private fun record(m: Method, what: String, value: String) {
        val r = AppPrefs.transparencyResults(this).toMutableMap()
        r["${m.name}.$what"] = value
        r["${m.name}.time"] = System.currentTimeMillis().toString()
        r["${m.name}.display"] = glassesDisplay?.let { "${it.name} (separate display)" } ?: "this screen (mirror mode)"
        AppPrefs.setTransparencyResults(this, r)
    }

    /** The user's answer for [m]: [what] = "room" (real room visible around the poles) or "poles" (both poles visible). */
    fun answer(m: Method, what: String, value: String) { record(m, what, value); refresh() }

    /** A method may be used by the treadmill view only after the user saw the room through the glasses with it. */
    fun confirmed(m: Method): Boolean {
        val r = AppPrefs.transparencyResults(this)
        return r["${m.name}.room"] == "yes" && r["${m.name}.poles"] == "yes"
    }

    fun useInTreadmill(m: Method) {
        if (!confirmed(m)) return
        AppPrefs.setGlassesMethod(this, m); refresh()
    }

    // ------------------------------------------------------------------ UI

    private fun buildControls(): View {
        val ctx = this
        fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, top) }
        fun chip(label: String, onClick: () -> Unit) = Style.text(ctx, label, 15f, Style.TEXT, Style.MEDIUM).apply {
            gravity = Gravity.CENTER; val p = Style.dp(ctx, 10); setPadding(p, p, p, p); isClickable = true; setOnClickListener { onClick() }
            background = Style.rounded(Style.SURFACE2, 12f, ctx, Style.STROKE)
        }
        status = Style.text(this, "", 13f, Style.TEXT).apply { id = R.id.ttStatus }
        answerBox = Style.vbox(this)
        useButton = chip("") { useInTreadmill(method) }.apply { id = R.id.btnTtUse }
        val methods = Style.vbox(this).apply {
            Method.values().forEach { m ->
                addView(chip("Test: " + m.label) { start(m) }.apply { id = when (m) { Method.GL_BLACK -> R.id.btnTtGlBlack; Method.CANVAS_BLACK -> R.id.btnTtCanvas; Method.GL_ALPHA -> R.id.btnTtGlAlpha } }, lp(6))
            }
        }
        return ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                val p = Style.dp(ctx, 16); setPadding(p, p, p, p)
                addView(Style.vbox(ctx).apply {
                    addView(Style.caption(ctx, "Glasses transparency test · stationary", Style.GATE_RED))
                    addView(Style.text(ctx, getString(R.string.tt_intro), 13f, Style.DIM), lp(4))
                    addView(methods, lp(8))
                    addView(chip("Close") { finish() }, lp(14))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(Style.vbox(ctx).apply {
                    addView(status)
                    addView(answerBox, lp(8))
                    addView(useButton, lp(10))
                    addView(Style.text(ctx, getString(R.string.tt_physics), 12f, Style.YELLOW), lp(12))
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 16) })
            })
        }
    }

    fun refresh() {
        if (!::status.isInitialized) return
        val r = AppPrefs.transparencyResults(this)
        status.text = buildString {
            append(if (glassesDisplay != null) "Glasses: separate display \"${glassesDisplay!!.name}\" (as reported by Android). The poles go there; these controls stay here.\n"
                else "No separate glasses display: the test fills this screen (the glasses mirror it). Tap the black screen to come back here.\n")
            append("\nMethod: ${method.label}\n${method.explain}\n")
            append("\nRendered frame (read back from this app): ")
            append(r["${method.name}.pixels"] ?: lastReport?.describe() ?: "not checked yet")
            append("\n\nYour answers (not measured):")
            for (m in Method.values()) append(String.format(Locale.US, "\n• %s: room visible %s, poles visible %s", m.label,
                r["${m.name}.room"] ?: "–", r["${m.name}.poles"] ?: "–"))
            append("\n\ntreadmill view uses: ${AppPrefs.glassesMethod.label}")
        }
        answerBox.removeAllViews()
        for ((what, q) in listOf("room" to "With ${method.label}: is the real room clearly visible around the poles, with no dark or grey rectangle?",
                "poles" to "Are both the red and the blue pole visible?")) {
            answerBox.addView(Style.text(this, q, 13f, Style.TEXT))
            answerBox.addView(Style.hbox(this).apply {
                for ((v, label) in listOf("yes" to "Yes", "no" to "No", "unsure" to "Unsure")) {
                    val sel = r["${method.name}.$what"] == v
                    addView(Style.text(context, label, 14f, if (sel) Color.BLACK else Style.TEXT, Style.MEDIUM).apply {
                        gravity = Gravity.CENTER; val p = Style.dp(context, 8); setPadding(p, p, p, p); isClickable = true
                        background = Style.rounded(if (sel) (if (v == "yes") Style.GREEN else if (v == "no") Style.RED else Style.DIM) else Style.SURFACE, 12f, context, Style.STROKE)
                        setOnClickListener { answer(method, what, v) }
                        tag = "$what:$v"
                    }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = Style.dp(context, 4) })
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(this@TransparencyTestActivity, 4); bottomMargin = Style.dp(this@TransparencyTestActivity, 8) })
        }
        val ok = confirmed(method)
        useButton.text = when {
            AppPrefs.glassesMethod == method -> "The treadmill view uses this method"
            ok -> "Use ${method.label} in the treadmill view"
            else -> "Use in treadmill view: answer Yes to both questions first"
        }
        useButton.isEnabled = ok && AppPrefs.glassesMethod != method
        useButton.alpha = if (useButton.isEnabled) 1f else 0.5f
    }

    // ------------------------------------------------------------------ glasses display

    private fun showPresentation(d: Display) {
        presentation = object : Presentation(this, d) {
            override fun onCreate(savedInstanceState: Bundle?) {
                super.onCreate(savedInstanceState)
                window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val host = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
                setContentView(host)
                presentationRoot = host
            }
        }.apply { setOnDismissListener { presentation = null; presentationRoot = null }; show() }
    }

    override fun onResume() { super.onResume(); (testView as? CourseGLView)?.onResume() }
    override fun onPause() { (testView as? CourseGLView)?.onPause(); super.onPause() }
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); presentation?.dismiss(); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (showingTest) showControls() else @Suppress("DEPRECATION") super.onBackPressed() }
}
