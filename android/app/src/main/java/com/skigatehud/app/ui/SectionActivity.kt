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
 * The four main sections share one frame: a navigation rail on the left (large icons with
 * words, so nothing needs explaining) and the section's content on the right.
 * Moving between sections fades; Home always stays underneath so Back returns there.
 */
abstract class SectionActivity : Activity() {

    enum class Section(val label: String, val icon: Int, val navId: Int, val cls: Class<out Activity>) {
        HOME("Home", R.drawable.ic_nav_home, R.id.navHome, HomeActivity::class.java),
        MAP("Hill Map", R.drawable.ic_nav_map, R.id.navMap, com.skigatehud.app.map.HillMapActivity::class.java),
        COURSE("Gate\nEditor", R.drawable.ic_nav_course, R.id.navCourse, CourseSetupActivity::class.java),
        LIVE("Live Run", R.drawable.ic_nav_live, R.id.navLive, DashboardActivity::class.java),
        HISTORY("Run\nHistory", R.drawable.ic_nav_history, R.id.navHistory, RunsActivity::class.java),
    }

    abstract val section: Section

    private val recDots = HashMap<Section, View>()

    /** Puts [content] next to the navigation rail. */
    protected fun setSectionContent(content: View) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Style.BG)
            addView(rail(), LinearLayout.LayoutParams(Style.dp(context, 92), -1))
            addView(content, LinearLayout.LayoutParams(0, -1, 1f))
        }
        setContentView(root)
        content.alpha = 0f
        content.animate().alpha(1f).setDuration(180).start()
    }

    private fun rail(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundColor(Color.parseColor("#090B0D"))
        val p = Style.dp(context, 8); setPadding(p, Style.dp(context, 12), p, p)
        for (s in Section.values()) {
            addView(railItem(s), LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = Style.dp(context, 6) })
        }
    }

    private fun railItem(s: Section): View {
        val selected = s == section
        val color = if (selected) Style.TEXT else Style.DIM
        val icon = ImageView(this).apply {
            setImageResource(s.icon); setColorFilter(if (selected) Style.GREEN else Style.DIM)
        }
        val label = TextView(this).apply {
            text = s.label; textSize = 12f; setTextColor(color); typeface = Style.CONDENSED
            gravity = Gravity.CENTER; includeFontPadding = false; setPadding(0, Style.dp(context, 4), 0, 0)
        }
        val dot = View(this).apply {
            background = Style.rounded(Style.RED, 6f, context); visibility = View.GONE
        }
        recDots[s] = dot
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            addView(icon, LinearLayout.LayoutParams(Style.dp(context, 28), Style.dp(context, 28)))
            addView(label)
        }
        return FrameLayout(this).apply {
            id = s.navId
            contentDescription = s.label.replace('\n', ' ')
            isClickable = true; isFocusable = true
            background = if (selected) Style.rounded(Style.SURFACE2, 14f, context, Style.STROKE) else null
            foreground = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Color.argb(60, 255, 255, 255)), null, Style.rounded(Color.WHITE, 14f, context))
            addView(column, FrameLayout.LayoutParams(-1, -1))
            addView(dot, FrameLayout.LayoutParams(Style.dp(context, 10), Style.dp(context, 10), Gravity.TOP or Gravity.END).apply {
                topMargin = Style.dp(context, 8); marginEnd = Style.dp(context, 12)
            })
            setOnClickListener { if (s != section) beforeLeave { go(s) } }
        }
    }

    override fun onResume() {
        super.onResume()
        Ui.hideSystemBars(this)
        refreshRail()
    }

    /** The Live Run item carries a red dot while a run is being recorded. */
    protected fun refreshRail() {
        val st = LocationHub.recorder.state
        recDots[Section.LIVE]?.visibility = if (st == RecordingState.RECORDING || st == RecordingState.PAUSED) View.VISIBLE else View.GONE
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

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }
}
