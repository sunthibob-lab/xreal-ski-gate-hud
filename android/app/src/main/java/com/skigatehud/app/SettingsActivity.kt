package com.skigatehud.app

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.skigatehud.app.ui.SectionActivity
import com.skigatehud.app.ui.Style
import java.util.Locale

/** Settings: glasses output options, glasses tools, and what the app can and cannot do. */
class SettingsActivity : SectionActivity() {
    override val section = Section.SETTINGS

    private lateinit var stereoChip: TextView
    private lateinit var beepChip: TextView
    private lateinit var eyeValue: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ctx = this
        fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, top) }
        fun chip(onClick: () -> Unit) = Style.text(ctx, "", 15f, Style.TEXT, Style.MEDIUM).apply {
            gravity = Gravity.CENTER; val p = Style.dp(ctx, 12); setPadding(p, p, p, p); isClickable = true; setOnClickListener { onClick() }
        }
        fun section(title: String, vararg views: View) = Style.card(ctx, 16).apply {
            addView(Style.text(ctx, title, 18f, Style.TEXT, Style.CONDENSED))
            views.forEach { addView(it, lp(8)) }
        }
        stereoChip = chip { AppPrefs.setSideBySide(ctx, !AppPrefs.sideBySide); render() }.apply { id = R.id.settingsStereo }
        beepChip = chip { AppPrefs.setBeep(ctx, !AppPrefs.beep); render() }.apply { id = R.id.settingsBeep }
        eyeValue = Style.text(this, "", 20f, Style.TEXT, Style.CONDENSED).apply { gravity = Gravity.CENTER }
        val eyeRow = Style.hbox(this).apply {
            addView(Style.button(ctx, "−", null, Style.Kind.SECONDARY, 50) { AppPrefs.setEyeHeight(ctx, AppPrefs.eyeHeightM - 0.1); render() }, LinearLayout.LayoutParams(Style.dp(ctx, 60), -2))
            addView(eyeValue, LinearLayout.LayoutParams(0, -2, 1f))
            addView(Style.button(ctx, "+", null, Style.Kind.SECONDARY, 50) { AppPrefs.setEyeHeight(ctx, AppPrefs.eyeHeightM + 0.1); render() }, LinearLayout.LayoutParams(Style.dp(ctx, 60), -2))
        }
        fun tool(label: String, id: Int = View.NO_ID, onClick: () -> Unit) =
            Style.button(this, label, null, Style.Kind.QUIET, 50) { onClick() }.apply { this.id = id; textSize = 15f }
        val left = Style.vbox(this).apply {
            addView(section("Treadmill", beepChip,
                Style.text(ctx, "A beep on the count-in, and a pole clack as each virtual gate is hit (5 m ahead of you, on the gate\u2019s side). Every gate plays the same simulated hit, with a flash and the pole knocking back; nothing is measured or detected.", 13f, Style.DIM)))
            addView(section("Glasses output", stereoChip,
                Style.text(ctx, "Side-by-side only helps if the glasses are switched to their 3D (SBS) display mode; untested on hardware.", 13f, Style.DIM),
                Style.caption(ctx, "Eye height (calibration pattern)"), eyeRow,
                Style.text(ctx, "Calibration: " + AppPrefs.calibration.describe(), 13f, Style.DIM)), lp(12))
        }
        val right = Style.vbox(this).apply {
            addView(section("Glasses tools (belt stopped)",
                tool("See-through test", R.id.btnSettingsSeeThrough) { startActivity(Intent(ctx, com.skigatehud.app.glasses.SeeThroughTestActivity::class.java)) },
                tool("Transparency test", R.id.btnSettingsTransparency) { startActivity(Intent(ctx, com.skigatehud.app.glasses.TransparencyTestActivity::class.java)) },
                tool("Glasses calibration", R.id.btnSettingsCalibrate) { go(Section.AR_CALIBRATE) },
                tool("Glasses diagnostics", R.id.btnSettingsDiagnostics) { go(Section.AR_DIAGNOSTICS) }))
            addView(section("Limits", Style.text(ctx, getString(R.string.treadmill_limits), 13f, Style.YELLOW)), lp(12))
        }
        val content = Style.vbox(this).apply {
            val p = Style.dp(ctx, 20); setPadding(p, Style.dp(ctx, 16), p, p)
            addView(Style.title(ctx, "Settings"))
            addView(Style.text(ctx, "Treadmill, glasses output and tools", 15f, Style.DIM).apply { setPadding(0, Style.dp(ctx, 4), 0, 0) })
            addView(Style.hbox(ctx).apply {
                gravity = Gravity.TOP
                addView(left, LinearLayout.LayoutParams(0, -2, 1f))
                addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 14) })
            }, lp(14))
        }
        setSectionContent(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(content) })
        render()
    }

    private fun render() {
        fun on(chip: TextView, value: Boolean, label: String) {
            chip.text = "$label: " + if (value) "on" else "off"
            chip.background = Style.rounded(if (value) Style.alpha(Style.BLUE, 60) else Style.SURFACE2, 14f, this, if (value) Style.BLUE else null)
        }
        on(stereoChip, AppPrefs.sideBySide, "Side-by-side 3D")
        on(beepChip, AppPrefs.beep, "Gate sounds")
        eyeValue.text = String.format(Locale.US, "%.1f m", AppPrefs.eyeHeightM)
    }
}
