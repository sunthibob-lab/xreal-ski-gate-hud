package com.skigatehud.app

import android.app.AlertDialog
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.skigatehud.app.gps.GpsUi
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.RecordingService
import com.skigatehud.app.gps.RunIndex
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.ui.SectionActivity
import com.skigatehud.app.ui.Style
import com.skigatehud.app.ui.Tile
import com.skigatehud.app.ui.Expandable
import com.skigatehud.app.ui.iconButton
import com.skigatehud.app.ui.pill
import com.skigatehud.app.ui.stat
import com.skigatehud.core.HudFormat
import android.graphics.Color
import android.view.View
import com.skigatehud.core.geo.CourseProgress
import com.skigatehud.core.geo.CourseSummary
import com.skigatehud.core.geo.Geo
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.gps.RecordingState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Home: "Ready for the mountain?" — the selected mountain and course with the two main actions
 * (Create Course, View Mountain), a summary of the recorded runs with recent activity, GPS and
 * location status, and the older tools one tap away under "More tools".
 */
class HomeActivity : SectionActivity(), LocationHub.Listener {
    override val section = Section.HOME

    private lateinit var hill: TextView
    private lateinit var gpsTile: Tile
    private lateinit var locTile: Tile
    private lateinit var courseTile: Tile
    private lateinit var runsTile: Tile
    private lateinit var quick: android.widget.Button
    private var course: GeoCourse? = null
    private var courses: List<GeoCourse> = emptyList()
    private var pendingQuickStart = false

    private lateinit var runsCard: LinearLayout
    private lateinit var recentList: LinearLayout
    private var overview: RunIndex.Overview? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ctx = this
        val pad = Style.dp(this, 20)

        // ---- header: greeting, date, settings shortcut ----
        val dateText = Style.text(this, SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date()), 15f, Style.DIM)
        val header = Style.hbox(this).apply {
            addView(Style.vbox(ctx).apply {
                addView(Style.text(ctx, "Ready for the mountain?", 28f, Style.TEXT, Style.CONDENSED))
                addView(dateText.apply { setPadding(0, Style.dp(ctx, 4), 0, 0) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(Style.iconButton(ctx, R.drawable.ic_nav_settings, "Settings") { go(Section.SETTINGS) }.apply { id = R.id.btnHomeSettings })
        }

        // ---- selected mountain (hero card) ----
        hill = Style.text(this, "", 24f, Style.TEXT, Style.CONDENSED).apply {
            id = R.id.homeHill
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { editHill() }
        }
        courseTile = Tile(this, "Selected course", 20f, R.id.homeCourse)
        courseTile.view.apply { background = null; setPadding(0, 0, 0, 0) }
        courseTile.view.setOnClickListener { go(Section.MAP) }
        val create = Style.button(this, "Create Course", R.drawable.ic_add, Style.Kind.PRIMARY, 64) { go(Section.MAP) }.apply { id = R.id.btnHillMap; maxLines = 1; setPadding(Style.dp(ctx, 12), 0, Style.dp(ctx, 12), 0) }
        val mountain = Style.button(this, "View Mountain", R.drawable.ic_nav_map, Style.Kind.SECONDARY, 64) { go(Section.MOUNTAIN) }.apply { id = R.id.btnViewMountain; maxLines = 1; setPadding(Style.dp(ctx, 12), 0, Style.dp(ctx, 12), 0) }
        val hero = Style.heroCard(this).apply {
            addView(Style.hbox(ctx).apply {
                addView(Style.caption(ctx, "Selected mountain", Style.alpha(Style.TEXT, 200)), LinearLayout.LayoutParams(0, -2, 1f))
                addView(Style.text(ctx, "Edit", 14f, Style.ACCENT, Style.MEDIUM).apply {
                    val p = Style.dp(ctx, 6); setPadding(p, p, p, p); setOnClickListener { editHill() }
                })
            })
            addView(hill, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 2) })
            addView(View(ctx).apply { setBackgroundColor(Style.alpha(Color.WHITE, 26)) },
                LinearLayout.LayoutParams(-1, Style.dp(ctx, 1)).apply { topMargin = Style.dp(ctx, 12); bottomMargin = Style.dp(ctx, 12) })
            addView(courseTile.view)
            addView(Style.hbox(ctx).apply {
                addView(create, LinearLayout.LayoutParams(0, -2, 1f))
                addView(mountain, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 10) })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 14) })
        }

        // ---- your runs: summary from the recorded runs + recent activity ----
        runsTile = Tile(this, "Runs recorded", 30f, R.id.homeRuns)
        runsTile.view.apply { background = null; setPadding(0, 0, 0, 0) }
        runsTile.view.setOnClickListener { go(Section.HISTORY) }
        runsCard = Style.hbox(this)
        recentList = Style.vbox(this)
        val runs = Style.card(this, 16).apply {
            addView(Style.sectionHeader(ctx, "Your runs", "History ›") { go(Section.HISTORY) })
            addView(runsTile.view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 6) })
            addView(runsCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 10) })
            addView(Style.caption(ctx, "Recent activity"), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 14) })
            addView(recentList, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 4) })
        }

        val top = Style.hbox(this).apply {
            gravity = Gravity.TOP
            addView(hero, LinearLayout.LayoutParams(0, -2, 1.1f))
            addView(runs, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 14) })
        }

        // ---- status + more actions ----
        gpsTile = Tile(this, "GPS", 22f, R.id.homeGps)
        locTile = Tile(this, "Location", 22f, R.id.homeLocation)
        for (t in listOf(gpsTile, locTile, courseTile)) { t.value.maxLines = 1; t.value.ellipsize = TextUtils.TruncateAt.END; t.note.maxLines = 2 }
        gpsTile.view.setOnClickListener { GpsUi.showDialog(this) }
        quick = Style.button(this, "Record a run", R.drawable.ic_play, Style.Kind.SECONDARY, 64) { quickStart() }.apply { id = R.id.btnQuickStart }
        val ar = Style.button(this, "AR Preview", R.drawable.ic_glasses, Style.Kind.SECONDARY, 64) { go(Section.AR) }
        val status = Style.hbox(this).apply {
            gravity = Gravity.TOP
            addView(gpsTile.view, LinearLayout.LayoutParams(0, -1, 1f))
            addView(locTile.view, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = Style.dp(ctx, 10) })
            addView(Style.vbox(ctx).apply {
                addView(quick, LinearLayout.LayoutParams(-1, 0, 1f))
                addView(ar, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = Style.dp(ctx, 8) })
            }, LinearLayout.LayoutParams(0, -1, 0.9f).apply { marginStart = Style.dp(ctx, 10) })
        }

        fun tool(label: String, id: Int, onClick: () -> Unit) = Style.button(this, label, null, Style.Kind.QUIET, 52) { onClick() }.apply {
            this.id = id; textSize = 15f
        }
        val more = Expandable(this, "More tools", "Gate Editor · 3D course view · camera planner · device check · see-through test · indoor demo", headerId = R.id.homeMoreTools)
        val items = listOf(
            tool("Gate Editor", R.id.btnCourseSetup) { go(Section.COURSE) },
            tool("3D course view", R.id.btnCourseView) { startActivity(Intent(ctx, CourseViewActivity::class.java)) },
            tool("Camera planner", R.id.btnCamera) { startActivity(Intent(ctx, com.skigatehud.app.cam.CameraPlanActivity::class.java)) },
            tool("Device check", R.id.btnDeviceCheck) { showDeviceCheck() },
            tool("Glasses see-through test", R.id.btnSeeThroughTest) { startActivity(Intent(ctx, com.skigatehud.app.glasses.SeeThroughTestActivity::class.java)) },
            // Last and labelled: a fully simulated slalom, not the ski hill.
            tool("Indoor demo (simulated)", R.id.btnSimulation) { startActivity(Intent(ctx, MainActivity::class.java)) },
        )
        items.chunked(3).forEachIndexed { r, row ->
            more.body.addView(Style.hbox(ctx).apply {
                row.forEachIndexed { i, b -> addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = Style.dp(ctx, 8) }) }
            }, LinearLayout.LayoutParams(-1, -2).apply { if (r > 0) topMargin = Style.dp(ctx, 8) })
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(pad, Style.dp(ctx, 16), pad, Style.dp(ctx, 16))
            addView(header)
            addView(top, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 16) })
            addView(alpineFactoryCard(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 14) })
            addView(Style.sectionHeader(ctx, "Status"), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 18) })
            addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 8) })
            addView(more.view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 14) })
            addView(Style.text(ctx, getString(R.string.v3_footer), 13f, Style.YELLOW).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 14) })
        }
        setSectionContent(ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(content) })
        if (!safetyShown) showSafety()
    }

    /** Entry to the indoor training mode: a red/blue banner, used before or after a session only. */
    private fun alpineFactoryCard(): View {
        val ctx = this
        return com.skigatehud.app.indoor.IndoorUi.accentCard(this, Style.GATE_RED, 16).apply {
            id = R.id.btnAlpineFactory
            isClickable = true; contentDescription = "Alpine Factory Training"
            setOnClickListener { go(Section.INDOOR) }
            addView(Style.hbox(ctx).apply {
                addView(Style.vbox(ctx).apply {
                    addView(com.skigatehud.app.indoor.IndoorUi.brandMark(ctx))
                    addView(Style.text(ctx, "ALPINE FACTORY TRAINING", 24f, Style.TEXT, Style.CONDENSED).apply { letterSpacing = 0.03f },
                        LinearLayout.LayoutParams(-2, -2).apply { topMargin = Style.dp(ctx, 4) })
                    addView(Style.text(ctx, "Indoor ski-slope training log, focus profiles and virtual courses · before or after your session, never on the slope", 14f, Style.DIM),
                        LinearLayout.LayoutParams(-2, -2).apply { topMargin = Style.dp(ctx, 2) })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(Style.text(ctx, "Open ›", 17f, Style.ACCENT, Style.CONDENSED), LinearLayout.LayoutParams(-2, -2).apply { marginStart = Style.dp(ctx, 12) })
            })
        }
    }

    /** Summary numbers and the latest runs; real recordings only for the totals and bests. */
    private fun renderRuns() {
        val o = overview
        runsCard.removeAllViews()
        recentList.removeAllViews()
        if (o == null) {
            recentList.addView(Style.text(this, "Loading runs…", 14f, Style.DIM))
            return
        }
        val pb = o.bests
        fun stat(cap: String, v: String) = Style.stat(this, cap, v, valueSp = 19f)
        runsCard.addView(stat("Top speed", pb.maxSpeed?.stats?.maxSpeedKmh?.let { String.format(Locale.US, "%.0f km/h", it) } ?: "--"), LinearLayout.LayoutParams(0, -2, 1f))
        runsCard.addView(stat("Distance", if (o.real.isEmpty()) "--" else Ui.distance(o.totalDistanceM)), LinearLayout.LayoutParams(0, -2, 1f))
        runsCard.addView(stat("Time", if (o.real.isEmpty()) "--" else HudFormat.time(o.totalSeconds)), LinearLayout.LayoutParams(0, -2, 1f))
        if (o.runs.size > o.real.size) recentList.addView(Style.text(this, "Totals and top speed count real recordings only; simulated runs are left out.", 13f, Style.DIM).apply {
            setPadding(0, 0, 0, Style.dp(context, 4))
        })
        if (o.runs.isEmpty()) {
            recentList.addView(Style.text(this, "No runs yet. Use “Record a run” below, or import a GPX file in Run History.", 14f, Style.DIM))
            return
        }
        val fmt = SimpleDateFormat("EEE d MMM · HH:mm", Locale.getDefault())
        for (r in o.runs.take(3)) {
            val s = r.stats
            recentList.addView(Style.hbox(this).apply {
                val p = Style.dp(context, 8); setPadding(0, p, 0, p)
                isClickable = true
                setOnClickListener { startActivity(Intent(context, RunDetailActivity::class.java).putExtra(RunDetailActivity.EXTRA_FILE, r.id)) }
                addView(Style.text(context, fmt.format(Date(r.startTimeMs)), 15f, Style.TEXT, Style.MEDIUM).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, -2, 1.3f))
                addView(Style.text(context, HudFormat.time(s.durationSeconds), 15f, Style.DIM), LinearLayout.LayoutParams(0, -2, 0.7f))
                addView(Style.text(context, s.maxSpeedKmh?.let { String.format(Locale.US, "%.0f km/h", it) } ?: "--", 15f, Style.DIM), LinearLayout.LayoutParams(0, -2, 0.8f))
                when {
                    o.isDemo(r) -> addView(Style.pill(context, "SIMULATED", Style.YELLOW))
                    s.lowConfidence -> addView(Style.pill(context, "LOW GPS", Style.RED))
                }
            })
        }
        if (o.unreadable > 0) recentList.addView(Style.text(this, "${o.unreadable} file(s) could not be read.", 13f, Style.RED))
    }

    override fun onResume() {
        super.onResume()
        course = Storage.selectedCourse(this)
        courses = Storage.listCourses(this).mapNotNull { Storage.loadCourse(it) }
        LocationHub.addListener(this)
        if (LocationHub.hasPermission(this)) LocationHub.acquire(this, this)
        render()
        RunIndex.load(this) { o -> if (!isDestroyed) { overview = o; renderRuns() } }
        renderRuns()
    }

    override fun onPause() {
        LocationHub.removeListener(this)
        LocationHub.release(this)
        super.onPause()
    }

    override fun onLocationUpdate() = render()

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (LocationHub.hasPermission(this)) {
            LocationHub.acquire(this, this)
            if (pendingQuickStart) quickStart()
        }
        pendingQuickStart = false
        render()
    }

    /** The hill name and where it came from. Never guessed: typed by you or taken from a saved course. */
    fun currentHill(): Pair<String, String>? {
        Storage.hillName(this)?.let { return it to "set by you" }
        val f = LocationHub.lastFix
        if (f != null && LocationHub.quality().usable) {
            courses.filter { it.hill != null && it.gates.isNotEmpty() }
                .minByOrNull { Geo.distanceM(it.gates[0].point, f.point) }
                ?.takeIf { Geo.distanceM(it.gates[0].point, f.point) < 3000 }
                ?.let { return it.hill!! to "near course “${it.name}”" }
        }
        course?.hill?.let { return it to "from the selected course" }
        return null
    }

    private fun render() {
        refreshRail()
        val h = currentHill()
        hill.text = if (h != null) android.text.SpannableStringBuilder(h.first).apply {
            val st = length
            append("\n").append(h.second)
            setSpan(android.text.style.RelativeSizeSpan(0.6f), st, length, 0)
            setSpan(android.text.style.ForegroundColorSpan(Style.DIM), st, length, 0)
            setSpan(android.text.style.TypefaceSpan("sans-serif"), st, length, 0)
        } else "Ski hill not set · tap to set"
        hill.setTextColor(if (h != null) Style.TEXT else Style.DIM)

        // GPS: the diagnosis names the cause instead of a generic "no signal".
        val diag = LocationHub.diagnosis(this)
        val lvl = GpsUi.level(diag)
        val q = LocationHub.quality()
        val perm = LocationHub.hasPermission(this)
        gpsTile.set(diag.headline, "", diag.detail.substringBefore(". ") + (if (GpsUi.actionLabel(diag.action) != null) " · tap" else ""), lvl, valueColor = lvl.color)

        // Location: a satellite fix, or a network fix clearly marked approximate.
        val f = LocationHub.displayFix()
        val c = course
        if (f == null || !perm) {
            locTile.set("Unknown", "", if (perm) "No position yet" else "No location access", Style.Level.NONE, Style.DIM)
        } else {
            val coord = String.format(Locale.US, "%.5f°%s %.5f°%s ±%.0f m", abs(f.lat), if (f.lat >= 0) "N" else "S",
                abs(f.lon), if (f.lon >= 0) "E" else "W", f.accuracyM ?: Double.NaN)
            val satellite = f === LocationHub.lastFix
            val near = if (satellite && q.usable) c?.let { CourseProgress.of(it, f.point, 100.0) } else null
            when {
                !satellite -> locTile.set("Approximate", "", "Wi-Fi/cell position $coord (not GPS)", Style.Level.LIMITED, Style.YELLOW)
                !q.usable -> locTile.set("Approximate", "", "GPS fix too inaccurate: $coord", Style.Level.LIMITED, Style.YELLOW)
                near != null -> locTile.set("At your course", "", "≈ ${near.offsetM.toInt()} m from the course line · $coord", Style.Level.OK, Style.GREEN)
                else -> locTile.set("Located", "", coord, Style.level(q.level), Style.TEXT)
            }
        }

        // Course
        if (c == null) {
            courseTile.set("None", "", "Tap to create or choose a course", Style.Level.NEUTRAL, Style.DIM)
        } else {
            val s = CourseSummary.of(c)
            val drop = s.dropM?.let { String.format(Locale.US, " · ≈%.0f m drop", it) } ?: ""
            courseTile.set(c.name, "", "${s.gateCount} gates · ${Ui.distance(s.lengthM)}$drop", Style.Level.NEUTRAL)
        }

        // Runs
        val n = Storage.runCount(this)
        val last = Storage.lastRunTimeMs(this)?.let { "Last: " + SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(Date(it)) }
        runsTile.set(n.toString(), if (n == 1) "run" else "runs", last ?: "No runs yet", Style.Level.NEUTRAL)

        val st = LocationHub.recorder.state
        quick.text = if (st == RecordingState.RECORDING || st == RecordingState.PAUSED) "Back to live run" else "Record a run"
    }

    /** Starts recording straight away (GPS joins as soon as it has a position) and opens Live Run. */
    fun quickStart() {
        if (!LocationHub.hasPermission(this)) { pendingQuickStart = true; Ui.requestLocation(this); return }
        val st = LocationHub.recorder.state
        if (st != RecordingState.RECORDING && st != RecordingState.PAUSED) {
            LocationHub.acquire(this, this)
            LocationHub.startRecording()
            RecordingService.start(this)
            android.util.Log.i(LocationHub.TAG, "home QUICK START")
        }
        go(Section.LIVE)
    }

    private fun editHill() {
        val input = EditText(this).apply {
            setText(Storage.hillName(this@HomeActivity) ?: currentHill()?.first ?: "")
            hint = "e.g. Arlberg, Whistler, local hill"; setSingleLine(); setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("Ski hill name")
            .setMessage("Saved with your runs and courses. The app can't look this up: it has no map database.")
            .setView(LinearLayout(this).apply { val p = Style.dp(context, 20); setPadding(p, 0, p, 0); addView(input, LinearLayout.LayoutParams(-1, -2)) })
            .setPositiveButton("Save") { _, _ -> Storage.setHillName(this, input.text.toString()); render() }
            .setNeutralButton("Clear") { _, _ -> Storage.setHillName(this, null); render() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showDeviceCheck() {
        val tv = TextView(this).apply {
            text = deviceReport(); typeface = android.graphics.Typeface.MONOSPACE; textSize = 12f
            val p = Style.dp(context, 18); setPadding(p, p, p, p); setTextIsSelectable(true)
        }
        AlertDialog.Builder(this).setTitle("Device check")
            .setView(ScrollView(this).apply { addView(tv) })
            .setPositiveButton("Close", null)
            .setNeutralButton(if (LocationHub.hasPermission(this)) "OK" else "Allow location") { _, _ ->
                if (!LocationHub.hasPermission(this)) Ui.requestLocation(this)
            }
            .show()
    }

    private fun showSafety() {
        AlertDialog.Builder(this)
            .setTitle(R.string.v2_safety_title)
            .setMessage(R.string.v2_safety_body)
            .setCancelable(false)
            .setPositiveButton(R.string.v2_safety_ack) { _, _ -> safetyShown = true }
            .show()
    }

    /** What this device can do, checked at runtime (see docs/COMPATIBILITY_V2.md). */
    fun deviceReport(): String {
        val caps = LocationHub.capabilities(this)
        val sm = getSystemService(SensorManager::class.java)
        val rot = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null
        val mag = sm?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null
        val dm = getSystemService(DisplayManager::class.java)
        val pres = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        fun yn(b: Boolean) = if (b) "YES" else "NO "
        val gnss = caps.gpsFeature || caps.gpsProviderPresent
        return buildString {
            appendLine("GNSS receiver (GPS)      ${yn(gnss)} ${if (!gnss) "→ use a phone with GPS or a Bluetooth GNSS receiver" else ""}")
            appendLine("Location providers       ${caps.providers.joinToString().ifEmpty { "none" }}")
            appendLine("Location permission      ${if (LocationHub.hasPermission(this@HomeActivity)) "granted" else "NOT granted"}")
            appendLine("Orientation sensor       ${yn(rot)} rotation vector · compass ${yn(mag).trim()}")
            appendLine("Displays                 ${dm.displays.size} total · ${pres.size} presentation ${pres.joinToString { it.name }}")
            appendLine("Head tracking (native)   NO  (Air 2 3DoF only via the Unity/XREAL build)")
            appendLine("6DoF / spatial anchors   NO  (Air 2 has no cameras; needs Air 2 Ultra / One + Eye)")
            appendLine("Map tiles                OpenStreetMap, needs internet (route draws offline)")
            append(com.skigatehud.app.cam.CameraDiagnostics.report(this@HomeActivity))
        }
    }

    companion object {
        /** Shown once per app process. */
        var safetyShown = false
    }
}
