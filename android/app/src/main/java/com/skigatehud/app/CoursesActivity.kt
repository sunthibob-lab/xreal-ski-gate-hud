package com.skigatehud.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.core.geo.DemoData
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.Gpx
import com.skigatehud.core.gps.GpsFix
import java.util.Locale

/**
 * Gate course configuration. Courses are lists of geographic gate positions
 * (GPX waypoints), created from your position + a bearing, by standing at each
 * gate spot, from the labelled demo, or imported from GPX.
 */
class CoursesActivity : Activity(), LocationHub.Listener {

    private lateinit var list: LinearLayout
    private lateinit var title: TextView
    private lateinit var info: TextView
    private lateinit var gates: TextView
    private lateinit var status: TextView
    private val averager = com.skigatehud.core.geo.GateSurveyor(minSamples = SAMPLES, maxAccuracyM = 10.0)
    private var averaging = false
    private var averagingSince = 0L
    private var lastAveragedFix: GpsFix? = null
    private lateinit var orientation: OrientationTracker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        orientation = OrientationTracker(this)
        val pad = Ui.dp(this, 16)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.label(context, "COURSES"))
            addView(ScrollView(context).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(Ui.row(context,
                Ui.button(context, "DEMO COURSE") { createDemo() },
                Ui.button(context, "IMPORT GPX") { importGpx() }))
        }
        title = Ui.text(this, "", 22f, bold = true)
        info = Ui.text(this, "", 14f, R.color.hud_dim)
        gates = Ui.text(this, "", 13f, mono = true)
        status = Ui.text(this, "", 14f, R.color.hud_dim)
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, 0, 0)
            addView(title); addView(info)
            addView(ScrollView(context).apply { addView(gates); setBackgroundResource(R.drawable.card_bg); setPadding(pad / 2, pad / 2, pad / 2, pad / 2) },
                LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = pad / 2; bottomMargin = pad / 2 })
            addView(status)
            addView(Ui.row(context,
                Ui.button(context, "NEW FROM MY POSITION") { newFromPosition() },
                Ui.button(context, "ADD GATE AT MY POSITION") { startAveraging() },
                Ui.button(context, "REMOVE LAST GATE") { removeLast() }))
            addView(Ui.row(context,
                Ui.button(context, "VIEW IN 3D") { startActivity(Intent(context, CourseViewActivity::class.java)) },
                Ui.button(context, "EXPORT GPX") { exportGpx() },
                Ui.button(context, "DELETE") { deleteSelected() }))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(getColor(R.color.black))
            setPadding(pad, pad, pad, pad)
            addView(left, LinearLayout.LayoutParams(0, -1, 1f))
            addView(right, LinearLayout.LayoutParams(0, -1, 2f))
        })
        refresh()
    }

    override fun onResume() {
        super.onResume()
        Ui.hideSystemBars(this)
        orientation.displayRotation = Ui.displayRotation(this)
        orientation.start()
        LocationHub.addListener(this)
        if (LocationHub.hasPermission(this)) LocationHub.acquire(this, this)
        refresh()
    }

    override fun onPause() {
        orientation.stop()
        LocationHub.removeListener(this)
        LocationHub.release(this)
        averaging = false
        super.onPause()
    }

    override fun onLocationUpdate() {
        if (averaging) stepAveraging()
        updateStatus()
    }

    private fun refresh() {
        val files = Storage.listCourses(this)
        val selected = Storage.selectedCourseFile(this)
        list.removeAllViews()
        if (files.isEmpty()) list.addView(Ui.text(this, "No courses yet.", 14f, R.color.hud_dim))
        files.forEach { f ->
            val isSel = f == selected
            list.addView(Ui.text(this, (if (isSel) "▶ " else "   ") + (Storage.loadCourse(f)?.name ?: f.nameWithoutExtension), 16f, if (isSel) R.color.accent else R.color.hud_text, bold = isSel).apply {
                setPadding(0, Ui.dp(context, 10), 0, Ui.dp(context, 10))
                setOnClickListener { Storage.selectCourse(context, f); refresh() }
            })
        }
        val c = Storage.selectedCourse(this)
        if (c == null) {
            title.text = "No course selected"
            info.text = "Create a course from your position, or try the labelled DEMO course indoors."
            gates.text = ""
        } else {
            title.text = c.name
            info.text = String.format(Locale.US, "%d gates · %.0f m gate to gate · first gate %.6f, %.6f%s",
                c.gates.size, c.lengthM, c.gates.firstOrNull()?.point?.lat ?: 0.0, c.gates.firstOrNull()?.point?.lon ?: 0.0,
                if (c.name.startsWith(DemoData.PREFIX)) " · SAMPLE COORDINATES" else "")
            gates.text = c.gates.mapIndexed { i, g ->
                String.format(Locale.US, "G%-2d %-4s %10.6f %11.6f  w %.1f m  dir %3.0f°", i + 1, g.color.name, g.point.lat, g.point.lon, g.widthM, c.directionDeg(i))
            }.joinToString("\n")
        }
        updateStatus()
    }

    private fun updateStatus() {
        if (averaging) return
        val q = LocationHub.quality()
        status.text = if (!LocationHub.hasPermission(this)) getString(R.string.dash_need_permission)
            else "GPS ${q.level.label}${q.accuracyM?.let { String.format(Locale.US, " ±%.0f m", it) } ?: ""} · ${q.message}" +
                (if (orientation.ready) String.format(Locale.US, " · compass %.0f°", orientation.headingDeg()) else "")
        status.setTextColor(getColor(if (q.usable) R.color.hud_dim else R.color.bad))
    }

    private fun saveAndSelect(c: GeoCourse) {
        val f = Storage.saveCourse(this, c)
        Storage.selectCourse(this, f)
        Log.i(LocationHub.TAG, "course saved ${f.name} gates=${c.gates.size}")
        refresh()
    }

    private fun createDemo() = saveAndSelect(DemoData.course())

    // ---- create from position + bearing ----

    private fun newFromPosition() {
        if (!LocationHub.hasPermission(this)) { Ui.requestLocation(this); return }
        val q = LocationHub.quality()
        val fix = LocationHub.lastFix
        if (!q.usable || fix == null) { toast("Need a GPS fix with ±${com.skigatehud.core.gps.GpsQuality.USABLE_M.toInt()} m or better. Current: ${q.level.label}"); return }
        val heading = if (orientation.ready) orientation.headingDeg() else 180.0
        val fields = linkedMapOf(
            "Name" to "Course ${java.text.SimpleDateFormat("MMdd-HHmm", Locale.US).format(java.util.Date())}",
            "Fall-line bearing (° from north; device heading now)" to String.format(Locale.US, "%.0f", heading),
            "Number of gates (1-99)" to "10", "Gate spacing (m)" to "20", "Zig-zag offset (m)" to "3", "Gate width (m)" to "4",
        )
        val edits = fields.mapValues { (k, v) -> EditText(this).apply {
            setText(v); setSingleLine(); setTextColor(getColor(R.color.hud_text)); hint = k
            if (k != "Name") inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        } }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(context, 20), 0, Ui.dp(context, 20), 0)
            edits.forEach { (k, e) -> addView(Ui.text(context, k, 12f, R.color.hud_dim)); addView(e) }
        }
        AlertDialog.Builder(this)
            .setTitle("New course from your position")
            .setMessage("Gate 1 starts one spacing from where you stand, down the bearing. GPS ±${q.accuracyM?.toInt()} m.")
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("CREATE") { _, _ ->
                val v = edits.values.map { it.text.toString().trim() }
                try {
                    saveAndSelect(GeoCourse.generate(v[0].ifEmpty { "Course" }, fix.point.copy(altM = null), v[1].toDouble(),
                        v[2].toDouble().toInt(), v[3].toDouble(), v[4].toDouble(), v[5].toDouble()))
                } catch (e: IllegalArgumentException) { toast(e.message ?: "Invalid value") }
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    // ---- add gate by standing at the spot ----

    private fun startAveraging() {
        if (!LocationHub.hasPermission(this)) { Ui.requestLocation(this); return }
        averager.reset(); lastAveragedFix = null
        averaging = true; averagingSince = SystemClock.elapsedRealtime()
        status.setTextColor(getColor(R.color.warn))
        status.text = "Stand still at the gate spot: averaging GPS 0/$SAMPLES…"
    }

    private fun stepAveraging() {
        val fix = LocationHub.lastFix
        if (fix != null && fix !== lastAveragedFix && LocationHub.quality().fixAgeS?.let { it < 2 } == true) {
            lastAveragedFix = fix
            averager.add(fix, LocationHub.recorder.lastSpeed.mps ?: 0.0)
        }
        val res = averager.result()
        when {
            res != null -> {
                averaging = false
                val (p, survey) = res
                val base = Storage.selectedCourse(this)?.takeUnless { it.name.startsWith(DemoData.PREFIX) }
                    ?: GeoCourse("My course ${java.text.SimpleDateFormat("MMdd-HHmm", Locale.US).format(java.util.Date())}", emptyList())
                saveAndSelect(base.withGate(p, source = com.skigatehud.core.geo.GateSource.SURVEYED, survey = survey))
                toast(String.format(Locale.US, "Gate %d surveyed (±%.1f m%s)", base.gates.size + 1, survey.uncertaintyM, if (survey.verified) ", verified" else ", low accuracy"))
            }
            SystemClock.elapsedRealtime() - averagingSince > 120_000 -> {
                averaging = false
                toast("Could not get $SAMPLES fixes better than ±10 m while still. Gate not added.")
            }
            else -> status.text = "Stand still at the gate spot: averaging GPS ${averager.count}/$SAMPLES (need ±10 m or better)…"
        }
    }

    private fun removeLast() {
        val f = Storage.selectedCourseFile(this) ?: return
        val c = Storage.loadCourse(f) ?: return
        if (c.gates.isEmpty()) return
        f.writeText(Gpx.writeCourse(c.withoutLastGate()))
        refresh()
    }

    private fun deleteSelected() {
        val f = Storage.selectedCourseFile(this) ?: return
        AlertDialog.Builder(this).setTitle("Delete ${f.nameWithoutExtension}?")
            .setPositiveButton("DELETE") { _, _ -> f.delete(); Storage.selectCourse(this, Storage.listCourses(this).firstOrNull()); refresh() }
            .setNegativeButton("CANCEL", null).show()
    }

    // ---- GPX import / export (Storage Access Framework: no extra permissions) ----

    private fun importGpx() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
    }, REQ_IMPORT)

    private fun exportGpx() {
        val c = Storage.selectedCourse(this) ?: return
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "application/gpx+xml"; putExtra(Intent.EXTRA_TITLE, "${c.name}.gpx")
        }, REQ_EXPORT)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        try {
            when (requestCode) {
                REQ_IMPORT -> {
                    val content = contentResolver.openInputStream(uri)!!.use { Gpx.read(it, "Imported course") }
                    val c = content.course ?: run { toast("No gate waypoints in that GPX file."); return }
                    saveAndSelect(c); toast("Imported ${c.gates.size} gates")
                }
                REQ_EXPORT -> {
                    val c = Storage.selectedCourse(this) ?: return
                    contentResolver.openOutputStream(uri)!!.use { it.write(Gpx.writeCourse(c).toByteArray()) }
                    toast("Exported ${c.name}")
                }
            }
        } catch (e: Exception) {
            toast("GPX error: ${e.message}")
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    companion object {
        private const val SAMPLES = com.skigatehud.core.geo.GateSurveyor.MIN_SAMPLES
        private const val REQ_IMPORT = 11
        private const val REQ_EXPORT = 12
    }
}
