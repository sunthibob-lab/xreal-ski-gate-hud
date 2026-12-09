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
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.ui.SectionActivity
import com.skigatehud.app.ui.Style
import com.skigatehud.app.ui.Tile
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
 * Home: where am I, is GPS working, which course, how many runs, and two big actions.
 * The device capability check and the older tools are one tap away under "More".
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ctx = this
        val pad = Style.dp(this, 20)
        hill = Style.text(this, "", 16f, Style.TEXT, Style.MEDIUM).apply {
            id = R.id.homeHill
            setPadding(Style.dp(ctx, 14), Style.dp(ctx, 10), Style.dp(ctx, 14), Style.dp(ctx, 10))
            background = Style.rounded(Style.SURFACE, 22f, ctx, Style.STROKE)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { editHill() }
        }
        val header = Style.hbox(this).apply {
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(Style.title(ctx, "Ski Gate HUD"))
                addView(Style.text(ctx, "Plan slalom courses on the real hill · preview them on the glasses · review your runs", 14f, Style.DIM).apply { setPadding(0, Style.dp(ctx, 4), 0, 0) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(hill, LinearLayout.LayoutParams(-2, -2))
        }

        gpsTile = Tile(this, "GPS", 24f, R.id.homeGps)
        locTile = Tile(this, "Location", 24f, R.id.homeLocation)
        courseTile = Tile(this, "Selected course", 24f, R.id.homeCourse)
        runsTile = Tile(this, "Runs recorded", 24f, R.id.homeRuns)
        for (t in listOf(gpsTile, locTile, courseTile)) { t.value.maxLines = 1; t.value.ellipsize = TextUtils.TruncateAt.END; t.note.maxLines = 2 }
        gpsTile.view.setOnClickListener { GpsUi.showDialog(this) }
        courseTile.view.setOnClickListener { go(Section.COURSE) }
        runsTile.view.setOnClickListener { go(Section.HISTORY) }
        val tiles = Style.hbox(this).apply {
            gravity = Gravity.TOP
            listOf(gpsTile, locTile, courseTile, runsTile).forEachIndexed { i, t ->
                addView(t.view, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i > 0) marginStart = Style.dp(ctx, 10) })
            }
        }

        quick = Style.button(this, "Quick Start Run", R.drawable.ic_play, Style.Kind.PRIMARY, 72) { quickStart() }.apply { id = R.id.btnQuickStart }
        val mountain = Style.button(this, "3D Mountain", R.drawable.ic_nav_map, Style.Kind.SECONDARY, 72) { go(Section.MOUNTAIN) }
        val map = Style.button(this, "Course Creator", R.drawable.ic_nav_creator, Style.Kind.SECONDARY, 72) { go(Section.MAP) }.apply { id = R.id.btnHillMap }
        val ar = Style.button(this, "AR Preview", R.drawable.ic_glasses, Style.Kind.SECONDARY, 72) { go(Section.AR) }
        val actions = Style.hbox(this).apply {
            addView(quick, LinearLayout.LayoutParams(0, -2, 1.2f))
            listOf(mountain, map, ar).forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 10) }) }
        }

        fun tool(label: String, id: Int, onClick: () -> Unit) = Style.button(this, label, null, Style.Kind.QUIET, 48) { onClick() }.apply {
            this.id = id; textSize = 14f
        }
        val tools = Style.hbox(this).apply {
            val items = listOf(
                tool("Gate Editor", R.id.btnCourseSetup) { go(Section.COURSE) },
                tool("3D course view", R.id.btnCourseView) { startActivity(Intent(ctx, CourseViewActivity::class.java)) },
                tool("Camera planner", R.id.btnCamera) { startActivity(Intent(ctx, com.skigatehud.app.cam.CameraPlanActivity::class.java)) },
                tool("Device check", R.id.btnDeviceCheck) { showDeviceCheck() },
                tool("Glasses see-through test", R.id.btnSeeThroughTest) { startActivity(Intent(ctx, com.skigatehud.app.glasses.SeeThroughTestActivity::class.java)) },
                // Last and labelled: a fully simulated slalom, not the ski hill.
                tool("Indoor demo (simulated)", R.id.btnSimulation) { startActivity(Intent(ctx, MainActivity::class.java)) },
            )
            items.forEachIndexed { i, b -> addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = Style.dp(ctx, 8) }) }
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(pad, Style.dp(ctx, 16), pad, Style.dp(ctx, 12))
            addView(header)
            addView(tiles, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 16) })
            addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 14) })
            addView(Style.caption(this@HomeActivity, "Tools"), LinearLayout.LayoutParams(-2, -2).apply { topMargin = Style.dp(ctx, 14); bottomMargin = Style.dp(ctx, 6) })
            addView(tools)
            addView(Style.text(ctx, getString(R.string.v3_footer), 13f, Style.YELLOW).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 14) })
        }
        setSectionContent(ScrollView(this).apply { isFillViewport = true; addView(content) })
        if (!safetyShown) showSafety()
    }

    override fun onResume() {
        super.onResume()
        course = Storage.selectedCourse(this)
        courses = Storage.listCourses(this).mapNotNull { Storage.loadCourse(it) }
        LocationHub.addListener(this)
        if (LocationHub.hasPermission(this)) LocationHub.acquire(this, this)
        render()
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
        hill.text = if (h != null) "Hill: ${h.first}  ·  ${h.second}" else "Ski hill not set · tap to set"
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
        quick.text = if (st == RecordingState.RECORDING || st == RecordingState.PAUSED) "Back to live run" else "Quick Start Run"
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
