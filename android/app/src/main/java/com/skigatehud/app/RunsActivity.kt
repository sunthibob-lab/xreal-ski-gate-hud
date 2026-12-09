package com.skigatehud.app

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.ui.ProgressChartView
import com.skigatehud.app.ui.SectionActivity
import com.skigatehud.app.ui.Style
import com.skigatehud.app.ui.pill
import com.skigatehud.core.HudFormat
import com.skigatehud.core.geo.DemoData
import com.skigatehud.core.geo.Gpx
import com.skigatehud.core.gps.PersonalBests
import com.skigatehud.core.gps.RunDelta
import com.skigatehud.core.gps.RunStats
import com.skigatehud.core.gps.RunSummary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Run History: every saved run as a card (date, hill, duration, max/avg speed, distance,
 * descent), personal bests, a progress chart, and a side-by-side comparison of two runs.
 * All numbers come from the recorded GPS points. Runs with poor GPS are labelled and left out
 * of bests and charts; simulated demo runs are labelled and left out too.
 */
class RunsActivity : SectionActivity() {
    override val section = Section.HISTORY

    private lateinit var list: LinearLayout
    private lateinit var panel: LinearLayout
    private lateinit var countText: TextView
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Loaded runs, newest first (id = file path). */
    var summaries: List<RunSummary> = emptyList()
        private set
    private var unreadable = 0
    /** Runs picked for comparison (at most two, oldest pick first). */
    val compare = ArrayList<String>()
    private var metric = Metric.MAX
    private var loading = false

    enum class Metric(val label: String, val unit: String, val of: (RunStats) -> Double?) {
        MAX("Max speed", "km/h", { it.maxSpeedKmh }),
        AVG("Avg speed", "km/h", { it.avgSpeedKmh }),
        DIST("Distance", "m", { it.distanceM.takeIf { d -> d > 0 } }),
        DESC("Descent", "m", { it.totalDescentM }),
    }

    private lateinit var summary: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ctx = this
        list = Style.vbox(this)
        panel = Style.vbox(this)
        summary = Style.hbox(this).apply { id = R.id.historySummary; gravity = Gravity.TOP }
        countText = Style.text(this, "", 15f, Style.DIM, Style.MEDIUM)
        val header = Style.hbox(this).apply {
            addView(Style.vbox(ctx).apply {
                addView(Style.title(ctx, "Run History"))
                addView(countText.apply { setPadding(0, Style.dp(ctx, 4), 0, 0) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(Style.button(ctx, "Import GPX", null, Style.Kind.QUIET, 48) { importGpx() }.apply { textSize = 15f }, LinearLayout.LayoutParams(-2, -2))
            addView(Style.button(ctx, "Create demo run (simulated)", null, Style.Kind.QUIET, 48) { createDemo() }.apply { textSize = 15f },
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = Style.dp(ctx, 8) })
        }
        val columns = Style.hbox(this).apply {
            gravity = Gravity.TOP
            addView(Style.vbox(ctx).apply {
                addView(Style.sectionHeader(ctx, "Previous runs"))
                addView(list, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 8) })
            }, LinearLayout.LayoutParams(0, -2, 1.2f))
            addView(panel, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 16) })
        }
        val pad = Style.dp(this, 20)
        setSectionContent(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(Style.vbox(ctx).apply {
                setPadding(pad, Style.dp(ctx, 16), pad, pad)
                addView(header)
                addView(summary, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 14) })
                addView(columns, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 18) })
            })
        })
    }

    /** Totals across real recordings: the sports-app headline row. */
    private fun renderSummary() {
        summary.removeAllViews()
        val real = real()
        val pb = PersonalBests.of(real)
        fun card(cap: String, v: String, sub: String, accent: Int = Style.TEXT) = Style.card(this, 14).apply {
            addView(Style.caption(context, cap))
            addView(Style.text(context, v, 26f, if (v == "--") Style.FAINT else accent, Style.CONDENSED).apply { setPadding(0, Style.dp(context, 6), 0, Style.dp(context, 4)) })
            addView(Style.text(context, sub, 13f, Style.DIM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        }
        val none = real.isEmpty()
        val items = listOf(
            card("Runs", real.size.toString(), if (summaries.size > real.size) "+${summaries.size - real.size} simulated, not counted" else "real recordings"),
            card("Top speed", pb.maxSpeed?.stats?.maxSpeedKmh?.let { "${fmt0(it)} km/h" } ?: "--", "personal best · GPS", Style.ACCENT),
            card("Distance", if (none) "--" else Ui.distance(real.sumOf { it.stats.distanceM }), "all runs, total"),
            card("Time", if (none) "--" else HudFormat.time(real.sumOf { it.stats.durationSeconds }), "recorded, total"),
        )
        items.forEachIndexed { i, v -> summary.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = Style.dp(this@RunsActivity, 10) }) }
    }

    override fun onResume() { super.onResume(); load() }

    override fun onDestroy() { io.shutdownNow(); super.onDestroy() }

    /** Reads the GPX files off the main thread; shows a spinner meanwhile. */
    fun load() {
        if (loading) return
        loading = true
        list.removeAllViews()
        list.addView(Style.hbox(this).apply {
            setPadding(0, Style.dp(context, 24), 0, 0); gravity = Gravity.CENTER
            addView(ProgressBar(context), LinearLayout.LayoutParams(Style.dp(context, 32), Style.dp(context, 32)))
            addView(Style.text(context, "Loading runs…", 16f, Style.DIM).apply { setPadding(Style.dp(context, 12), 0, 0, 0) })
        })
        val files = Storage.listRuns(this)
        val course = Storage.selectedCourse(this)
        io.execute {
            var bad = 0
            val loaded = ArrayList<Pair<String, com.skigatehud.core.gps.RecordedRun>>()
            val res = try {
                files.mapNotNull { f ->
                    val run = runCatching { Storage.load(f).run }.getOrNull()
                    if (run == null) { bad++; null } else { loaded += f.absolutePath to run; RunSummary.of(f.absolutePath, run) }
                }
            } catch (e: Exception) {
                android.util.Log.w(com.skigatehud.app.gps.LocationHub.TAG, "history load failed", e)
                main.post { if (!isDestroyed) showLoadError(e) }
                return@execute
            }
            main.post {
                if (isDestroyed) return@post
                loading = false
                summaries = res; unreadable = bad
                timesCourse = course
                courseTimes = course?.takeIf { it.gates.size >= 2 }?.let { c ->
                    com.skigatehud.core.geo.CourseTimes.of(c, loaded.filter { !it.second.name.startsWith(DemoData.PREFIX) })
                } ?: emptyList()
                compare.retainAll(res.map { it.id }.toSet())
                renderList(); renderPanel(); renderSummary()
            }
        }
    }

    private fun showLoadError(e: Exception) {
        loading = false
        list.removeAllViews()
        list.addView(Style.text(this, "Could not load your runs: ${e.message ?: e.javaClass.simpleName}", 16f, Style.RED))
        list.addView(Style.button(this, "Try again", null, Style.Kind.SECONDARY, 48) { load() })
    }

    /** Selected course and its best gate-1-to-last-gate times (GPS estimates). */
    var timesCourse: com.skigatehud.core.geo.GeoCourse? = null; private set
    var courseTimes: List<com.skigatehud.core.geo.CourseTimes.Entry> = emptyList(); private set

    private fun isDemo(r: RunSummary) = r.name.startsWith(DemoData.PREFIX)
    /** Runs that count for bests and progress: real recordings only. */
    private fun real() = summaries.filter { !isDemo(it) }

    private fun renderList() {
        list.removeAllViews()
        val n = summaries.size
        countText.text = (if (n == 1) "1 run" else "$n runs") + " · every number is from the recorded GPS points"
        if (unreadable > 0) list.addView(Style.text(this, "$unreadable file(s) could not be read and are not shown.", 14f, Style.RED))
        if (summaries.isEmpty()) {
            list.addView(Style.card(this, 18).apply {
                addView(Style.text(context, "No runs yet", 20f, Style.TEXT, Style.CONDENSED))
                addView(Style.text(context, "Start one with Quick Start on Home or Start run on Live Run. You can also import a GPX file.", 15f, Style.DIM).apply {
                    setPadding(0, Style.dp(context, 6), 0, 0)
                })
            })
            return
        }
        val dateFmt = SimpleDateFormat("EEE d MMM yyyy · HH:mm", Locale.getDefault())
        for (r in summaries) {
            val s = r.stats
            val picked = r.id in compare
            val card = Style.card(this, 14).apply {
                if (picked) background = Style.rounded(Style.SURFACE, 18f, context, Style.ACCENT, 2f)
                isClickable = true
                setOnClickListener { startActivity(Intent(context, RunDetailActivity::class.java).putExtra(RunDetailActivity.EXTRA_FILE, r.id)) }
            }
            val head = Style.hbox(this).apply {
                addView(Style.text(context, dateFmt.format(Date(r.startTimeMs)), 17f, Style.TEXT, Style.CONDENSED))
                val where = listOfNotNull(r.hill, r.courseName?.let { "course $it" }).joinToString(" · ")
                addView(Style.text(context, where, 14f, Style.DIM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(Style.dp(context, 10), 0, 0, 0) },
                    LinearLayout.LayoutParams(0, -2, 1f))
                if (isDemo(r)) addView(badge("SIMULATED", Style.YELLOW))
                else if (s.lowConfidence) addView(badge("LOW GPS", Style.RED))
                addView(Style.text(context, if (picked) "✓ Compare" else "Compare", 14f, if (picked) android.graphics.Color.WHITE else Style.DIM, Style.CONDENSED).apply {
                    val p = Style.dp(context, 12); setPadding(p, p * 2 / 3, p, p * 2 / 3)
                    background = if (picked) Style.rounded(Style.BLUE, 12f, context) else Style.rounded(Style.SURFACE2, 12f, context, Style.STROKE)
                    contentDescription = "Compare ${dateFmt.format(Date(r.startTimeMs))}"
                    setOnClickListener { toggleCompare(r.id) }
                }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = Style.dp(context, 8) })
            }
            card.addView(head)
            card.addView(Style.hbox(this).apply {
                setPadding(0, Style.dp(context, 8), 0, 0)
                stat(this, "Duration", HudFormat.time(s.durationSeconds))
                stat(this, "Max", s.maxSpeedKmh?.let { fmt0(it) + " km/h" } ?: "--")
                stat(this, "Avg", s.avgSpeedKmh?.let { fmt0(it) + " km/h" } ?: "--")
                stat(this, "Distance", Ui.distance(s.distanceM))
                stat(this, "Descent ≈", s.totalDescentM?.let { fmt0(it) + " m" } ?: "--")
            })
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Style.dp(this@RunsActivity, 10) })
        }
    }

    private fun badge(t: String, c: Int) = Style.pill(this, t, c).apply {
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = Style.dp(this@RunsActivity, 6) }
    }

    private fun stat(row: LinearLayout, cap: String, v: String) {
        row.addView(Style.vbox(this).apply {
            addView(Style.caption(context, cap))
            addView(Style.text(context, v, 17f, if (v == "--") Style.FAINT else Style.TEXT, Style.CONDENSED).apply { setPadding(0, Style.dp(context, 3), 0, 0) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
    }

    private fun fmt0(v: Double) = String.format(Locale.US, "%.0f", v)

    /** Adds or removes a run from the comparison (a third pick replaces the oldest). */
    fun toggleCompare(id: String) {
        if (!compare.remove(id)) { compare += id; while (compare.size > 2) compare.removeAt(0) }
        renderList(); renderPanel()
    }

    private fun renderPanel() {
        panel.removeAllViews()
        val pair = compare.mapNotNull { id -> summaries.find { it.id == id } }
        if (pair.size == 2) renderCompare(pair.sortedBy { it.startTimeMs }) else renderBests(pair.size == 1)
    }

    private fun heading(title: String, sub: String? = null) {
        panel.addView(Style.caption(this, title), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(this@RunsActivity, if (panel.childCount == 0) 4 else 16) })
        sub?.let { panel.addView(Style.text(this, it, 13f, Style.DIM).apply { setPadding(0, Style.dp(context, 4), 0, 0) }) }
    }

    private fun renderBests(onePicked: Boolean) {
        val real = real()
        val pb = PersonalBests.of(real)
        heading("Personal bests", if (pb.excluded > 0) "${pb.excluded} run(s) with poor GPS left out" else "From your recorded runs (demo runs left out)")
        fun best(cap: String, r: RunSummary?, v: (RunStats) -> Double?, unit: String) = Style.card(this, 10).apply {
            addView(Style.caption(context, cap))
            addView(Style.text(context, r?.let { v(it.stats) }?.let { "${fmt0(it)} $unit" } ?: "--", 24f, if (r == null) Style.FAINT else Style.GREEN, Style.CONDENSED).apply {
                setPadding(0, Style.dp(context, 4), 0, Style.dp(context, 2))
            })
            addView(Style.text(context, r?.let { SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(it.startTimeMs)) } ?: "No data", 12f, Style.DIM))
        }
        fun row(a: View, b: View) = Style.hbox(this).apply {
            addView(a, LinearLayout.LayoutParams(0, -2, 1f)); addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(context, 8) })
        }
        panel.addView(row(best("Top speed", pb.maxSpeed, { it.maxSpeedKmh }, "km/h"), best("Best average", pb.avgSpeed, { it.avgSpeedKmh }, "km/h")),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(this@RunsActivity, 8) })
        panel.addView(row(best("Longest run", pb.distance, { it.distanceM }, "m"), best("Most descent ≈", pb.descent, { it.totalDescentM }, "m")),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(this@RunsActivity, 8) })

        val tc = timesCourse
        heading("Course best times" + (tc?.let { " · ${it.name}" } ?: ""), when {
            tc == null -> "Select a course (Course Creator or Gate Editor) to see times on it."
            courseTimes.isEmpty() -> "No recorded run came near every gate of this course in order (within ${com.skigatehud.core.geo.CourseTrackComparison.NEAR_M.toInt()} m)."
            else -> "Gate 1 → gate ${tc.gates.size}, estimated from GPS (closest approach to each gate). ± is one GPS fix interval."
        })
        courseTimes.take(5).forEachIndexed { i, e ->
            panel.addView(Style.hbox(this).apply {
                addView(Style.text(context, "${i + 1}", 18f, if (i == 0) Style.GATE_RED else Style.DIM, Style.CONDENSED), LinearLayout.LayoutParams(Style.dp(context, 28), -2))
                addView(Style.text(context, e.describe(), 20f, if (i == 0) Style.GREEN else Style.TEXT, Style.CONDENSED), LinearLayout.LayoutParams(0, -2, 1f))
                addView(Style.text(context, SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date(e.startTimeMs)), 13f, Style.DIM))
                setPadding(0, Style.dp(context, 6), 0, 0)
            })
        }

        heading("Progress")
        panel.addView(Style.hbox(this).apply {
            for (m in Metric.values()) {
                addView(Style.text(context, m.label, 14f, if (m == metric) android.graphics.Color.WHITE else Style.DIM, Style.CONDENSED).apply {
                    val p = Style.dp(context, 12); setPadding(p, p * 2 / 3, p, p * 2 / 3)
                    background = Style.rounded(if (m == metric) Style.BLUE else Style.SURFACE2, 12f, context)
                    setOnClickListener { metric = m; renderPanel() }
                }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = Style.dp(context, 6) })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(this@RunsActivity, 8) })
        val chart = ProgressChartView(this).apply {
            points = PersonalBests.series(real, metric.of)
            format = { v -> fmt0(v) }
            emptyText = "Record runs to see your progress"
        }
        panel.addView(Style.card(this, 12).apply { addView(chart, LinearLayout.LayoutParams(-1, Style.dp(this@RunsActivity, 150))) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(this@RunsActivity, 8) })
        panel.addView(Style.text(this, "${metric.label} (${metric.unit}) per run, oldest → newest. Green = best.", 12f, Style.DIM))
        panel.addView(Style.text(this, if (onePicked) "Pick one more run to compare." else "Tap “Compare” on two runs to see them side by side.", 14f, Style.YELLOW).apply {
            setPadding(0, Style.dp(context, 12), 0, 0)
        })
    }

    private fun renderCompare(p: List<RunSummary>) {
        val (a, b) = p
        val d = RunDelta.of(a.stats, b.stats)
        val f = SimpleDateFormat("d MMM HH:mm", Locale.getDefault())
        heading("Compare", "Older run (A) → newer run (B). Change = B − A.")
        val table = Style.card(this, 12)
        fun line(cap: String, va: String, vb: String, delta: String, good: Boolean?) = Style.hbox(this).apply {
            setPadding(0, Style.dp(context, 6), 0, Style.dp(context, 6))
            addView(Style.text(context, cap, 14f, Style.DIM, Style.MEDIUM), LinearLayout.LayoutParams(0, -2, 1.2f))
            addView(Style.text(context, va, 16f, Style.TEXT, Style.CONDENSED), LinearLayout.LayoutParams(0, -2, 1f))
            addView(Style.text(context, vb, 16f, Style.TEXT, Style.CONDENSED), LinearLayout.LayoutParams(0, -2, 1f))
            addView(Style.text(context, delta, 16f, when (good) { true -> Style.GREEN; false -> Style.RED; null -> Style.DIM }, Style.CONDENSED).apply { gravity = Gravity.END },
                LinearLayout.LayoutParams(0, -2, 1f))
        }
        fun sign(v: Double, digits: Int = 0) = (if (v > 0) "+" else if (v < 0) "−" else "±") + String.format(Locale.US, "%.${digits}f", abs(v))
        table.addView(line("", "A · " + f.format(Date(a.startTimeMs)), "B · " + f.format(Date(b.startTimeMs)), "Change", null))
        table.addView(line("Duration", HudFormat.time(a.stats.durationSeconds), HudFormat.time(b.stats.durationSeconds), sign(d.durationS, 1) + " s", null))
        fun opt(v: Double?, u: String) = v?.let { "${fmt0(it)} $u" } ?: "--"
        table.addView(line("Max speed", opt(a.stats.maxSpeedKmh, "km/h"), opt(b.stats.maxSpeedKmh, "km/h"),
            d.maxSpeedKmh?.let { sign(it) + " km/h" } ?: "--", d.maxSpeedKmh?.let { if (abs(it) < 0.5) null else it > 0 }))
        table.addView(line("Avg speed", opt(a.stats.avgSpeedKmh, "km/h"), opt(b.stats.avgSpeedKmh, "km/h"),
            d.avgSpeedKmh?.let { sign(it) + " km/h" } ?: "--", d.avgSpeedKmh?.let { if (abs(it) < 0.5) null else it > 0 }))
        table.addView(line("Distance", Ui.distance(a.stats.distanceM), Ui.distance(b.stats.distanceM), sign(d.distanceM) + " m", null))
        table.addView(line("Descent ≈", opt(a.stats.totalDescentM, "m"), opt(b.stats.totalDescentM, "m"), d.descentM?.let { sign(it) + " m" } ?: "--", null))
        panel.addView(table, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(this@RunsActivity, 8) })
        // Simple visual comparison: A in blue, B in red, scaled to the larger of the two.
        val bars = Style.card(this, 12)
        fun bars(cap: String, va: Double?, vb: Double?, unit: String) {
            if (va == null || vb == null) return
            bars.addView(Style.caption(this, cap), LinearLayout.LayoutParams(-1, -2).apply { if (bars.childCount > 0) topMargin = Style.dp(this@RunsActivity, 10) })
            val m = maxOf(va, vb, 1e-6)
            for ((label, v, c) in listOf(Triple("A", va, Style.GATE_BLUE), Triple("B", vb, Style.GATE_RED))) {
                bars.addView(Style.hbox(this).apply {
                    setPadding(0, Style.dp(context, 4), 0, 0)
                    addView(Style.text(context, label, 14f, c, Style.CONDENSED), LinearLayout.LayoutParams(Style.dp(context, 18), -2))
                    addView(Style.hbox(context).apply {
                        addView(View(context).apply { background = Style.rounded(c, 5f, context) }, LinearLayout.LayoutParams(0, Style.dp(context, 10), (v / m).toFloat().coerceAtLeast(0.02f)))
                        addView(View(context), LinearLayout.LayoutParams(0, Style.dp(context, 10), (1 - v / m).toFloat().coerceAtLeast(0f)))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(Style.text(context, "${fmt0(v)} $unit", 14f, Style.TEXT, Style.CONDENSED).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(Style.dp(context, 76), -2))
                })
            }
        }
        bars("Max speed", a.stats.maxSpeedKmh, b.stats.maxSpeedKmh, "km/h")
        bars("Avg speed", a.stats.avgSpeedKmh, b.stats.avgSpeedKmh, "km/h")
        bars("Distance", a.stats.distanceM, b.stats.distanceM, "m")
        bars("Duration", a.stats.durationSeconds, b.stats.durationSeconds, "s")
        if (bars.childCount > 0) panel.addView(bars, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(this@RunsActivity, 8) })
        val notes = buildList {
            if (d.lowConfidence) add("One of these runs has poor GPS: the comparison is not reliable.")
            if (p.any { isDemo(it) }) add("Includes a simulated demo run.")
            if (a.courseName != b.courseName) add("Different courses: times are not directly comparable.")
            add("Speeds are from GPS (±); descent is from GPS altitude (estimate).")
        }
        notes.forEachIndexed { i, n ->
            panel.addView(Style.text(this, n, 13f, if (i < notes.size - 1) Style.YELLOW else Style.DIM).apply { setPadding(0, Style.dp(context, 8), 0, 0) })
        }
        panel.addView(Style.button(this, "Clear comparison", null, Style.Kind.QUIET, 48) { compare.clear(); renderList(); renderPanel() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(this@RunsActivity, 12) })
    }

    private fun createDemo() {
        val course = Storage.selectedCourse(this)?.takeIf { it.name.startsWith(DemoData.PREFIX) } ?: DemoData.course().also {
            Storage.selectCourse(this, Storage.saveCourse(this, it))
        }
        Storage.saveRun(this, DemoData.run(course, System.currentTimeMillis()), course)
        load()
    }

    private fun importGpx() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }, REQ_IMPORT)

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != REQ_IMPORT || resultCode != RESULT_OK) return
        try {
            val content = contentResolver.openInputStream(uri)!!.use { Gpx.read(it, "Imported run") }
            val run = content.run ?: run { Toast.makeText(this, "No track in that GPX file.", Toast.LENGTH_LONG).show(); return }
            Storage.saveRun(this, run, content.course)
            load()
        } catch (e: Exception) {
            Toast.makeText(this, "GPX error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val REQ_IMPORT = 21
    }
}
