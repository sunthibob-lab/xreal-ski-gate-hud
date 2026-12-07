package com.skigatehud.app

import android.app.Presentation
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.RecordingService
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.ui.GlassesHudView
import com.skigatehud.app.ui.ProgressBarView
import com.skigatehud.app.ui.SectionActivity
import com.skigatehud.app.ui.Style
import com.skigatehud.app.ui.Tile
import com.skigatehud.core.HudFormat
import com.skigatehud.core.geo.CourseProgress
import com.skigatehud.core.geo.Geo
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.gps.GpsCause
import com.skigatehud.core.gps.GpsLevel
import com.skigatehud.core.gps.RecordingState
import com.skigatehud.core.gps.SpeedSource
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Live Run: large, readable numbers from real GPS only. Every value says where it comes from
 * (measured, calculated, or ≈ estimate) and its colour shows its status:
 * green = GPS working, yellow = limited accuracy / estimate, red = unavailable.
 * With no usable fix, speed reads "--" with the reason; nothing is ever simulated here.
 */
class DashboardActivity : SectionActivity(), LocationHub.Listener {
    override val section = Section.LIVE

    private lateinit var recChip: TextView
    private lateinit var gpsChip: TextView
    private lateinit var courseText: TextView
    private lateinit var speed: TextView
    private lateinit var speedSource: TextView
    private lateinit var time: Tile
    private lateinit var max: Tile
    private lateinit var avg: Tile
    private lateinit var distance: Tile
    private lateinit var elevation: Tile
    private lateinit var descent: Tile
    private lateinit var heading: Tile
    private lateinit var accuracy: Tile
    private lateinit var connection: Tile
    private lateinit var progressBar: ProgressBarView
    private lateinit var progressText: TextView
    private lateinit var gpsMessage: TextView
    private lateinit var btnRec: Button
    private lateinit var btnStop: Button
    private var hudOverlay: GlassesHudView? = null
    private var hudPresentation: Presentation? = null
    private var hudPresentationView: GlassesHudView? = null
    private var course: GeoCourse? = null
    private var lastLog = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ctx = this
        fun gap() = Style.dp(ctx, 10)

        recChip = Style.chip(this).apply { id = R.id.dashRec }
        gpsChip = Style.chip(this).apply { id = R.id.dashGps }
        courseText = Style.text(this, "", 15f, Style.DIM, Style.MEDIUM).apply {
            id = R.id.dashCourse; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.END
        }
        val status = Style.hbox(this).apply {
            addView(recChip)
            addView(gpsChip, LinearLayout.LayoutParams(-2, -2).apply { marginStart = gap() })
            addView(courseText, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = gap() })
        }

        // Speed: the biggest thing on the screen.
        speed = Style.number(this, 104f).apply { id = R.id.dashSpeed }
        speedSource = Style.text(this, "", 14f, Style.DIM, Style.MEDIUM).apply { id = R.id.dashSpeedSource }
        val speedCard = Style.card(this, 16).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(Style.caption(ctx, "Speed"))
            addView(Style.hbox(ctx).apply {
                gravity = Gravity.BOTTOM
                addView(speed)
                addView(Style.text(ctx, "km/h", 22f, Style.DIM, Style.CONDENSED).apply { setPadding(Style.dp(ctx, 8), 0, 0, Style.dp(ctx, 14)) })
            })
            addView(speedSource)
        }

        time = Tile(this, "Run time", 28f, R.id.dashTime)
        max = Tile(this, "Max speed", 28f, R.id.dashMax)
        avg = Tile(this, "Avg speed", 28f, R.id.dashAvg)
        distance = Tile(this, "Distance", 28f, R.id.dashDistance)
        elevation = Tile(this, "Elevation", 28f, R.id.dashElevation)
        descent = Tile(this, "Vertical descent", 28f, R.id.dashDescent)
        heading = Tile(this, "Heading", 28f, R.id.dashHeading)
        accuracy = Tile(this, "GPS accuracy", 28f, R.id.dashAccuracy)
        connection = Tile(this, "GPS connection", 28f, R.id.dashConnection)
        connection.view.setOnClickListener { com.skigatehud.app.gps.GpsUi.showDialog(this) }
        fun gridRow(vararg tiles: Tile) = Style.hbox(this).apply {
            tiles.forEachIndexed { i, t -> addView(t.view, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i > 0) marginStart = gap() }) }
        }
        val grid = Style.vbox(this).apply {
            addView(gridRow(this@DashboardActivity.time, max, avg), LinearLayout.LayoutParams(-1, 0, 1f))
            addView(gridRow(distance, this@DashboardActivity.elevation, descent), LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = gap() })
            addView(gridRow(heading, accuracy, connection), LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = gap() })
        }
        val main = Style.hbox(this).apply {
            gravity = Gravity.TOP
            addView(speedCard, LinearLayout.LayoutParams(0, -1, 0.85f))
            addView(grid, LinearLayout.LayoutParams(0, -1, 1.6f).apply { marginStart = gap() })
        }

        progressBar = ProgressBarView(this)
        progressText = Style.text(this, "", 14f, Style.DIM, Style.MEDIUM).apply { id = R.id.dashProgress; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val progress = Style.card(this, 10).apply {
            addView(Style.hbox(ctx).apply {
                addView(Style.caption(ctx, "Course progress ≈"))
                addView(progressText, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = gap() })
            })
            addView(progressBar, LinearLayout.LayoutParams(-1, Style.dp(ctx, 18)).apply { topMargin = Style.dp(ctx, 4) })
        }

        gpsMessage = Style.text(this, "", 13f, Style.DIM).apply {
            id = R.id.dashGpsMessage; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { com.skigatehud.app.gps.GpsUi.showDialog(this@DashboardActivity) }
        }
        btnRec = Style.button(this, getString(R.string.dash_start), R.drawable.ic_play, Style.Kind.PRIMARY, 60) { onRecButton() }.apply { id = R.id.btnRec }
        btnStop = Style.button(this, getString(R.string.dash_stop), R.drawable.ic_stop, Style.Kind.DANGER, 60) { stopAndSave() }.apply { id = R.id.btnStop }
        val hudBtn = Style.button(this, "Glasses HUD", R.drawable.ic_glasses, Style.Kind.SECONDARY, 60) { openHud() }.apply { id = R.id.btnGlassesHud }
        val controls = Style.hbox(this).apply {
            addView(gpsMessage, LinearLayout.LayoutParams(0, -2, 1.1f))
            addView(btnRec, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = gap() })
            addView(btnStop, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = gap() })
            addView(hudBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = gap() })
        }

        val pad = Style.dp(this, 14)
        setSectionContent(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad)
            addView(status)
            addView(main, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = gap() })
            addView(progress, LinearLayout.LayoutParams(-1, -2).apply { topMargin = gap() })
            addView(controls, LinearLayout.LayoutParams(-1, -2).apply { topMargin = gap() })
        })
    }

    override fun onResume() {
        super.onResume()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        course = Storage.selectedCourse(this)
        progressBar.ticks = course?.let { gateFractions(it) } ?: emptyList()
        LocationHub.addListener(this)
        if (LocationHub.hasPermission(this)) LocationHub.acquire(this, this) else Ui.requestLocation(this)
        // Glasses connected as their own display: put the see-through HUD there right away, so the
        // glasses show only the HUD on black (transparent), never this opaque dashboard.
        if (hudPresentation == null && presentationDisplay() != null) openHud()
        render()
    }

    private fun presentationDisplay() =
        getSystemService(DisplayManager::class.java)?.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)?.firstOrNull()

    override fun onPause() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        LocationHub.removeListener(this)
        LocationHub.release(this) // the recording service keeps GPS running while recording
        super.onPause()
    }

    override fun onDestroy() {
        hudPresentation?.dismiss(); hudPresentation = null
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (LocationHub.hasPermission(this)) LocationHub.acquire(this, this)
        render()
    }

    override fun onLocationUpdate() = render()

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (hudOverlay != null) closeHud() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    /** Heading, accuracy and connection: each only from what the receiver actually reports. */
    private fun renderGpsTiles(perm: Boolean, q: com.skigatehud.core.gps.GpsQualityReport, kmh: Double?) {
        val fix = LocationHub.lastFix
        val b = fix?.bearingDeg
        when {
            !perm || !q.usable || fix == null -> heading.set("--", "", "Needs a usable GPS fix", Style.Level.NONE)
            kmh == null || kmh < HEADING_MIN_KMH -> heading.set("--", "", "Needs movement", Style.Level.NEUTRAL)
            b == null -> heading.set("--", "", "Receiver reports no direction", Style.Level.NONE)
            else -> heading.set(String.format(Locale.US, "%.0f°", b), compass(b), "Direction of travel (GPS)", Style.Level.OK)
        }
        val acc = fix?.accuracyM
        if (perm && fix != null && acc != null && q.level != GpsLevel.STALE) {
            accuracy.set(String.format(Locale.US, "±%.0f", acc), "m", "68% radius · ${q.level.label.lowercase()}",
                if (q.level == GpsLevel.GOOD) Style.Level.OK else if (q.usable) Style.Level.LIMITED else Style.Level.NONE)
        } else accuracy.set("--", "m", if (fix != null) "Last fix too old" else "No satellite fix", Style.Level.NONE)

        val d = LocationHub.diagnosis(this)
        val sats = LocationHub.satellites
        val value = when (d.cause) {
            GpsCause.GOOD, GpsCause.FAIR -> "GPS"
            GpsCause.POOR_ACCURACY -> "Weak"
            GpsCause.SIGNAL_LOST -> "Lost"
            GpsCause.APPROXIMATE_ONLY -> "Approx."
            GpsCause.STARTING, GpsCause.WEAK_SIGNAL, GpsCause.NO_SATELLITES, GpsCause.NO_SATELLITE_DATA -> "Searching"
            GpsCause.NO_PERMISSION, GpsCause.LOCATION_OFF, GpsCause.GPS_PROVIDER_OFF -> "Off"
            GpsCause.NO_GNSS_HARDWARE -> "None"
        }
        val satText = sats?.let { "${it.used}/${it.visible} satellites" } ?: "no satellite data"
        connection.set(value, "", "$satText · ${d.headline} · tap", com.skigatehud.app.gps.GpsUi.level(d))
    }

    private fun compass(b: Double) = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((b + 22.5) % 360) / 45).toInt()]

    private fun onRecButton() {
        if (!LocationHub.hasPermission(this)) { Ui.requestLocation(this); return }
        when (LocationHub.recorder.state) {
            RecordingState.IDLE, RecordingState.STOPPED -> { LocationHub.startRecording(); RecordingService.start(this); logState("button START REC") }
            RecordingState.RECORDING -> { LocationHub.pauseRecording(); logState("button PAUSE") }
            RecordingState.PAUSED -> { LocationHub.resumeRecording(); logState("button RESUME") }
        }
        render()
    }

    private fun stopAndSave() {
        val st = LocationHub.recorder.state
        if (st != RecordingState.RECORDING && st != RecordingState.PAUSED) return
        val sel = Storage.selectedCourse(this)
        val hill = Storage.hillName(this) ?: sel?.hill
        val run = LocationHub.stopRecording(Storage.defaultRunName(System.currentTimeMillis()), sel?.name, hill)
        RecordingService.stop(this)
        if (run.points.isEmpty()) {
            Toast.makeText(this, R.string.dash_not_saved, Toast.LENGTH_LONG).show()
            logState("button STOP (nothing recorded)")
        } else {
            val f = Storage.saveRun(this, run, sel)
            Toast.makeText(this, getString(R.string.dash_saved, f.name), Toast.LENGTH_LONG).show()
            logState("button STOP saved=${f.name} points=${run.points.size}")
        }
        render()
    }

    private fun render() {
        refreshRail()
        val now = SystemClock.elapsedRealtimeNanos()
        val q = LocationHub.quality()
        val live = LocationHub.recorder.live(now)
        val perm = LocationHub.hasPermission(this)
        val gpsLevel = if (perm) Style.level(q.level) else Style.Level.NONE

        // Status chips.
        val (recText, recLevel) = when (live.state) {
            RecordingState.RECORDING -> "Recording" to Style.Level.NONE
            RecordingState.PAUSED -> "Paused" to Style.Level.LIMITED
            RecordingState.STOPPED -> "Saved" to Style.Level.OK
            RecordingState.IDLE -> "Not recording" to Style.Level.NEUTRAL
        }
        Style.setChip(recChip, recText, recLevel)
        val acc = q.accuracyM?.takeIf { q.level != GpsLevel.STALE }?.let { String.format(Locale.US, " ±%.0f m", it) } ?: ""
        Style.setChip(gpsChip, if (perm) "GPS ${q.level.label}$acc" else "GPS OFF", gpsLevel)
        val c = course
        courseText.text = c?.let { "Course: ${it.name}" } ?: "No course selected"

        // Speed: real GPS only, and only from a current, accurate fix.
        val sp = live.speed.kmh
        if (q.usable && sp != null) {
            speed.text = sp.roundToInt().toString()
            speed.setTextColor(if (q.level == GpsLevel.GOOD) Style.TEXT else Style.YELLOW)
            if (live.speed.source == SpeedSource.DOPPLER) {
                speedSource.text = "Measured · GPS Doppler"; speedSource.setTextColor(gpsLevel.color)
            } else {
                speedSource.text = "Calculated from GPS positions"; speedSource.setTextColor(Style.YELLOW)
            }
        } else {
            speed.text = "--"; speed.setTextColor(Style.FAINT)
            speedSource.text = if (!perm) "No speed: location is off" else if (q.usable) "Measuring…" else "No speed: ${Style.gpsWords(q.level)}"
            speedSource.setTextColor(if (q.usable) Style.DIM else Style.RED)
        }

        val idle = live.state == RecordingState.IDLE
        time.set(HudFormat.time(live.elapsedSeconds), "", when (live.state) {
            RecordingState.RECORDING -> "Recording"; RecordingState.PAUSED -> "Paused (time stopped)"
            RecordingState.STOPPED -> "Last run (saved)"; RecordingState.IDLE -> "Press Start"
        }, if (live.state == RecordingState.RECORDING) Style.Level.OK else Style.Level.NEUTRAL)
        max.set(if (live.maxSpeedMps > 0) (live.maxSpeedMps * 3.6).roundToInt().toString() else "--", "km/h",
            if (live.maxSpeedMps > 0) "Highest GPS speed this run" else "No speed yet")
        avg.set(live.avgSpeedMps?.let { (it * 3.6).roundToInt().toString() } ?: "--", "km/h",
            if (live.avgSpeedMps != null) "Distance ÷ run time" else if (idle) "Starts with the run" else "After 5 s with GPS")
        distance.set(Ui.distance(live.distanceM), "",
            if (idle) "Starts with the run" else "Calculated from GPS track", if (idle) Style.Level.NEUTRAL else Style.Level.OK)

        // Altitude: GPS altitude is 2–3× worse than horizontal, so it is always marked ≈.
        val alt = live.altitudeM ?: LocationHub.lastFix?.takeIf { q.usable }?.altitudeM
        val vAcc = live.verticalAccuracyM ?: LocationHub.lastFix?.verticalAccuracyM
        if (alt != null && q.usable) {
            elevation.set("≈" + alt.roundToInt(), "m", vAcc?.let { String.format(Locale.US, "GPS altitude ±%.0f m · estimate", it) }
                ?: "GPS altitude · accuracy unknown", Style.Level.LIMITED)
        } else elevation.set("--", "m", if (alt != null) "GPS too inaccurate" else "No GPS altitude", Style.Level.NONE)
        val desc = live.descentM
        descent.set(desc?.let { "≈" + it.roundToInt() } ?: "--", "m",
            when { desc != null -> "From GPS altitude · estimate"; idle -> "Starts with the run"; else -> "Needs GPS altitude" },
            if (desc != null) Style.Level.LIMITED else Style.Level.NEUTRAL)

        renderGpsTiles(perm, q, sp)

        // Course progress: estimated from the GPS position, never "gate passed".
        val prog = courseProgress(c, q.usable)
        progressBar.fraction = prog?.fraction
        progressText.text = when {
            c == null -> "No course selected"
            c.gates.size < 2 -> "Course needs at least 2 gates"
            !perm || !q.usable -> "Unknown: needs a usable GPS fix"
            prog == null -> "Not on this course (more than 60 m from it)"
            else -> String.format(Locale.US, "≈ gate %d of %d · %d %% · estimate (GPS ±%.0f m)",
                prog.gatesPassed.coerceAtLeast(1), prog.gateCount, (prog.fraction * 100).roundToInt(), q.accuracyM ?: 0.0)
        }
        progressText.setTextColor(if (prog != null) Style.YELLOW else Style.DIM)

        gpsMessage.text = if (!perm) getString(R.string.dash_need_permission) else if (LocationHub.lastFix == null) {
            // No satellite fix at all: say why (indoors, approximate permission, setting off…), tap for facts.
            val d = LocationHub.diagnosis(this)
            d.headline + ": " + d.detail.substringBefore(". ").removeSuffix(".") + " · tap"
        } else {
            val sats = LocationHub.satellites?.let { "${it.used}/${it.visible} sats · " } ?: ""
            sats + q.message
        }
        gpsMessage.setTextColor(if (q.usable) Style.DIM else Style.RED)

        btnRec.text = getString(when (live.state) {
            RecordingState.RECORDING -> R.string.dash_pause
            RecordingState.PAUSED -> R.string.dash_resume
            else -> R.string.dash_start
        })
        Style.setButtonIcon(btnRec, if (live.state == RecordingState.RECORDING) R.drawable.ic_pause else R.drawable.ic_play, android.graphics.Color.parseColor("#06140E"))
        btnStop.isEnabled = live.state == RecordingState.RECORDING || live.state == RecordingState.PAUSED

        val hud = GlassesHudView.State(
            speed = speed.text.toString(), speedLevel = gpsLevel, timer = HudFormat.time(live.elapsedSeconds),
            recording = live.state == RecordingState.RECORDING, course = c?.name, progress = prog?.fraction,
            gateText = prog?.let { "≈ Gate ${it.gatesPassed.coerceAtLeast(1)}/${it.gateCount}" },
            gpsLevel = gpsLevel, gpsText = when { !perm -> "GPS off"; q.level == GpsLevel.GOOD -> "GPS"; q.usable -> "GPS fair"; else -> "No GPS" },
        )
        hudOverlay?.state = hud
        hudPresentationView?.state = hud

        val t = SystemClock.elapsedRealtime()
        if (t - lastLog > 2000) { lastLog = t; logState("tick") }
    }

    private fun courseProgress(c: GeoCourse?, usable: Boolean): CourseProgress? {
        if (c == null || !usable) return null
        val f = LocationHub.lastFix ?: return null
        return CourseProgress.of(c, f.point)
    }

    private fun gateFractions(c: GeoCourse): List<Double> {
        if (c.gates.size < 2) return emptyList()
        val len = c.lengthM.takeIf { it > 0 } ?: return emptyList()
        var acc = 0.0
        return c.gates.mapIndexed { i, g -> if (i > 0) acc += Geo.distanceM(c.gates[i - 1].point, g.point); acc / len }
    }

    // ---- glasses HUD ----

    /** Whether the glasses HUD is showing (in this window or on a presentation display). */
    fun hudShowing() = hudOverlay != null || hudPresentation?.isShowing == true

    /**
     * If Android offers a presentation display (glasses connected as a second screen), the HUD
     * goes there and this screen stays as the controller. Otherwise this window becomes the HUD
     * (black everywhere except one corner), which is what the glasses show in mirror mode.
     */
    private fun openHud() {
        val display = presentationDisplay()
        if (display != null && hudPresentation == null) {
            val v = GlassesHudView(this)
            hudPresentation = Presentation(this, display).apply {
                setContentView(v)
                window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                setOnDismissListener { hudPresentation = null; hudPresentationView = null }
                show()
            }
            hudPresentationView = v
            Toast.makeText(this, "HUD shown on ${display.name}", Toast.LENGTH_SHORT).show()
            Log.i(LocationHub.TAG, "hud presentation on ${display.name}")
        } else if (hudOverlay == null) {
            val v = GlassesHudView(this).apply {
                hint = "Tap to close · long-press to move to another corner"
                setOnClickListener { closeHud() }
                setOnLongClickListener { corner = GlassesHudView.Corner.values()[(corner.ordinal + 1) % 4]; true }
            }
            addContentView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            hudOverlay = v
            v.postDelayed({ v.hint = null }, 4000)
            Log.i(LocationHub.TAG, "hud overlay on")
        }
        render()
    }

    private fun closeHud() {
        hudOverlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
        hudOverlay = null
        Log.i(LocationHub.TAG, "hud overlay off")
    }

    /** adb logcat -s SkiGateHud */
    private fun logState(event: String) {
        val q = LocationHub.quality()
        val live = LocationHub.recorder.live(SystemClock.elapsedRealtimeNanos())
        val f = LocationHub.lastFix
        Log.i(LocationHub.TAG, String.format(Locale.US,
            "gps %s | rec=%s time=%.1f dist=%.1f speed=%s src=%s max=%.1f gps=%s acc=%s lat=%s lon=%s points=%d",
            event, live.state, live.elapsedSeconds, live.distanceM,
            live.speed.kmh?.let { String.format(Locale.US, "%.1f", it) } ?: "--", live.speed.source,
            live.maxSpeedMps * 3.6, q.level, q.accuracyM?.let { String.format(Locale.US, "%.1f", it) } ?: "-",
            f?.lat?.let { String.format(Locale.US, "%.6f", it) } ?: "-", f?.lon?.let { String.format(Locale.US, "%.6f", it) } ?: "-",
            live.pointCount))
    }

    companion object {
        /** Below this GPS speed the receiver's direction of travel is noise. */
        const val HEADING_MIN_KMH = 5.0
    }
}
