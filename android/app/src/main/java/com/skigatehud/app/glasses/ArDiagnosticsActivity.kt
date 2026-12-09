package com.skigatehud.app.glasses

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.skigatehud.app.AppPrefs
import com.skigatehud.app.CourseGLView
import com.skigatehud.app.GateRenderer
import com.skigatehud.app.R
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.ui.SectionActivity
import com.skigatehud.app.ui.Style
import com.skigatehud.core.CalibrationScene
import com.skigatehud.core.SceneFrame
import com.skigatehud.core.geo.ArPreview
import com.skigatehud.core.glasses.SeeThroughSpec
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * AR diagnostics: what Android reports about displays, USB devices, sensors, location and this app's
 * own renderer, plus the see-through checklist as answered by the user. Every line names its source.
 * Nothing about the glasses is inferred or invented: this app cannot read the glasses' firmware,
 * IMU or model, and says so.
 */
class ArDiagnosticsActivity : SectionActivity(), SensorEventListener {
    override val section = Section.AR_DIAGNOSTICS

    private lateinit var report: TextView
    private lateinit var checklistBox: LinearLayout
    private lateinit var testGl: CourseGLView
    private val handler = Handler(Looper.getMainLooper())
    private var sensors: SensorManager? = null
    /** Compass accuracy as last reported by Android (SensorManager.SENSOR_STATUS_*), or null if never reported. */
    var compassAccuracy: Int? = null; private set
    private var compassSensorName: String? = null
    private var lastFrames = 0L; private var lastFramesAt = 0L
    /** Frames per second of the test pattern view, measured here (null until measured). */
    var testFps: Double? = null; private set
    private val frame: SceneFrame by lazy {
        CalibrationScene.build(AppPrefs.calibration, ArPreview.verticalFovDeg(SeeThroughSpec.AIR2_DIAGONAL_FOV_DEG, 1920, 1080).toFloat())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sensors = getSystemService(SensorManager::class.java)
        buildUi()
        refresh()
    }

    private fun buildUi() {
        val ctx = this
        fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, top) }
        fun btn(label: String, kind: Style.Kind = Style.Kind.SECONDARY, onClick: () -> Unit) =
            Style.button(this, label, null, kind, 48) { onClick() }.apply { textSize = 15f }
        report = Style.text(this, "", 13f, Style.TEXT, android.graphics.Typeface.MONOSPACE).apply { id = R.id.diagReport; setTextIsSelectable(true) }
        checklistBox = Style.vbox(this)
        // A small live render of the calibration pattern: proves this device's GL path draws, and gives an fps.
        testGl = CourseGLView(this).apply { attach { frame } }
        val left = ScrollView(this).apply {
            addView(Style.vbox(ctx).apply {
                val p = Style.dp(ctx, 16); setPadding(p, p, p, p)
                addView(Style.caption(ctx, "AR diagnostics", Style.GATE_RED))
                addView(Style.text(ctx, getString(R.string.diag_intro), 13f, Style.DIM), lp(4))
                addView(Style.card(ctx, 10).apply { addView(report) }, lp(10))
                addView(Style.hbox(ctx).apply {
                    addView(btn("Refresh") { refresh() }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(btn("Copy report") { copy() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 6) })
                }, lp(8))
            })
        }
        val right = ScrollView(this).apply {
            setBackgroundColor(Style.SURFACE)
            addView(Style.vbox(ctx).apply {
                val p = Style.dp(ctx, 14); setPadding(p, p, p, p)
                addView(Style.caption(ctx, "Live render test"))
                addView(FrameLayout(ctx).apply { setBackgroundColor(Color.BLACK); addView(testGl, FrameLayout.LayoutParams(-1, -1)) },
                    LinearLayout.LayoutParams(-1, Style.dp(ctx, 150)).apply { topMargin = Style.dp(ctx, 4) })
                addView(Style.caption(ctx, "See-through check · your answers"), lp(14))
                addView(Style.text(ctx, getString(R.string.diag_checklist_intro), 12f, Style.DIM), lp(4))
                addView(btn("Transparency test (two poles)", Style.Kind.PRIMARY) { startActivity(android.content.Intent(ctx, TransparencyTestActivity::class.java)) }, lp(6))
                addView(btn("Show the test pattern (calibration)") { go(Section.AR_CALIBRATE) }, lp(6))
                addView(checklistBox, lp(6))
                addView(btn("Clear my answers", Style.Kind.QUIET) { AppPrefs.setSeeThroughReport(this@ArDiagnosticsActivity, emptyMap()); refresh() }, lp(8))
                addView(btn("Back to AR Preview", Style.Kind.QUIET) { go(Section.AR) }, lp(6))
            })
        }
        setSectionContent(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Style.BG)
            addView(left, LinearLayout.LayoutParams(0, -1, 1f))
            addView(right, LinearLayout.LayoutParams(Style.dp(ctx, 320), -1))
        })
    }

    /** Records the user's answer for a checklist item ("pass" / "fail" / "unsure"). */
    fun answer(key: String, value: String) {
        val r = AppPrefs.seeThroughReport(this).toMutableMap()
        r[key] = value
        r["time"] = System.currentTimeMillis().toString()
        r["display"] = GlassesOutput.presentationDisplay(this)?.name ?: "mirror / no separate display"
        r["sbs"] = AppPrefs.sideBySide.toString()
        AppPrefs.setSeeThroughReport(this, r)
        refresh()
    }

    private fun buildChecklist(r: Map<String, String>) {
        checklistBox.removeAllViews()
        val ctx = this
        for ((key, q) in CHECKLIST) {
            val v = r[key]
            checklistBox.addView(Style.text(ctx, q, 13f, Style.TEXT), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 8) })
            checklistBox.addView(Style.hbox(ctx).apply {
                for ((value, label) in listOf("pass" to "Yes", "fail" to "No", "unsure" to "Unsure")) {
                    val chip = Style.text(ctx, label, 14f, Style.TEXT, Style.MEDIUM).apply {
                        gravity = Gravity.CENTER; val p = Style.dp(ctx, 8); setPadding(p, p, p, p); isClickable = true
                        background = Style.rounded(if (v == value) (if (value == "pass") Style.GREEN else if (value == "fail") Style.RED else Style.SURFACE2) else Style.SURFACE, 12f, ctx, Style.STROKE)
                        if (v == value && value != "unsure") setTextColor(Color.parseColor("#06140E"))
                        setOnClickListener { answer(key, value) }
                        contentDescription = "$label: $q"
                    }
                    addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = Style.dp(ctx, 4) })
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 4) })
        }
    }

    fun refresh() {
        if (!::report.isInitialized) return
        val r = AppPrefs.seeThroughReport(this)
        buildChecklist(r)
        report.text = reportText(r)
    }

    private fun time(ms: Long) = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(ms))

    /** The full report. Public for tests. */
    fun reportText(seeThrough: Map<String, String> = AppPrefs.seeThroughReport(this)): String = buildString {
        fun h(s: String) { if (isNotEmpty()) append('\n'); append("== ").append(s).append('\n') }
        fun l(k: String, v: String) { append(String.format(Locale.US, "%-22s %s\n", k, v)) }

        h("GLASSES / DISPLAYS (Android DisplayManager)")
        val dm = getSystemService(DisplayManager::class.java)
        val all = dm?.displays.orEmpty()
        val pres = dm?.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).orEmpty().map { it.displayId }.toSet()
        for (d in all) {
            val m = d.mode
            l("Display ${d.displayId}", "\"${d.name}\" ${m.physicalWidth}×${m.physicalHeight} @ ${String.format(Locale.US, "%.0f", m.refreshRate)} Hz" +
                (if (d.displayId == Display.DEFAULT_DISPLAY) " · built-in" else "") + (if (d.displayId in pres) " · presentation" else "") +
                " · state " + stateName(d.state))
        }
        l("Separate glasses display", if (pres.isNotEmpty()) "yes (a presentation display is connected)" else "no (glasses absent, or mirroring this screen)")
        l("Glasses model / firmware", "not readable by this app")
        val usb = runCatching { getSystemService(UsbManager::class.java)?.deviceList?.values?.toList() }.getOrNull()
        when {
            usb == null -> l("USB devices", "not available on this device")
            usb.isEmpty() -> l("USB devices", "none reported to apps")
            else -> usb.forEach { u ->
                l("USB device", String.format(Locale.US, "vendor 0x%04x product 0x%04x", u.vendorId, u.productId) +
                    (runCatching { u.productName }.getOrNull()?.let { " \"$it\"" } ?: "") + (runCatching { u.manufacturerName }.getOrNull()?.let { " by \"$it\"" } ?: ""))
            }
        }

        h("RENDERING (this app)")
        val st = ArStatus.last
        l("Mode", when {
            st == null -> "AR Preview not opened since the app started"
            st.outputDisplay != null -> "separate display: ${st.outputDisplay}"
            st.fullScreen -> "mirror mode, full screen"
            else -> "phone screen (mirror mode shows it on the glasses)"
        })
        l("Background", "pure black (0,0,0): see-through only on additive optical displays")
        l("Stereo", if (AppPrefs.sideBySide) "side-by-side, 63 mm eye distance (glasses must be in SBS mode)" else "single image to both eyes")
        l("Calibration", AppPrefs.calibration.describe())
        l("GL renderer", GateRenderer.glRenderer?.let { "$it · ${GateRenderer.glVersion}" } ?: "no GL context created yet")
        l("Test view", testFps?.let { String.format(Locale.US, "drawing, %.0f frames/s (measured here)", it) } ?: "measuring…")
        st?.let {
            l("AR Preview frames", "${it.phoneFrames} on the phone" + (it.glassesFrames?.let { g -> ", $g on the glasses display" } ?: ""))
            l("Gates", "${it.gatesDrawn} of ${it.gatesTotal} drawn, ${it.gatesInView} in the view" + if (it.hiddenWhileMoving) " · HIDDEN (moving)" else "")
        }

        h("TRACKING")
        l("Glasses head tracking", "not used by this Android app (no public Android API for the Air 2 IMU)")
        l("World-locked gates", "no: needs 6DoF glasses and spatial anchors; the Air 2 is 3DoF")
        l("Spatial anchors", "not used (Beam Pro camera access does not provide them)")
        l("AR Preview mode", st?.tracking ?: ArPreview.Tracking.HEAD_RELATIVE.label)
        val rot = sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        l("Phone rotation sensor", rot?.let { "${it.name} (${it.vendor})" } ?: "none")
        val unity = runCatching { packageManager.getPackageInfo(ArPreviewActivity.UNITY_PACKAGE, 0) }.getOrNull()
        l("Unity viewer (3DoF)", unity?.let { "installed, version ${it.versionName}: uses the XREAL XR plugin (untested by this project)" } ?: "not installed")

        h("LOCATION AND COMPASS (Android)")
        l("Location permission", if (LocationHub.hasPermission(this@ArDiagnosticsActivity)) "granted" else "not granted")
        val fix = LocationHub.displayFix()
        if (fix == null) l("GPS", "no fix")
        else {
            val ageS = (SystemClock.elapsedRealtimeNanos() - fix.elapsedNanos) / 1e9
            l("GPS", String.format(Locale.US, "%.6f, %.6f · ±%s · %.0f s old", fix.lat, fix.lon, fix.accuracyM?.let { String.format(Locale.US, "%.0f m (68%%, as reported)", it) } ?: "accuracy not reported", ageS))
        }
        l("Compass sensor", compassSensorName ?: "none")
        l("Compass accuracy", compassAccuracy?.let { accuracyName(it) + " (as reported by Android)" } ?: "not reported yet")

        h("CURRENT AR VIEWPOINT")
        if (st == null) l("Viewpoint", "AR Preview not opened yet")
        else {
            l("As of", time(st.updatedMs))
            l("Course", st.courseName ?: "none")
            l("Viewpoint", (st.viewpointLabel ?: "none") + (st.viewpointLatLon?.let { " · $it" } ?: ""))
            l("Position source", if (st.viewpointFromGps) "GPS" + (st.gpsAccuracyM?.let { String.format(Locale.US, " ±%.0f m", it) } ?: "") else "map (course file)")
            l("Ground elevation", st.groundElevationM?.let { String.format(Locale.US, "%.1f m (lidar terrain, bare ground)", it) } ?: "unknown")
            l("View direction", (st.headingDeg?.let { String.format(Locale.US, "%.0f°", it) } ?: "?") + String.format(Locale.US, ", pitch %.0f° (set in the app, not measured)", st.pitchDeg))
        }

        h("TRANSPARENCY TEST (two poles)")
        l("AR Preview method", AppPrefs.glassesMethod.label + if (AppPrefs.glassesMethod == com.skigatehud.core.TransparencyTest.Method.GL_BLACK) " (default)" else " (confirmed by you)")
        val tt = AppPrefs.transparencyResults(this@ArDiagnosticsActivity)
        for (m in com.skigatehud.core.TransparencyTest.Method.values()) {
            val px = tt["${m.name}.pixels"]; val room = tt["${m.name}.room"]; val poles = tt["${m.name}.poles"]
            if (px == null && room == null && poles == null) { l(m.label, "not run"); continue }
            l(m.label, "room visible: ${room ?: "not answered"} · poles: ${poles ?: "not answered"} (your answers)" + (tt["${m.name}.display"]?.let { " · on $it" } ?: ""))
            px?.let { l("  rendered frame", "$it (read back by the app)") }
        }

        h("SEE-THROUGH CHECK (reported by you, not measured)")
        if (seeThrough.keys.none { k -> CHECKLIST.any { it.first == k } }) append("Not answered yet.\n")
        else {
            seeThrough["time"]?.toLongOrNull()?.let { l("Answered", DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))) }
            seeThrough["display"]?.let { l("For display", it) }
            seeThrough["sbs"]?.let { l("Side-by-side", if (it == "true") "on" else "off") }
            for ((k, _) in CHECKLIST) l(SHORT[k] ?: k, when (seeThrough[k]) { "pass" -> "yes"; "fail" -> "NO"; "unsure" -> "unsure"; else -> "not answered" })
        }
    }

    private fun stateName(s: Int) = when (s) { Display.STATE_ON -> "on"; Display.STATE_OFF -> "off"; Display.STATE_DOZE, Display.STATE_DOZE_SUSPEND -> "doze"; else -> "other ($s)" }

    private fun accuracyName(a: Int) = when (a) {
        SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> "high"
        SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> "medium"
        SensorManager.SENSOR_STATUS_ACCURACY_LOW -> "low"
        SensorManager.SENSOR_STATUS_UNRELIABLE -> "unreliable (calibrate: figure-8 motion)"
        else -> "unknown ($a)"
    }

    private fun copy() {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("AR diagnostics", reportText()))
        Toast.makeText(this, "Report copied.", Toast.LENGTH_SHORT).show()
    }

    override fun onSensorChanged(event: SensorEvent) = Unit
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) { compassAccuracy = accuracy; refresh() }

    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime(); val f = testGl.renderer?.frameCount ?: 0L
            if (lastFramesAt > 0 && now > lastFramesAt) testFps = (f - lastFrames) * 1000.0 / (now - lastFramesAt)
            lastFrames = f; lastFramesAt = now
            refresh()
            handler.postDelayed(this, 2000)
        }
    }

    override fun onResume() {
        super.onResume()
        testGl.onResume()
        val mag = sensors?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        compassSensorName = mag?.let { "${it.name} (${it.vendor})" }
        mag?.let { sensors?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        if (LocationHub.hasPermission(this)) LocationHub.acquire(this, this)
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        sensors?.unregisterListener(this)
        LocationHub.release(this)
        testGl.onPause()
        super.onPause()
    }

    companion object {
        /** The see-through checklist (docs/AR_HARDWARE.md §3). Answers are the user's own observations. */
        val CHECKLIST = listOf(
            "env" to "Through the glasses, is the real room / slope clearly visible behind the pattern?",
            "black" to "Are the black areas fully see-through (no grey glow or dark rectangle)?",
            "red" to "Is the red gate clearly visible?",
            "blue" to "In the AR Preview, are the blue gates clearly visible?",
            "opaque" to "Is there no opaque or tinted box around the picture?",
            "eyes" to "Closing one eye at a time, does each eye see the picture?",
            "fuse" to "Side-by-side 3D only: does the centre cross look like one cross?",
        )
        private val SHORT = mapOf("env" to "Real world visible", "black" to "Black transparent", "red" to "Red visible", "blue" to "Blue visible",
            "opaque" to "No opaque background", "eyes" to "Both eyes", "fuse" to "SBS cross fuses")
    }
}
