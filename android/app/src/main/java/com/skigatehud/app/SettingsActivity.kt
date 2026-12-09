package com.skigatehud.app

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.skigatehud.app.map.SkiMapRepository
import com.skigatehud.app.terrain.TerrainRepository
import com.skigatehud.app.ui.SectionActivity
import com.skigatehud.app.ui.Style
import com.skigatehud.core.geo.BuckHill
import java.util.Locale

/** Settings tab: terrain source, map data, AR preview options, other tools, data sources and limits. */
class SettingsActivity : SectionActivity() {
    override val section = Section.SETTINGS

    private val lidarChips = HashMap<BuckHill.Lidar, TextView>()
    private lateinit var stereoChip: TextView
    private lateinit var eyeValue: TextView
    private lateinit var runsText: TextView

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
        val lidarRow = Style.hbox(this).apply {
            id = R.id.settingsLidar
            background = Style.rounded(Style.SURFACE2, 14f, ctx)
            val p3 = Style.dp(ctx, 3); setPadding(p3, p3, p3, p3)
            BuckHill.Lidar.values().forEach { l ->
                val c = chip { AppPrefs.setLidar(ctx, l); render() }.apply { text = l.label }
                lidarChips[l] = c; addView(c, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }
        stereoChip = chip { AppPrefs.setSideBySide(ctx, !AppPrefs.sideBySide); render() }.apply { id = R.id.settingsStereo }
        eyeValue = Style.text(this, "", 20f, Style.TEXT, Style.CONDENSED).apply { gravity = Gravity.CENTER }
        val eyeRow = Style.hbox(this).apply {
            addView(Style.button(ctx, "−", null, Style.Kind.SECONDARY, 50) { AppPrefs.setEyeHeight(ctx, AppPrefs.eyeHeightM - 0.1); render() }, LinearLayout.LayoutParams(Style.dp(ctx, 60), -2))
            addView(eyeValue, LinearLayout.LayoutParams(0, -2, 1f))
            addView(Style.button(ctx, "+", null, Style.Kind.SECONDARY, 50) { AppPrefs.setEyeHeight(ctx, AppPrefs.eyeHeightM + 0.1); render() }, LinearLayout.LayoutParams(Style.dp(ctx, 60), -2))
        }
        runsText = Style.text(this, "", 14f, Style.DIM)
        fun tool(label: String, id: Int = View.NO_ID, onClick: () -> Unit) =
            Style.button(this, label, null, Style.Kind.QUIET, 50) { onClick() }.apply { this.id = id; textSize = 15f }
        val left = Style.vbox(this).apply {
            addView(section("Buck Hill terrain (lidar)", lidarRow, Style.text(ctx, getString(R.string.settings_lidar_explain), 13f, Style.DIM)))
            addView(section("Runs and lifts (OpenStreetMap)", runsText,
                Style.button(ctx, "Download / update runs", null, Style.Kind.SECONDARY, 50) { SkiMapRepository.download(ctx) { render() }; render() }), lp(12))
            addView(section("AR preview", stereoChip,
                Style.text(ctx, "Side-by-side only helps if the glasses are switched to their 3D (SBS) display mode; untested on hardware.", 13f, Style.DIM),
                Style.caption(ctx, "Eye height above the snow"), eyeRow,
                Style.text(ctx, "Calibration: " + com.skigatehud.app.AppPrefs.calibration.describe(), 13f, Style.DIM),
                tool("AR calibration (stationary)", R.id.btnSettingsCalibrate) { go(Section.AR_CALIBRATE) },
                tool("AR diagnostics", R.id.btnSettingsDiagnostics) { go(Section.AR_DIAGNOSTICS) },
                tool("Glasses transparency test", R.id.btnSettingsTransparency) { startActivity(Intent(ctx, com.skigatehud.app.glasses.TransparencyTestActivity::class.java)) }), lp(12))
        }
        val right = Style.vbox(this).apply {
            addView(section("Other screens",
                tool("Live Run (record a run)", R.id.btnOpenLive) { go(Section.LIVE) },
                tool("Gate Editor (older editor)") { go(Section.COURSE) },
                tool("Glasses see-through test") { startActivity(Intent(ctx, com.skigatehud.app.glasses.SeeThroughTestActivity::class.java)) }))
            addView(section("Data sources", Style.text(ctx, "${BuckHill.Lidar.USGS_2022.sourceShort}\n${BuckHill.Lidar.DNR_2011.sourceShort}\nRuns & lifts © OpenStreetMap contributors (ODbL)", 13f, Style.DIM),
                tool("Show full credits") { com.skigatehud.app.terrain.TerrainState.showSources(ctx) }), lp(12))
            addView(section("Limits", Style.text(ctx, getString(R.string.map_disclaimer) + "\n\n" + getString(R.string.ar_safety), 13f, Style.YELLOW)), lp(12))
        }
        val content = Style.vbox(this).apply {
            val p = Style.dp(ctx, 20); setPadding(p, Style.dp(ctx, 16), p, p)
            addView(Style.title(ctx, "Settings"))
            addView(Style.text(ctx, "Terrain, map data, AR preview and tools", 15f, Style.DIM).apply { setPadding(0, Style.dp(ctx, 4), 0, 0) })
            addView(Style.hbox(ctx).apply {
                gravity = Gravity.TOP
                addView(left, LinearLayout.LayoutParams(0, -2, 1f))
                addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 14) })
            }, lp(14))
        }
        setSectionContent(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(content) })
        SkiMapRepository.loadCached(this) { render() }
        render()
    }

    private fun render() {
        for ((l, c) in lidarChips) {
            val on = TerrainRepository.buckHillLidar == l
            c.background = if (on) Style.rounded(Style.BLUE, 11f, this) else null
            c.setTextColor(if (on) android.graphics.Color.WHITE else Style.DIM)
        }
        stereoChip.text = if (AppPrefs.sideBySide) "Side-by-side 3D: on" else "Side-by-side 3D: off"
        stereoChip.background = Style.rounded(if (AppPrefs.sideBySide) Style.alpha(Style.BLUE, 60) else Style.SURFACE2, 14f, this, if (AppPrefs.sideBySide) Style.BLUE else null)
        eyeValue.text = String.format(Locale.US, "%.1f m", AppPrefs.eyeHeightM)
        val s = SkiMapRepository.state
        runsText.text = when {
            s.loading -> "Downloading…"
            s.map.isEmpty -> "Not downloaded yet" + (s.error?.let { " (last try: $it)" } ?: "") + ". Needs internet once; tries overpass-api.de, then two mirrors."
            else -> "${s.map.runs.size} runs, ${s.map.lifts.size} lifts · ${s.source}" + (s.error?.let { "\nLast update failed: $it" } ?: "")
        }
    }
}
