package com.skigatehud.app.indoor

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.skigatehud.app.R
import com.skigatehud.app.ui.SectionActivity
import com.skigatehud.app.ui.Style
import com.skigatehud.app.ui.stat
import com.skigatehud.core.indoor.AlpineFactory
import com.skigatehud.core.indoor.TrainingLog
import com.skigatehud.core.indoor.TrainingProfiles
import com.skigatehud.core.indoor.TrainingProgress

/**
 * ALPINE FACTORY TRAINING dashboard. Everything here is for before or after a session on the
 * facility's revolving slope: planning, logging what you and your instructor noted, and
 * looking at virtual courses. Nothing is measured; every number is one you typed.
 */
class AlpineFactoryActivity : SectionActivity() {
    override val section = Section.INDOOR

    private lateinit var activeBox: LinearLayout
    private lateinit var recentBox: LinearLayout
    private lateinit var statsBox: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ctx = this
        val col = Style.vbox(this).apply { val p = Style.dp(ctx, 20); setPadding(p, Style.dp(ctx, 16), p, Style.dp(ctx, 28)) }

        // ---- hero ----
        val hero = Style.heroCard(this, Color.parseColor("#3A1424"), Color.parseColor("#0F1C3A"), 20).apply {
            addView(Style.hbox(ctx).apply {
                addView(IndoorUi.brandMark(ctx), LinearLayout.LayoutParams(0, -2, 1f))
                addView(Style.text(ctx, "‹ Home", 15f, Style.ACCENT, Style.MEDIUM).apply {
                    id = R.id.btnIndoorBack; val p = Style.dp(ctx, 6); setPadding(p, p, p, p)
                    setOnClickListener { go(Section.HOME) }
                })
            })
            addView(Style.text(ctx, "ALPINE FACTORY\nTRAINING", 34f, Style.TEXT, Style.CONDENSED).apply { letterSpacing = 0.02f; setLineSpacing(0f, 0.92f) },
                IndoorUi.lp(ctx, 8))
            addView(Style.text(ctx, "${AlpineFactory.NAME} · ${AlpineFactory.PLACE} · indoor revolving ski slope", 15f, Style.alpha(Style.TEXT, 210)), IndoorUi.lp(ctx, 6))
            statsBox = Style.hbox(ctx)
            addView(statsBox, IndoorUi.lp(ctx, 16))
        }
        col.addView(hero)
        col.addView(IndoorUi.ruleBanner(this), IndoorUi.lp(this, 12))

        // ---- six actions ----
        col.addView(IndoorUi.sectionTitle(this, "Train", "Plan before you go in, log after you come out."), IndoorUi.lp(this, 20))
        val actions = listOf(
            Action("Start a training log", "Plan today's session: focus, goals, checklist", R.drawable.ic_add, IndoorUi.RED, R.id.btnIndoorStart) { open(SessionPrepActivity::class.java) },
            Action("Choose a training focus", "Seven focus profiles with editable goals", R.drawable.ic_target, IndoorUi.BLUE, R.id.btnIndoorFocus) { open(TrainingProfilesActivity::class.java) },
            Action("View previous sessions", "Every session you logged", R.drawable.ic_list, IndoorUi.BLUE, R.id.btnIndoorSessions) { history(SessionHistoryActivity.TAB_SESSIONS) },
            Action("Review performance", "Goals, instructor feedback, what to work on", R.drawable.ic_trophy, IndoorUi.RED, R.id.btnIndoorReview) { history(SessionHistoryActivity.TAB_REVIEW) },
            Action("Prepare a training course", "Virtual red/blue gate course in 3D", R.drawable.ic_flag, IndoorUi.RED, R.id.btnIndoorCourse) { open(IndoorCourseActivity::class.java) },
            Action("View training progress", "Charts of what you entered", R.drawable.ic_chart, IndoorUi.BLUE, R.id.btnIndoorProgress) { history(SessionHistoryActivity.TAB_PROGRESS) },
        )
        actions.chunked(3).forEach { row ->
            col.addView(IndoorUi.row(this, *row.map { actionTile(it) }.toTypedArray()), IndoorUi.lp(this, 12))
        }

        // ---- active plan, recent sessions ----
        activeBox = Style.vbox(this)
        col.addView(activeBox, IndoorUi.lp(this, 20))
        col.addView(Style.sectionHeader(this, "Recent sessions", "All ›") { history(SessionHistoryActivity.TAB_SESSIONS) }, IndoorUi.lp(this, 20))
        recentBox = Style.vbox(this)
        col.addView(recentBox, IndoorUi.lp(this, 8))

        // ---- facility + equipment integration ----
        val facility = Style.card(this, 16).apply {
            addView(Style.sectionHeader(ctx, "About the facility"))
            for (f in AlpineFactory.FACTS) addView(Style.text(ctx, "•  $f", 14.5f, Style.DIM), IndoorUi.lp(ctx, 6))
            addView(Style.text(ctx, AlpineFactory.WEBSITE, 14f, Style.ACCENT), IndoorUi.lp(ctx, 8))
        }
        val integration = Style.card(this, 16).apply {
            id = R.id.indoorIntegration
            addView(Style.sectionHeader(ctx, "Slope equipment"))
            addView(Style.text(ctx, AlpineFactory.INTEGRATION.label, 17f, Style.YELLOW, Style.CONDENSED), IndoorUi.lp(ctx, 6))
            addView(Style.text(ctx, "No public data interface for the slope was found, so the app reads nothing from it and never connects to, controls or changes it. Speed and pitch are set by staff. A link would need all of:", 14f, Style.DIM), IndoorUi.lp(ctx, 6))
            for (c in AlpineFactory.INTEGRATION_CONDITIONS) addView(Style.text(ctx, "•  $c", 14f, Style.DIM), IndoorUi.lp(ctx, 4))
        }
        col.addView(IndoorUi.row(this, facility, integration), IndoorUi.lp(this, 20))

        setSectionContent(ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(col) })
    }

    override fun onResume() {
        super.onResume()
        render(IndoorStore.load(this))
    }

    private fun render(log: TrainingLog) {
        val ctx = this
        val p = TrainingProgress.of(log.sessions, System.currentTimeMillis())
        val courses = IndoorStore.listCourses(this).size
        statsBox.removeAllViews()
        fun s(cap: String, v: String, c: Int = Style.TEXT) = statsBox.addView(Style.stat(ctx, cap, v, c, 26f), LinearLayout.LayoutParams(0, -2, 1f))
        s("Sessions logged", p.sessions.toString())
        s("Minutes entered", if (p.sessions - p.sessionsWithoutDuration > 0) p.totalMinutes.toString() else "—")
        s("Goals met", if (p.goalsReviewed > 0) "${p.goalsAchieved}/${p.goalsReviewed}" else "—", Style.GREEN)
        s("Virtual courses", courses.toString(), IndoorUi.BLUE)

        activeBox.removeAllViews()
        val plan = log.activePlan
        if (plan != null) {
            val prof = TrainingProfiles.byId(plan.profileId)
            val course = IndoorStore.courseFile(this, plan.courseFile)?.let { IndoorStore.loadCourse(it) }
            activeBox.addView(IndoorUi.accentCard(this, IndoorUi.profileAccent(plan.profileId), 18).apply {
                id = R.id.indoorActivePlan
                addView(Style.caption(ctx, "Planned session · ${IndoorUi.dateTime(plan.createdMs)}"))
                addView(Style.text(ctx, prof?.title ?: "Training", 24f, Style.TEXT, Style.CONDENSED), IndoorUi.lp(ctx, 4))
                val bits = buildList {
                    if (course != null) add("Course: ${course.name} (virtual)")
                    if (plan.goals.isNotEmpty()) add("${plan.goals.size} goal" + if (plan.goals.size == 1) "" else "s")
                    val done = plan.checklist.count { it.checked }
                    add("Checklist $done/${plan.checklist.size}")
                }
                addView(Style.text(ctx, bits.joinToString("  ·  "), 15f, Style.DIM), IndoorUi.lp(ctx, 4))
                plan.goals.take(3).forEach { addView(Style.text(ctx, "◦  $it", 15f, Style.TEXT), IndoorUi.lp(ctx, 4)) }
                addView(Style.hbox(ctx).apply {
                    addView(Style.button(ctx, "Edit plan", null, Style.Kind.SECONDARY, 52) { open(SessionPrepActivity::class.java) }.apply { id = R.id.btnIndoorEditPlan },
                        LinearLayout.LayoutParams(0, -2, 1f))
                    addView(Style.button(ctx, "Log this session (after)", R.drawable.ic_add, Style.Kind.PRIMARY, 52) { open(SessionLogActivity::class.java) }.apply { id = R.id.btnIndoorLogPlan },
                        LinearLayout.LayoutParams(0, -2, 1.4f).apply { marginStart = Style.dp(ctx, 10) })
                }, IndoorUi.lp(ctx, 14))
            })
        } else {
            activeBox.addView(Style.card(this, 16).apply {
                addView(Style.hbox(ctx).apply {
                    addView(Style.vbox(ctx).apply {
                        addView(Style.text(ctx, "No session planned", 19f, Style.TEXT, Style.CONDENSED))
                        addView(Style.text(ctx, "Plan one before you check in, or log a session you've just finished.", 14f, Style.DIM))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(Style.button(ctx, "Log a finished session", R.drawable.ic_add, Style.Kind.SECONDARY, 52) { open(SessionLogActivity::class.java) }.apply { id = R.id.btnIndoorLogPlan },
                        LinearLayout.LayoutParams(-2, -2).apply { marginStart = Style.dp(ctx, 10) })
                })
            })
        }

        recentBox.removeAllViews()
        val recent = log.sessionsNewestFirst.take(3)
        if (recent.isEmpty()) recentBox.addView(IndoorUi.emptyNote(this, "No sessions yet. After a session, tap “Start a training log” or “Log a finished session”."))
        recent.forEachIndexed { i, s ->
            recentBox.addView(IndoorUi.sessionCard(this, s) {
                startActivity(Intent(this, SessionLogActivity::class.java).putExtra(SessionLogActivity.EXTRA_SESSION_ID, s.id))
            }, IndoorUi.lp(this, if (i == 0) 0 else 10))
        }
    }

    private class Action(val title: String, val sub: String, val icon: Int, val accent: Int, val id: Int, val run: () -> Unit)

    private fun actionTile(a: Action): View {
        val ctx = this
        return IndoorUi.accentCard(this, a.accent, 16).apply {
            id = a.id; isClickable = true; contentDescription = a.title
            setOnClickListener { a.run() }
            minimumHeight = Style.dp(ctx, 112)
            addView(ImageView(ctx).apply {
                setImageResource(a.icon); setColorFilter(a.accent)
            }, LinearLayout.LayoutParams(Style.dp(ctx, 30), Style.dp(ctx, 30)))
            addView(Style.text(ctx, a.title, 19f, Style.TEXT, Style.CONDENSED), IndoorUi.lp(ctx, 8))
            addView(Style.text(ctx, a.sub, 13.5f, Style.DIM), IndoorUi.lp(ctx, 2))
        }
    }

    private fun open(cls: Class<*>) = startActivity(Intent(this, cls))
    private fun history(tab: Int) = startActivity(Intent(this, SessionHistoryActivity::class.java).putExtra(SessionHistoryActivity.EXTRA_TAB, tab))
}
