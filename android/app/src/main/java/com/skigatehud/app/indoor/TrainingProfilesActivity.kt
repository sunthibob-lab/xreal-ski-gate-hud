package com.skigatehud.app.indoor

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.Toast
import com.skigatehud.app.R
import com.skigatehud.app.Ui
import com.skigatehud.app.ui.Style
import com.skigatehud.app.ui.pill
import com.skigatehud.core.indoor.FeedbackNote
import com.skigatehud.core.indoor.TrainingProfiles

/**
 * The seven training focus profiles. Descriptions and session outlines are suggestions; the
 * objectives are the skier's own, editable list, and the instructor's feedback is written down
 * here as it was given. Nothing here is coaching advice.
 */
class TrainingProfilesActivity : Activity() {
    companion object { const val EXTRA_PROFILE = "indoor_profile" }

    private var selected = TrainingProfiles.ALL.first().id
    private lateinit var list: LinearLayout
    private lateinit var detail: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.getStringExtra(EXTRA_PROFILE)?.let { if (TrainingProfiles.byId(it) != null) selected = it }
        val (scroll, col) = IndoorUi.page(this, "Training focus", "Pick what you want to work on. Goals are yours to edit; your instructor decides what is practised.")
        list = Style.vbox(this)
        detail = Style.vbox(this)
        col.addView(Style.hbox(this).apply {
            gravity = android.view.Gravity.TOP
            addView(list, LinearLayout.LayoutParams(0, -2, 0.8f))
            addView(detail, LinearLayout.LayoutParams(0, -2, 1.6f).apply { marginStart = Style.dp(context, 16) })
        }, IndoorUi.lp(this, 16))
        scroll.setBackgroundColor(Style.BG)
        setContentView(scroll)
        render()
    }

    override fun onResume() { super.onResume(); Ui.hideSystemBars(this) }

    private fun render() {
        val ctx = this
        val log = IndoorStore.load(this)
        list.removeAllViews()
        TrainingProfiles.ALL.forEachIndexed { i, p ->
            val on = p.id == selected
            val accent = if (p.redAccent) IndoorUi.RED else IndoorUi.BLUE
            list.addView(IndoorUi.accentCard(this, if (on) accent else Style.STROKE, 12).apply {
                isClickable = true; contentDescription = p.title; tag = "profile_${p.id}"
                if (on) background = Style.rounded(Style.blend(Style.SURFACE, accent, 0.22f), 18f, ctx, accent)
                setOnClickListener { selected = p.id; render() }
                addView(Style.text(ctx, p.title, 17f, if (on) Style.TEXT else Style.DIM, Style.CONDENSED))
                val n = log.sessions.count { it.profileId == p.id }
                addView(Style.text(ctx, if (n == 0) "No sessions yet" else "$n session" + (if (n == 1) "" else "s") + " logged", 12.5f, Style.FAINT))
            }, IndoorUi.lp(this, if (i == 0) 0 else 8))
        }

        val p = TrainingProfiles.byId(selected) ?: return
        val accent = if (p.redAccent) IndoorUi.RED else IndoorUi.BLUE
        val settings = log.settingsFor(p.id)
        detail.removeAllViews()
        detail.addView(IndoorUi.accentCard(this, accent, 18).apply {
            id = R.id.indoorProfileDetail
            addView(Style.text(ctx, p.title, 28f, Style.TEXT, Style.CONDENSED))
            addView(Style.text(ctx, p.description, 15.5f, Style.DIM), IndoorUi.lp(ctx, 6))
            addView(Style.text(ctx, TrainingProfiles.DISCLAIMER, 13f, Style.YELLOW), IndoorUi.lp(ctx, 10))
        })

        // Objectives: editable, one per line.
        val objectives = IndoorUi.field(this, "One goal per line", log.objectivesFor(p.id).joinToString("\n"), 5, R.id.indoorObjectives)
        detail.addView(Style.card(this, 16).apply {
            addView(Style.hbox(ctx).apply {
                addView(IndoorUi.sectionTitle(ctx, "Objectives", if (settings.objectives != null) "Your edited list" else "Suggested starting points; edit with your instructor"),
                    LinearLayout.LayoutParams(0, -2, 1f))
                if (settings.objectives != null) addView(Style.pill(ctx, "EDITED", Style.GREEN))
            })
            addView(objectives, IndoorUi.lp(ctx, 10))
            addView(Style.hbox(ctx).apply {
                addView(Style.button(ctx, "Save goals", null, Style.Kind.PRIMARY, 50) {
                    val lines = objectives.text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() }
                    IndoorStore.update(ctx) { it.withSettings(it.settingsFor(p.id).copy(objectives = lines)) }
                    Toast.makeText(ctx, "Goals saved", Toast.LENGTH_SHORT).show(); render()
                }.apply { id = R.id.btnIndoorSaveObjectives }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(Style.button(ctx, "Reset to suggested", null, Style.Kind.QUIET, 50) {
                    IndoorStore.update(ctx) { it.withSettings(it.settingsFor(p.id).copy(objectives = null)) }; render()
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 10) })
            }, IndoorUi.lp(ctx, 10))
        }, IndoorUi.lp(this, 12))

        // Suggested session structure.
        detail.addView(Style.card(this, 16).apply {
            addView(IndoorUi.sectionTitle(ctx, "Suggested session outline", "Your instructor and the slope staff set the actual session."))
            p.sessionStructure.forEachIndexed { i, s ->
                addView(Style.hbox(ctx).apply {
                    gravity = android.view.Gravity.TOP
                    addView(Style.text(ctx, "${i + 1}", 18f, accent, Style.CONDENSED), LinearLayout.LayoutParams(Style.dp(ctx, 26), -2))
                    addView(Style.text(ctx, s, 15f, Style.TEXT), LinearLayout.LayoutParams(0, -2, 1f))
                }, IndoorUi.lp(ctx, 8))
            }
        }, IndoorUi.lp(this, 12))

        // Instructor feedback, dated.
        val fb = IndoorUi.field(this, "What your instructor told you (after the session)", "", 3, R.id.indoorProfileFeedback)
        detail.addView(Style.card(this, 16).apply {
            addView(IndoorUi.sectionTitle(ctx, "Instructor feedback", "Written by you, from what your instructor said."))
            if (settings.feedback.isEmpty()) addView(Style.text(ctx, "Nothing written yet.", 14f, Style.FAINT), IndoorUi.lp(ctx, 8))
            settings.feedback.sortedByDescending { it.dateMs }.forEach { n ->
                addView(Style.vbox(ctx).apply {
                    background = Style.rounded(Style.SURFACE2, 12f, ctx); val pd = Style.dp(ctx, 10); setPadding(pd, pd, pd, pd)
                    addView(Style.caption(ctx, IndoorUi.date(n.dateMs)))
                    addView(Style.text(ctx, n.text, 15f, Style.TEXT))
                }, IndoorUi.lp(ctx, 8))
            }
            addView(fb, IndoorUi.lp(ctx, 10))
            addView(Style.button(ctx, "Add feedback note", R.drawable.ic_add, Style.Kind.SECONDARY, 50) {
                val t = fb.text.toString().trim()
                if (t.isEmpty()) return@button
                IndoorStore.update(ctx) { l -> val s = l.settingsFor(p.id); l.withSettings(s.copy(feedback = s.feedback + FeedbackNote(System.currentTimeMillis(), t))) }
                render()
            }.apply { id = R.id.btnIndoorAddFeedback }, IndoorUi.lp(ctx, 10))
        }, IndoorUi.lp(this, 12))

        detail.addView(Style.button(this, "Plan a session with this focus", R.drawable.ic_flag, Style.Kind.PRIMARY, 58) {
            startActivity(Intent(ctx, SessionPrepActivity::class.java).putExtra(EXTRA_PROFILE, p.id))
        }.apply { id = R.id.btnIndoorPlanWithProfile }, IndoorUi.lp(this, 14))
    }
}
