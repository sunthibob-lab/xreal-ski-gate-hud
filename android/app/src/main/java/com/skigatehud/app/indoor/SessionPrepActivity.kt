package com.skigatehud.app.indoor

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.skigatehud.app.R
import com.skigatehud.app.Ui
import com.skigatehud.app.ui.Style
import com.skigatehud.app.ui.pill
import com.skigatehud.core.indoor.ChecklistItem
import com.skigatehud.core.indoor.TrainingLog
import com.skigatehud.core.indoor.TrainingPlan
import com.skigatehud.core.indoor.TrainingProfiles

/**
 * Before the session: focus, goals, notes, equipment checklist and what was agreed with the
 * instructor. Saved as the active plan, which the post-session log picks up. The glasses tools
 * are offered only behind a "stationary, permitted area" confirmation.
 */
class SessionPrepActivity : Activity() {
    private lateinit var plan: TrainingPlan
    private lateinit var profileText: TextView
    private lateinit var courseText: TextView
    private lateinit var goals: android.widget.EditText
    private lateinit var notes: android.widget.EditText
    private lateinit var discussion: android.widget.EditText
    private lateinit var checks: LinearLayout
    private var goalsFromProfile = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.skigatehud.app.AppPrefs.load(this)
        val ctx = this
        val log = IndoorStore.load(this)
        val wanted = intent.getStringExtra(TrainingProfilesActivity.EXTRA_PROFILE)
        plan = log.activePlan?.let { if (wanted != null && wanted != it.profileId) it.copy(profileId = wanted) else it }
            ?: newPlan(log, wanted ?: TrainingProfiles.ALL.first().id)
        goalsFromProfile = log.activePlan == null || wanted != null && wanted != log.activePlan?.profileId

        val (scroll, col) = IndoorUi.page(this, "Prepare your session", "Fill this in before you check in at the front counter. Put the phone away before the slope.")

        // ---- focus + treadmill ----
        profileText = Style.text(this, "", 22f, Style.TEXT, Style.CONDENSED)
        courseText = Style.text(this, "", 17f, Style.TEXT, Style.CONDENSED)
        val focusCard = IndoorUi.accentCard(this, IndoorUi.RED, 16).apply {
            addView(Style.caption(ctx, "Training focus"))
            addView(profileText, IndoorUi.lp(ctx, 4))
            addView(Style.button(ctx, "Change focus", R.drawable.ic_target, Style.Kind.SECONDARY, 50) { pickProfile() }.apply { id = R.id.btnPrepProfile }, IndoorUi.lp(ctx, 10))
        }
        val courseCard = IndoorUi.accentCard(this, IndoorUi.BLUE, 16).apply {
            addView(Style.hbox(ctx).apply {
                addView(Style.caption(ctx, "Treadmill gates"), LinearLayout.LayoutParams(0, -2, 1f))
                addView(IndoorUi.virtualPill(ctx))
            })
            addView(courseText, IndoorUi.lp(ctx, 4))
            addView(Style.button(ctx, "Open treadmill gates", R.drawable.ic_flag, Style.Kind.SECONDARY, 50) {
                save(); startActivity(Intent(ctx, com.skigatehud.app.TreadmillActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }.apply { id = R.id.btnPrepCourse }, IndoorUi.lp(ctx, 10))
        }
        col.addView(IndoorUi.row(this, focusCard, courseCard), IndoorUi.lp(this, 16))

        // ---- goals + notes ----
        goals = IndoorUi.field(this, "One goal per line", plan.goals.joinToString("\n"), 4, R.id.prepGoals)
        notes = IndoorUi.field(this, "Anything to remember today", plan.notes, 3, R.id.prepNotes)
        discussion = IndoorUi.field(this, "What you and your instructor agreed to work on", plan.instructorDiscussion, 3, R.id.prepDiscussion)
        col.addView(IndoorUi.row(this,
            Style.card(this, 16).apply {
                addView(IndoorUi.labelled(ctx, "Personal goals for today", goals, "Starts from your focus profile's objectives; change them freely."))
            },
            Style.card(this, 16).apply {
                addView(IndoorUi.labelled(ctx, "Session notes", notes))
                addView(IndoorUi.labelled(ctx, "Instructor discussion", discussion, "Your instructor decides what is practised and the slope settings."), IndoorUi.lp(ctx, 12))
            }), IndoorUi.lp(this, 12))

        // ---- checklist ----
        checks = Style.vbox(this)
        col.addView(Style.card(this, 16).apply {
            addView(IndoorUi.sectionTitle(ctx, "Equipment & arrival checklist", "Check the facility's own rules when you book; this list is a reminder, not their policy."))
            addView(checks, IndoorUi.lp(ctx, 6))
        }, IndoorUi.lp(this, 12))

        // ---- stationary previews ----
        col.addView(Style.card(this, 16).apply {
            addView(Style.hbox(ctx).apply {
                addView(IndoorUi.sectionTitle(ctx, "Before you go in: stationary previews", "Only off the slope and platforms, standing still, where staff allow devices."), LinearLayout.LayoutParams(0, -2, 1f))
                addView(Style.pill(ctx, "STATIONARY ONLY", Style.YELLOW))
            })
            addView(Style.hbox(ctx).apply {
                addView(Style.button(ctx, "See-through test", R.drawable.ic_glasses, Style.Kind.SECONDARY, 52) { seeThrough() }.apply { id = R.id.btnPrepAr }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(Style.button(ctx, "Glasses calibration", R.drawable.ic_glasses, Style.Kind.QUIET, 52) { calibrate() }.apply { id = R.id.btnPrepCalibrate },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 8) })
            }, IndoorUi.lp(ctx, 10))
        }, IndoorUi.lp(this, 12))

        col.addView(Style.hbox(this).apply {
            addView(Style.button(ctx, "Save plan", null, Style.Kind.PRIMARY, 60) { save(); Toast.makeText(ctx, "Plan saved. Put your phone away before the slope.", Toast.LENGTH_LONG).show(); finish() }
                .apply { id = R.id.btnPrepSave }, LinearLayout.LayoutParams(0, -2, 1.4f))
            addView(Style.button(ctx, "Discard plan", null, Style.Kind.QUIET, 60) { discard() }.apply { id = R.id.btnPrepDiscard },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 10) })
        }, IndoorUi.lp(this, 16))

        scroll.setBackgroundColor(Style.BG)
        setContentView(scroll)
        render()
    }

    override fun onResume() { super.onResume(); Ui.hideSystemBars(this); render() }

    private fun newPlan(log: TrainingLog, profileId: String): TrainingPlan {
        val now = System.currentTimeMillis()
        return TrainingPlan(TrainingLog.newId(now), now, profileId, goals = log.objectivesFor(profileId))
    }

    private fun render() {
        if (!::checks.isInitialized) return
        val ctx = this
        profileText.text = TrainingProfiles.byId(plan.profileId)?.title ?: plan.profileId
        val t = com.skigatehud.app.AppPrefs.treadmill
        courseText.text = String.format(java.util.Locale.US, "Last settings: %.1f s between gates · %s · %d gates", t.secondsBetweenGates, t.offset.label.lowercase(), t.gateCount)
        checks.removeAllViews()
        plan.checklist.forEachIndexed { i, item ->
            checks.addView(CheckBox(ctx).apply {
                text = item.text; textSize = 16f; setTextColor(Style.TEXT); isChecked = item.checked
                buttonTintList = ColorStateList.valueOf(Style.GREEN); tag = "check_$i"
                setOnCheckedChangeListener { _, on -> plan = plan.copy(checklist = plan.checklist.toMutableList().also { it[i] = ChecklistItem(item.text, on) }) }
            }, IndoorUi.lp(ctx, 2))
        }
    }

    private fun collect() {
        plan = plan.copy(
            goals = goals.text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() },
            notes = notes.text.toString().trim(), instructorDiscussion = discussion.text.toString().trim())
    }

    private fun save() { collect(); IndoorStore.update(this) { it.withPlan(plan, active = true) } }

    private fun discard() {
        AlertDialog.Builder(this).setTitle("Discard this plan?")
            .setMessage("Sessions you already logged are kept.")
            .setPositiveButton("Discard") { _, _ ->
                IndoorStore.update(this) { l -> l.copy(plans = l.plans.filter { it.id != plan.id }, activePlanId = l.activePlanId.takeIf { it != plan.id }) }
                finish()
            }.setNegativeButton("Keep", null).show()
    }

    private fun pickProfile() {
        collect()
        val all = TrainingProfiles.ALL
        AlertDialog.Builder(this).setTitle("Training focus")
            .setItems(all.map { it.title }.toTypedArray()) { _, i ->
                val id = all[i].id
                val log = IndoorStore.load(this)
                // Swap the goals only if they are still the previous profile's suggestions.
                val oldDefaults = log.objectivesFor(plan.profileId)
                plan = plan.copy(profileId = id, goals = if (plan.goals.isEmpty() || plan.goals == oldDefaults || goalsFromProfile) log.objectivesFor(id) else plan.goals)
                goals.setText(plan.goals.joinToString("\n"))
                render()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun seeThrough() = IndoorUi.confirmStationary(this, "see-through test") {
        save(); startActivity(Intent(this, com.skigatehud.app.glasses.SeeThroughTestActivity::class.java))
    }

    private fun calibrate() = IndoorUi.confirmStationary(this, "glasses calibration") {
        save(); startActivity(Intent(this, com.skigatehud.app.glasses.ArCalibrationActivity::class.java))
    }

    override fun onPause() {
        super.onPause()
        // Keep what was typed if the screen goes away (only once a plan exists or was saved before).
        if (isFinishing) return
        if (IndoorStore.load(this).plans.any { it.id == plan.id }) save()
    }
}
