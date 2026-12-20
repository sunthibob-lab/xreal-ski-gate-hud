package com.skigatehud.app.indoor

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import com.skigatehud.app.R
import com.skigatehud.app.Ui
import com.skigatehud.app.ui.ProgressChartView
import com.skigatehud.app.ui.Segmented
import com.skigatehud.app.ui.Style
import com.skigatehud.app.ui.pill
import com.skigatehud.app.ui.stat
import com.skigatehud.core.indoor.TrainingLog
import com.skigatehud.core.indoor.TrainingProfiles
import com.skigatehud.core.indoor.TrainingProgress
import java.util.Locale

/**
 * Logged sessions, a review of goals and notes, and progress charts. Every value comes from
 * what the skier typed after a session; sessions without a value are left out of that chart
 * and counted, never filled in.
 */
class SessionHistoryActivity : Activity() {
    companion object {
        const val EXTRA_TAB = "indoor_tab"
        const val TAB_SESSIONS = 0
        const val TAB_REVIEW = 1
        const val TAB_PROGRESS = 2
    }

    private var tab = TAB_SESSIONS
    private lateinit var body: LinearLayout
    private lateinit var tabs: Segmented

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tab = intent.getIntExtra(EXTRA_TAB, TAB_SESSIONS).coerceIn(0, 2)
        val (scroll, col) = IndoorUi.page(this, "Your training", "Sessions, goals and progress from what you logged.")
        tabs = Segmented(this, listOf("Sessions", "Review", "Progress")) { i -> tab = i; render() }
        tabs.view.id = R.id.indoorHistoryTabs
        col.addView(tabs.view, IndoorUi.lp(this, 16))
        body = Style.vbox(this)
        col.addView(body, IndoorUi.lp(this, 14))
        scroll.setBackgroundColor(Style.BG)
        setContentView(scroll)
    }

    override fun onResume() { super.onResume(); Ui.hideSystemBars(this); tabs.select(tab); render() }

    private fun render() {
        body.removeAllViews()
        val log = IndoorStore.load(this)
        when (tab) {
            TAB_SESSIONS -> sessions(log)
            TAB_REVIEW -> review(log)
            else -> progress(log)
        }
    }

    private fun sessions(log: TrainingLog) {
        val ctx = this
        body.addView(Style.hbox(this).apply {
            addView(Style.text(ctx, "${log.sessions.size} session" + (if (log.sessions.size == 1) "" else "s"), 20f, Style.TEXT, Style.CONDENSED), LinearLayout.LayoutParams(0, -2, 1f))
            addView(Style.button(ctx, "Log a session", R.drawable.ic_add, Style.Kind.PRIMARY, 50) {
                startActivity(Intent(ctx, SessionLogActivity::class.java))
            }.apply { id = R.id.btnHistoryLog })
        })
        val list = log.sessionsNewestFirst
        if (list.isEmpty()) body.addView(IndoorUi.emptyNote(this, "Nothing logged yet. After a session, tap “Log a session”."), IndoorUi.lp(this, 12))
        list.chunked(2).forEach { pair ->
            val cards = pair.map { s -> IndoorUi.sessionCard(ctx, s) { open(s.id) } }.toMutableList()
            if (cards.size == 1) cards += android.view.View(ctx)
            body.addView(IndoorUi.row(ctx, *cards.toTypedArray()), IndoorUi.lp(ctx, 10))
        }
    }

    private fun open(id: String) = startActivity(Intent(this, SessionLogActivity::class.java).putExtra(SessionLogActivity.EXTRA_SESSION_ID, id))

    private fun review(log: TrainingLog) {
        val ctx = this
        val p = TrainingProgress.of(log.sessions, System.currentTimeMillis())
        body.addView(Style.card(this, 16).apply {
            id = R.id.indoorReviewSummary
            addView(Style.hbox(ctx).apply {
                fun s(c: String, v: String, col: Int = Style.TEXT) = addView(Style.stat(ctx, c, v, col, 26f), LinearLayout.LayoutParams(0, -2, 1f))
                s("Goals met", if (p.goalsReviewed > 0) "${p.goalsAchieved} of ${p.goalsReviewed}" else "—", Style.GREEN)
                s("Sessions", p.sessions.toString())
                s("Focus areas", p.perProfile.size.toString(), IndoorUi.BLUE)
            })
            addView(Style.text(ctx, "Counts of goals you rated after sessions; unrated goals are not counted.", 13f, Style.FAINT), IndoorUi.lp(ctx, 8))
        })

        // Per profile.
        if (p.perProfile.isNotEmpty()) body.addView(Style.card(this, 16).apply {
            addView(IndoorUi.sectionTitle(ctx, "Sessions by focus"))
            val max = p.perProfile.values.maxOrNull() ?: 1
            p.perProfile.entries.sortedByDescending { it.value }.forEach { (id, n) ->
                val accent = IndoorUi.profileAccent(id)
                addView(Style.hbox(ctx).apply {
                    addView(Style.text(ctx, TrainingProfiles.byId(id)?.title ?: id, 15f, Style.TEXT), LinearLayout.LayoutParams(Style.dp(ctx, 170), -2))
                    addView(android.view.View(ctx).apply { background = Style.rounded(accent, 4f, ctx) },
                        LinearLayout.LayoutParams(0, Style.dp(ctx, 12), n.toFloat() / max * 0.85f + 0.05f))
                    addView(android.view.View(ctx), LinearLayout.LayoutParams(0, 1, 1f - (n.toFloat() / max * 0.85f + 0.05f)))
                    addView(Style.text(ctx, "$n", 16f, Style.TEXT, Style.CONDENSED), LinearLayout.LayoutParams(Style.dp(ctx, 36), -2).apply { marginStart = Style.dp(ctx, 8) })
                }, IndoorUi.lp(ctx, 8))
            }
        }, IndoorUi.lp(this, 12))

        // Notes from the latest sessions.
        val recent = log.sessionsNewestFirst.take(8)
        fun notesCard(title: String, accent: Int, pick: (com.skigatehud.core.indoor.TrainingSession) -> String, id: Int) = IndoorUi.accentCard(ctx, accent, 16).apply {
            this.id = id
            addView(IndoorUi.sectionTitle(ctx, title))
            val items = recent.filter { pick(it).isNotBlank() }.take(5)
            if (items.isEmpty()) addView(Style.text(ctx, "Nothing written yet.", 14f, Style.FAINT), IndoorUi.lp(ctx, 6))
            items.forEach { s ->
                addView(Style.vbox(ctx).apply {
                    addView(Style.caption(ctx, IndoorUi.date(s.dateMs) + " · " + (TrainingProfiles.byId(s.profileId)?.title ?: "")))
                    addView(Style.text(ctx, pick(s), 15f, Style.TEXT))
                    isClickable = true; setOnClickListener { open(s.id) }
                }, IndoorUi.lp(ctx, 10))
            }
        }
        body.addView(IndoorUi.row(this,
            notesCard("Instructor feedback", IndoorUi.BLUE, { it.instructorFeedback }, R.id.indoorReviewFeedback),
            notesCard("Needs improvement", IndoorUi.RED, { it.needsImprovement }, R.id.indoorReviewImprove),
            notesCard("Went well", Style.GREEN, { it.wentWell }, R.id.indoorReviewWell)), IndoorUi.lp(this, 12))

        // Goals still open.
        val open = recent.flatMap { s -> s.goals.filter { it.achieved == false }.map { s to it } }.take(8)
        body.addView(Style.card(this, 16).apply {
            addView(IndoorUi.sectionTitle(ctx, "Goals to carry forward", "Goals you marked “not yet” in recent sessions."))
            if (open.isEmpty()) addView(Style.text(ctx, "None.", 14f, Style.FAINT), IndoorUi.lp(ctx, 6))
            open.forEach { (s, g) ->
                addView(Style.hbox(ctx).apply {
                    addView(Style.pill(ctx, "NOT YET", Style.YELLOW))
                    addView(Style.text(ctx, g.text, 15f, Style.TEXT), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 10) })
                    addView(Style.text(ctx, IndoorUi.date(s.dateMs), 13f, Style.DIM))
                }, IndoorUi.lp(ctx, 8))
            }
        }, IndoorUi.lp(this, 12))
    }

    private fun progress(log: TrainingLog) {
        val ctx = this
        val p = TrainingProgress.of(log.sessions, System.currentTimeMillis())
        body.addView(Style.text(this, "All values are what you entered after each session. The app does not measure speed, edge angle, turn radius or anything else on the indoor slope.",
            14f, Style.YELLOW).apply { id = R.id.indoorProgressNote })
        fun chart(title: String, note: String, pts: List<Pair<Long, Double>>, fmt: (Double) -> String, id: Int) = Style.card(ctx, 16).apply {
            this.id = id
            addView(IndoorUi.sectionTitle(ctx, title, note))
            addView(ProgressChartView(ctx).apply {
                points = pts; format = fmt; emptyText = "Nothing entered yet"
            }, LinearLayout.LayoutParams(-1, Style.dp(ctx, 150)).apply { topMargin = Style.dp(ctx, 10) })
        }
        fun missing(n: Int) = if (n == 0) "Entered by you" else "Entered by you · $n session" + (if (n == 1) "" else "s") + " left blank, not shown"
        body.addView(IndoorUi.row(this,
            chart("Minutes per session", missing(p.sessionsWithoutDuration), p.minutesSeries, { "%.0f".format(Locale.US, it) }, R.id.indoorChartMinutes),
            chart("Repetitions per session", missing(p.sessionsWithoutRepetitions), p.repetitionsSeries, { "%.0f".format(Locale.US, it) }, R.id.indoorChartReps)), IndoorUi.lp(this, 12))
        val weeks = p.sessionsPerWeek.map { (t, n) -> t to n.toDouble() }.takeIf { w -> w.any { it.second > 0 } } ?: emptyList()
        body.addView(IndoorUi.row(this,
            chart("How it felt (1–5)", "Your own rating", p.feelingSeries, { "%.0f".format(Locale.US, it) }, R.id.indoorChartFeeling),
            chart("Sessions per week", "Last ${TrainingProgress.WEEKS} weeks, Monday to Sunday", weeks, { "%.0f".format(Locale.US, it) }, R.id.indoorChartWeeks)), IndoorUi.lp(this, 12))
        body.addView(Style.card(this, 16).apply {
            addView(Style.hbox(ctx).apply {
                fun s(c: String, v: String) = addView(Style.stat(ctx, c, v, Style.TEXT, 24f), LinearLayout.LayoutParams(0, -2, 1f))
                s("Total minutes entered", if (p.sessions > p.sessionsWithoutDuration) p.totalMinutes.toString() else "—")
                s("Total repetitions entered", if (p.sessions > p.sessionsWithoutRepetitions) p.totalRepetitions.toString() else "—")
                s("Goals met", if (p.goalsReviewed > 0) "${p.goalsAchieved}/${p.goalsReviewed}" else "—")
            })
        }, IndoorUi.lp(this, 12))
    }
}
