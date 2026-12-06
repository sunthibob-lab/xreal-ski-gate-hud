package com.skigatehud.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.RecordingService
import com.skigatehud.app.gps.Storage
import com.skigatehud.core.HudFormat
import com.skigatehud.core.gps.RecordingState
import com.skigatehud.core.gps.SpeedSource
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Live ski dashboard from real GPS: speed, distance, elapsed time, accuracy,
 * course and recording status. It never falls back to simulated values: with
 * no usable fix, speed reads "--" and the reason is shown.
 */
class DashboardActivity : Activity(), LocationHub.Listener {

    private lateinit var speed: TextView
    private lateinit var speedSource: TextView
    private lateinit var time: TextView
    private lateinit var maxSpeed: TextView
    private lateinit var distance: TextView
    private lateinit var points: TextView
    private lateinit var gps: TextView
    private lateinit var rec: TextView
    private lateinit var gpsDetail: TextView
    private lateinit var gpsMessage: TextView
    private lateinit var course: TextView
    private lateinit var btnRec: Button
    private lateinit var btnStop: Button
    private var lastLog = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dashboard)
        speed = findViewById(R.id.dashSpeed); speedSource = findViewById(R.id.dashSpeedSource)
        time = findViewById(R.id.dashTime); maxSpeed = findViewById(R.id.dashMax)
        distance = findViewById(R.id.dashDistance); points = findViewById(R.id.dashPoints)
        gps = findViewById(R.id.dashGps); rec = findViewById(R.id.dashRec)
        gpsDetail = findViewById(R.id.dashGpsDetail); gpsMessage = findViewById(R.id.dashGpsMessage)
        course = findViewById(R.id.dashCourse)
        btnRec = findViewById(R.id.btnRec); btnStop = findViewById(R.id.btnStop)
        btnRec.setOnClickListener { onRecButton() }
        btnStop.setOnClickListener { stopAndSave() }
        findViewById<Button>(R.id.btnDashCourses).setOnClickListener { startActivity(Intent(this, CoursesActivity::class.java)) }
        findViewById<Button>(R.id.btnDashView).setOnClickListener { startActivity(Intent(this, CourseViewActivity::class.java)) }
        findViewById<Button>(R.id.btnDashRuns).setOnClickListener { startActivity(Intent(this, RunsActivity::class.java)) }
    }

    override fun onResume() {
        super.onResume()
        Ui.hideSystemBars(this)
        LocationHub.addListener(this)
        if (LocationHub.hasPermission(this)) LocationHub.acquire(this, this) else Ui.requestLocation(this)
        render()
    }

    override fun onPause() {
        LocationHub.removeListener(this)
        LocationHub.release(this) // the recording service keeps GPS running while recording
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (LocationHub.hasPermission(this)) LocationHub.acquire(this, this)
        render()
    }

    override fun onLocationUpdate() = render()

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
        val run = LocationHub.stopRecording(Storage.defaultRunName(System.currentTimeMillis()), sel?.name)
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
        val now = SystemClock.elapsedRealtimeNanos()
        val q = LocationHub.quality()
        val live = LocationHub.recorder.live(now)

        // Speed: real GPS only, and only from a current, accurate fix.
        val sp = live.speed.kmh
        if (q.usable && sp != null) {
            speed.text = sp.roundToInt().toString()
            speedSource.text = if (live.speed.source == SpeedSource.DOPPLER) "GPS DOPPLER SPEED" else "GPS POSITION-DERIVED SPEED"
        } else {
            speed.text = "--"
            speedSource.text = if (q.usable) "MEASURING…" else "NO SPEED: ${q.level.label}"
        }
        time.text = HudFormat.time(live.elapsedSeconds)
        distance.text = Ui.distance(live.distanceM)
        maxSpeed.text = if (live.maxSpeedMps > 0) "${getString(R.string.dash_max)} ${(live.maxSpeedMps * 3.6).roundToInt()} km/h" else ""
        points.text = if (live.state == RecordingState.IDLE) "" else "${live.pointCount} GPS POINTS"

        val acc = q.accuracyM?.let { String.format(Locale.US, " ±%.0f m", it) } ?: ""
        gps.text = "GPS ${q.level.label}$acc"
        gps.setTextColor(getColor(Ui.levelColor(q.level)))
        val sats = LocationHub.satellites?.let { "${it.used}/${it.visible} sats" } ?: "sats n/a"
        val provider = LocationHub.activeProvider ?: "off"
        val age = q.fixAgeS?.let { String.format(Locale.US, "fix %.1f s ago", it) } ?: "no fix"
        gpsDetail.text = if (!LocationHub.hasPermission(this)) getString(R.string.dash_need_permission)
            else "$sats · ${provider.uppercase()}${q.source?.let { " · $it" } ?: ""} · $age"
        gpsMessage.text = q.message
        gpsMessage.setTextColor(getColor(if (q.usable) R.color.hud_dim else R.color.bad))

        val sel = Storage.selectedCourse(this)
        course.text = "${getString(R.string.dash_course)}: " + (sel?.let { "${it.name} · ${it.gates.size} gates" } ?: getString(R.string.dash_no_course))

        val (recText, recColor) = when (live.state) {
            RecordingState.RECORDING -> getString(R.string.rec_on) to R.color.bad
            RecordingState.PAUSED -> getString(R.string.rec_paused_pill) to R.color.warn
            RecordingState.STOPPED -> getString(R.string.rec_stopped) to R.color.good
            RecordingState.IDLE -> getString(R.string.rec_idle) to R.color.hud_dim
        }
        rec.text = recText; rec.setTextColor(getColor(recColor))
        btnRec.setText(when (live.state) {
            RecordingState.RECORDING -> R.string.dash_pause
            RecordingState.PAUSED -> R.string.dash_resume
            else -> R.string.dash_start
        })
        btnStop.isEnabled = live.state == RecordingState.RECORDING || live.state == RecordingState.PAUSED

        val t = SystemClock.elapsedRealtime()
        if (t - lastLog > 2000) { lastLog = t; logState("tick") }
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

}
