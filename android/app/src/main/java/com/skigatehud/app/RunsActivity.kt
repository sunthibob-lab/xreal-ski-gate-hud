package com.skigatehud.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.skigatehud.app.gps.Storage
import com.skigatehud.core.HudFormat
import com.skigatehud.core.geo.DemoData
import com.skigatehud.core.geo.Gpx
import com.skigatehud.core.gps.RunStats
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Recorded and imported runs. Tap one for statistics, map and 3D replay. */
class RunsActivity : Activity() {
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = Ui.dp(this, 16)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.black)); setPadding(pad, pad, pad, pad)
            addView(Ui.text(context, "RUNS", 22f, bold = true))
            addView(ScrollView(context).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(Ui.row(context,
                Ui.button(context, "IMPORT GPX") { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }, REQ_IMPORT) },
                Ui.button(context, "CREATE DEMO RUN (SIMULATED)") { createDemo() },
                Ui.button(context, "BACK") { finish() }))
        })
    }

    override fun onResume() { super.onResume(); Ui.hideSystemBars(this); refresh() }

    private fun refresh() {
        list.removeAllViews()
        val files = Storage.listRuns(this)
        if (files.isEmpty()) list.addView(Ui.text(this, getString(R.string.runs_empty), 15f, R.color.hud_dim))
        val fmt = SimpleDateFormat("EEE d MMM yyyy HH:mm", Locale.getDefault())
        for (f in files) {
            val run = runCatching { Storage.load(f).run }.getOrNull() ?: continue
            val s = RunStats.of(run)
            val demo = run.name.startsWith(DemoData.PREFIX)
            val line = String.format(Locale.US, "%s   %s · %s · max %s km/h%s%s", fmt.format(Date(run.startTimeMs)),
                Ui.distance(s.distanceM), HudFormat.time(s.durationSeconds), s.maxSpeedKmh?.let { "%.0f".format(Locale.US, it) } ?: "--",
                if (demo) " · SIMULATED" else "", if (s.lowConfidence && !demo) " · LOW GPS QUALITY" else "")
            list.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.card_bg)
                setPadding(Ui.dp(context, 14), Ui.dp(context, 10), Ui.dp(context, 14), Ui.dp(context, 10))
                addView(Ui.text(context, run.name, 16f, if (demo) R.color.warn else R.color.hud_text, bold = true))
                addView(Ui.text(context, line, 13f, R.color.hud_dim, mono = true))
                setOnClickListener { startActivity(Intent(context, RunDetailActivity::class.java).putExtra(RunDetailActivity.EXTRA_FILE, f.absolutePath)) }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(this@RunsActivity, 8) })
        }
    }

    private fun createDemo() {
        val course = Storage.selectedCourse(this)?.takeIf { it.name.startsWith(DemoData.PREFIX) } ?: DemoData.course().also {
            Storage.selectCourse(this, Storage.saveCourse(this, it))
        }
        Storage.saveRun(this, DemoData.run(course, System.currentTimeMillis()), course)
        refresh()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != REQ_IMPORT || resultCode != RESULT_OK) return
        try {
            val content = contentResolver.openInputStream(uri)!!.use { Gpx.read(it, "Imported run") }
            val run = content.run ?: run { Toast.makeText(this, "No track in that GPX file.", Toast.LENGTH_LONG).show(); return }
            Storage.saveRun(this, run, content.course)
            refresh()
        } catch (e: Exception) {
            Toast.makeText(this, "GPX error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    companion object { private const val REQ_IMPORT = 21 }
}
