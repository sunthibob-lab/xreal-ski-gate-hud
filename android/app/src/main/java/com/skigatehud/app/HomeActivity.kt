package com.skigatehud.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import com.skigatehud.app.gps.LocationHub

/** V2 start screen: modes, safety notice and a live device capability check. */
class HomeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        findViewById<Button>(R.id.btnDashboard).setOnClickListener { startActivity(Intent(this, DashboardActivity::class.java)) }
        findViewById<Button>(R.id.btnCourses).setOnClickListener { startActivity(Intent(this, CoursesActivity::class.java)) }
        findViewById<Button>(R.id.btnCourseView).setOnClickListener { startActivity(Intent(this, CourseViewActivity::class.java)) }
        findViewById<Button>(R.id.btnRuns).setOnClickListener { startActivity(Intent(this, RunsActivity::class.java)) }
        findViewById<Button>(R.id.btnSimulation).setOnClickListener { startActivity(Intent(this, MainActivity::class.java)) }
        findViewById<Button>(R.id.btnCamera).setOnClickListener { startActivity(Intent(this, com.skigatehud.app.cam.CameraPlanActivity::class.java)) }
        findViewById<Button>(R.id.btnPermission).setOnClickListener { Ui.requestLocation(this) }
        if (!safetyShown) showSafety()
    }

    override fun onResume() {
        super.onResume()
        Ui.hideSystemBars(this)
        findViewById<Button>(R.id.btnPermission).isEnabled = !LocationHub.hasPermission(this)
        findViewById<TextView>(R.id.deviceCheck).text = deviceReport()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        onResume()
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
