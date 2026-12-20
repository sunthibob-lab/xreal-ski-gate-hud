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
import com.skigatehud.app.CourseSetupActivity
import com.skigatehud.app.DashboardActivity
import com.skigatehud.app.HomeActivity
import com.skigatehud.app.R
import com.skigatehud.app.RunsActivity
import com.skigatehud.app.Ui
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.core.gps.RecordingState

/**
 * The main sections share one frame: the section's content above a compact bottom navigation
 * bar (icons with short labels, so nothing needs explaining). Moving between sections fades;
 * Home always stays underneath so Back returns there. Full-screen views (AR mirror mode)
 * hide the bar with [setChromeVisible].
 */
abstract class SectionActivity : Activity() {

    /**
     * The six main tabs ([inRail]) plus two screens opened from Home: Live Run (recording) and
     * the older Gate Editor. Neither was removed; they just no longer take a tab.
     */
    enum class Section(val label: String, val icon: Int, val navId: Int, val cls: Class<out Activity>, val inRail: Boolean = true) {
        HOME("Home", R.drawable.ic_nav_home, R.id.navHome, HomeActivity::class.java),
        MOUNTAIN("Mountain", R.drawable.ic_nav_map, R.id.navMountain, com.skigatehud.app.map.MountainActivity::class.java),
        /** The Course Creator. */
        MAP("Courses", R.drawable.ic_nav_creator, R.id.navMap, com.skigatehud.app.map.HillMapActivity::class.java),
        AR("AR Preview", R.drawable.ic_glasses, R.id.navAr, com.skigatehud.app.glasses.ArPreviewActivity::class.java),
        HISTORY("Run History", R.drawable.ic_nav_history, R.id.navHistory, RunsActivity::class.java),
        SETTINGS("Settings", R.drawable.ic_nav_settings, R.id.navSettings, com.skigatehud.app.SettingsActivity::class.java),
        LIVE("Live Run", R.drawable.ic_nav_live, R.id.navLive, DashboardActivity::class.java, inRail = false),
        COURSE("Gate\nEditor", R.drawable.ic_nav_course, R.id.navCourse, CourseSetupActivity::class.java, inRail = false),
        AR_CALIBRATE("AR\nCalibration", R.drawable.ic_glasses, R.id.navArCalibrate, com.skigatehud.app.glasses.ArCalibrationActivity::class.java, inRail = false),
        AR_DIAGNOSTICS("AR\nDiagnostics", R.drawable.ic_glasses, R.id.navArDiagnostics, com.skigatehud.app.glasses.ArDiagnosticsActivity::class.java, inRail = false),
        /** Alpine Factory indoor training (opened from Home; used before or after a session only). */
        INDOOR("Alpine Factory", R.drawable.ic_target, R.id.navIndoor, com.skigatehud.app.indoor.AlpineFactoryActivity::class.java, inRail = false),
    }

    /** The rail tab highlighted for this screen (AR calibration and diagnostics belong to AR Preview). */
    private val railSection get() = when (section) { Section.AR_CALIBRATE, Section.AR_DIAGNOSTICS -> Section.AR; Section.INDOOR -> Section.HOME; else -> section }

    abstract val section: Section

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        com.skigatehud.app.AppPrefs.load(this)
    }

    private val recDots = HashMap<Section, View>()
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
        val dot = View(this).apply {
            background = Style.rounded(Style.RED, 6f, context); visibility = View.GONE
        }
        recDots[s] = dot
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
            addView(dot, FrameLayout.LayoutParams(Style.dp(context, 9), Style.dp(context, 9), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = Style.dp(context, 2); marginStart = Style.dp(context, 22)
            })
            setOnClickListener { if (s != section) beforeLeave { go(s) } }
        }
    }

    override fun onResume() {
        super.onResume()
        Ui.hideSystemBars(this)
        refreshRail()
    }

    /** Home (where Live Run is opened) carries a red dot while a run is being recorded. */
    protected fun refreshRail() {
        val st = LocationHub.recorder.state
        recDots[Section.HOME]?.visibility = if (st == RecordingState.RECORDING || st == RecordingState.PAUSED) View.VISIBLE else View.GONE
    }

    /** Called before leaving through the rail; a screen with unsaved work can ask first. */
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
