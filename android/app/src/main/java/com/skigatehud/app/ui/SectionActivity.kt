package com.skigatehud.app.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.skigatehud.app.R
import com.skigatehud.app.TreadmillActivity
import com.skigatehud.app.Ui

/**
 * The main sections share one frame: the section's content above a compact bottom navigation
 * bar. The treadmill screen is home and stays underneath so Back returns there. Full-screen views
 * hide the bar with [setChromeVisible].
 */
abstract class SectionActivity : Activity() {

    enum class Section(val label: String, val icon: Int, val navId: Int, val cls: Class<out Activity>, val inRail: Boolean = true) {
        /** Home: treadmill gates. */
        HOME("Treadmill", R.drawable.ic_nav_live, R.id.navHome, TreadmillActivity::class.java),
        /** Training log and focus profiles. */
        INDOOR("Training log", R.drawable.ic_nav_history, R.id.navIndoor, com.skigatehud.app.indoor.AlpineFactoryActivity::class.java),
        /** Glasses tools: diagnostics, with calibration and the see-through tests opened from it. */
        AR_DIAGNOSTICS("Glasses", R.drawable.ic_glasses, R.id.navArDiagnostics, com.skigatehud.app.glasses.ArDiagnosticsActivity::class.java),
        SETTINGS("Settings", R.drawable.ic_nav_settings, R.id.navSettings, com.skigatehud.app.SettingsActivity::class.java),
        AR_CALIBRATE("Glasses\nCalibration", R.drawable.ic_glasses, R.id.navArCalibrate, com.skigatehud.app.glasses.ArCalibrationActivity::class.java, inRail = false),
    }

    /** The rail tab highlighted for this screen (calibration belongs to Glasses). */
    private val railSection get() = when (section) { Section.AR_CALIBRATE -> Section.AR_DIAGNOSTICS; else -> section }

    abstract val section: Section

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        com.skigatehud.app.AppPrefs.load(this)
    }

    private var navBar: View? = null

    /** Puts [content] above the bottom navigation bar. */
    protected fun setSectionContent(content: View) {
        val bar = bottomBar()
        navBar = bar
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Style.BG)
            addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(bar, LinearLayout.LayoutParams(-1, Style.dp(context, NAV_HEIGHT_DP)))
        }
        setContentView(root)
        content.alpha = 0f
        content.animate().alpha(1f).setDuration(160).start()
    }

    /** Shows or hides the navigation bar (hidden for full-screen glasses output). */
    fun setChromeVisible(visible: Boolean) { navBar?.visibility = if (visible) View.VISIBLE else View.GONE }

    private fun bottomBar(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = Style.gradient(Style.CHROME, Color.parseColor("#060C18"), 0f, context)
        val p = Style.dp(context, 6); setPadding(p, Style.dp(context, 4), p, Style.dp(context, 4))
        for (s in Section.values().filter { it.inRail }) addView(navItem(s), LinearLayout.LayoutParams(0, -1, 1f))
    }

    private fun navItem(s: Section): View {
        val selected = s == railSection
        val icon = ImageView(this).apply {
            setImageResource(s.icon); setColorFilter(if (selected) Color.WHITE else Style.DIM)
            val p = Style.dp(context, 3); setPadding(p, p, p, p)
            background = if (selected) Style.rounded(Style.BLUE, 12f, context) else null
        }
        val label = TextView(this).apply {
            text = s.label; textSize = 12f; setTextColor(if (selected) Style.TEXT else Style.DIM)
            typeface = if (selected) Style.CONDENSED else Style.MEDIUM
            gravity = Gravity.CENTER; includeFontPadding = false; maxLines = 1
            setPadding(0, Style.dp(context, 3), 0, 0)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            addView(icon, LinearLayout.LayoutParams(Style.dp(context, 44), Style.dp(context, 28)))
            addView(label)
        }
        return FrameLayout(this).apply {
            id = s.navId
            contentDescription = s.label
            isClickable = true; isFocusable = true
            foreground = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Color.argb(50, 255, 255, 255)), null, Style.rounded(Color.WHITE, 14f, context))
            addView(column, FrameLayout.LayoutParams(-1, -1))
            setOnClickListener { if (s != section) beforeLeave { go(s) } }
        }
    }

    override fun onResume() {
        super.onResume()
        Ui.hideSystemBars(this)
    }

    /** Called before leaving through the rail; a screen with unsaved work (or a running set) can ask first. */
    open fun beforeLeave(proceed: () -> Unit) = proceed()

    /** Opens another section. */
    fun go(target: Section, extras: Intent.() -> Unit = {}) {
        if (target == section) return
        val i = Intent(this, target.cls).apply {
            flags = if (target == Section.HOME) Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                else Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            extras()
        }
        startActivity(i)
        @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        if (section != Section.HOME) finish()
    }

    companion object {
        /** Compact so the landscape Beam Pro (≈ 400 dp tall) keeps most of the screen for content. */
        const val NAV_HEIGHT_DP = 60
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }
}
