package com.skigatehud.app.glasses

import android.app.Activity
import android.app.Presentation
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.skigatehud.app.R
import com.skigatehud.app.ui.Style
import com.skigatehud.core.glasses.SeeThroughSpec
import java.util.Locale

/**
 * See-through display test for the plain-Android path (the one Live Run uses).
 *
 * * If Android offers the glasses as a separate presentation display, the poles go there and
 *   this screen (Beam Pro) shows the controls and the pixel self-check.
 * * Otherwise (mirror mode) this screen itself becomes the test frame: full-screen black with the
 *   two poles. Tap = distance, long-press = which poles, Back = leave.
 *
 * Stationary test only. See docs/SEE_THROUGH_TEST.md for the checklist to run on the glasses.
 */
class SeeThroughTestActivity : Activity() {
    lateinit var poles: PoleTestView; private set
    var presentation: Presentation? = null; private set
    lateinit var report: TextView; private set
    private var lastCheck: SeeThroughSpec.PixelCheck? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        poles = PoleTestView(this)
        report = Style.text(this, "", 14f, Style.DIM).apply { id = R.id.seeThroughReport }
        val display = getSystemService(DisplayManager::class.java)
            ?.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)?.firstOrNull()
        if (display != null) showOnPresentation(display) else showMirrored()
    }

    private fun showOnPresentation(display: Display) {
        presentation = Presentation(this, display).apply {
            setContentView(poles)
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            setOnDismissListener { presentation = null }
            show()
        }
        Log.i(TAG, "see-through test on presentation display ${display.name} ${display.mode.physicalWidth}x${display.mode.physicalHeight}")
        val pad = Style.dp(this, 18)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad)
            addView(Style.text(context, "See-through test · on ${display.name}", 22f, Style.TEXT, Style.CONDENSED))
            addView(Style.text(context, getString(R.string.see_through_explain), 14f, Style.DIM))
            addView(Style.hbox(context).apply {
                addView(Style.button(context, "Closer", null, Style.Kind.SECONDARY, 56) { change(-1, false) }.apply { id = R.id.btnPoleCloser }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(Style.button(context, "Farther", null, Style.Kind.SECONDARY, 56) { change(1, false) }.apply { id = R.id.btnPoleFarther }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(context, 8) })
                addView(Style.button(context, "Which poles", null, Style.Kind.SECONDARY, 56) { change(0, true) }.apply { id = R.id.btnPoleWhich }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(context, 8) })
                addView(Style.button(context, "Close", null, Style.Kind.QUIET, 56) { finish() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(context, 8) })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(this@SeeThroughTestActivity, 12) })
            addView(report, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(this@SeeThroughTestActivity, 12) })
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(Style.BG); addView(col) })
        poles.post { updateReport() }
    }

    private fun showMirrored() {
        setContentView(poles, ViewGroup.LayoutParams(-1, -1))
        hideSystemBars()
        poles.hint = "Tap: distance · long-press: which poles · Back: leave · this line disappears"
        poles.setOnClickListener { change(1, false, wrap = true) }
        poles.setOnLongClickListener { change(0, true); true }
        poles.postDelayed({ poles.hint = null }, 5000)
        poles.post { updateReport() }
        Log.i(TAG, "see-through test full-screen (no presentation display: mirror mode)")
    }

    /** [step] moves the distance; [which] cycles the visible poles. */
    fun change(step: Int, which: Boolean, wrap: Boolean = false) {
        if (which) poles.visible = poles.visible.next()
        if (step != 0) {
            val n = SeeThroughSpec.DISTANCES_M.size
            poles.distanceIndex = if (wrap) (poles.distanceIndex + step + n) % n else poles.distanceIndex + step
        }
        updateReport()
    }

    fun updateReport(): SeeThroughSpec.PixelCheck {
        val w = poles.width; val h = poles.height
        val check = poles.pixelCheck()
        lastCheck = check
        val d = poles.distanceM
        val ppd = SeeThroughSpec.pixelsPerDegree(w, h)
        val text = String.format(Locale.US,
            "Poles: Ø27 mm × 1.80 m, 1 m apart, %.0f m ahead (%s). Each ≈ %.2f° ≈ %.0f px wide, %.0f px tall on this %d × %d frame " +
                "(assumes the frame fills the Air 2's published 46° view).\n" +
                "Pixel self-check: %s, %.2f %% of pixels are pure black (0,0,0)%s.\n" +
                "Limits of this path: same image to both eyes, fixed to your view (no head tracking), not anchored to anything real. " +
                "For true stereo with 3DoF head tracking use the Unity + XREAL test scene.",
            d, poles.visible.label, SeeThroughSpec.angularSizeDeg(SeeThroughSpec.POLE_DIAMETER_M, d),
            SeeThroughSpec.angularSizeDeg(SeeThroughSpec.POLE_DIAMETER_M, d) * ppd,
            SeeThroughSpec.angularSizeDeg(SeeThroughSpec.POLE_HEIGHT_M, d) * ppd, w, h,
            if (check.passed) "PASS" else "FAIL", check.blackShare * 100,
            if (check.passed) ", everything else is the poles" else ", ${check.nonBlackOutsidePoles} non-black pixel(s) outside the poles")
        report.text = text
        Log.i(TAG, "see-through check: " + text.replace('\n', ' '))
        return check
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
    }

    override fun onDestroy() {
        presentation?.dismiss(); presentation = null
        super.onDestroy()
    }

    companion object { const val TAG = "SkiGateHud" }
}
