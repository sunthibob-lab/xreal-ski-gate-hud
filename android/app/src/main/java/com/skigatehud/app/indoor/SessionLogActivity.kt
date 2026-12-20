package com.skigatehud.app.indoor

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.skigatehud.app.R
import com.skigatehud.app.Ui
import com.skigatehud.app.ui.Segmented
import com.skigatehud.app.ui.Style
import com.skigatehud.core.indoor.Goal
import com.skigatehud.core.indoor.IndoorCourse
import com.skigatehud.core.indoor.TrainingLog
import com.skigatehud.core.indoor.TrainingProfiles
import com.skigatehud.core.indoor.TrainingSession
import java.util.Calendar

/**
 * After the session: what you did and what you and your instructor noted. Every number is
 * typed by the skier and may be left empty; the app measures nothing on the indoor slope.
 */
class SessionLogActivity : Activity() {
    companion object {
        const val EXTRA_SESSION_ID = "indoor_session_id"
        /** Shown under every number field. */
        const val ENTERED = "Entered by you · not measured by the app"
    }

    private lateinit var session: TrainingSession
    private var isNew = true
    private lateinit var dateText: TextView
    private lateinit var profileText: TextView
    private lateinit var courseText: TextView
    private lateinit var focus: EditText
    private lateinit var duration: EditText
    private lateinit var reps: EditText
    private lateinit var wentWell: EditText
    private lateinit var improve: EditText
    private lateinit var feedback: EditText
    private lateinit var notes: EditText
    private lateinit var goalBox: LinearLayout
    private lateinit var feeling: Segmented

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ctx = this
        val log = IndoorStore.load(this)
        val existing = intent.getStringExtra(EXTRA_SESSION_ID)?.let { id -> log.sessions.firstOrNull { it.id == id } }
        isNew = existing == null
        session = existing ?: fromPlan(log)

        val (scroll, col) = IndoorUi.page(this, if (isNew) "Log your session" else "Session",
            if (isNew) "Fill this in after the session, once you're off the slope. Leave anything you don't know empty." else null)

        dateText = Style.text(this, "", 18f, Style.TEXT, Style.CONDENSED)
        profileText = Style.text(this, "", 18f, Style.TEXT, Style.CONDENSED)
        courseText = Style.text(this, "", 16f, Style.TEXT, Style.CONDENSED)
        fun pickCard(caption: String, value: TextView, id: Int, accent: Int, onClick: () -> Unit) = IndoorUi.accentCard(ctx, accent, 14).apply {
            this.id = id; isClickable = true; setOnClickListener { onClick() }; contentDescription = caption
            addView(Style.caption(ctx, caption)); addView(value, IndoorUi.lp(ctx, 4))
            addView(Style.text(ctx, "Change ›", 13f, Style.ACCENT), IndoorUi.lp(ctx, 4))
        }
        col.addView(IndoorUi.row(this,
            pickCard("Date", dateText, R.id.btnLogDate, Style.STROKE) { pickDate() },
            pickCard("Focus profile", profileText, R.id.btnLogProfile, IndoorUi.RED) { pickProfile() },
            pickCard("Virtual course (optional)", courseText, R.id.btnLogCourse, IndoorUi.BLUE) { pickCourse() }), IndoorUi.lp(this, 16))

        focus = IndoorUi.field(this, "e.g. keeping hands forward", session.focus, 1, R.id.logFocus)
        duration = IndoorUi.numberField(this, "minutes", session.durationMin, R.id.logDuration)
        reps = IndoorUi.numberField(this, "count", session.repetitions, R.id.logReps)
        col.addView(Style.card(this, 16).apply {
            addView(IndoorUi.labelled(ctx, "Focus of this session", focus))
            addView(IndoorUi.row(ctx,
                IndoorUi.labelled(ctx, "Duration (min)", duration, ENTERED),
                IndoorUi.labelled(ctx, "Repetitions / runs", reps, ENTERED)), IndoorUi.lp(ctx, 12))
            feeling = Segmented(ctx, listOf("—", "1", "2", "3", "4", "5")) { i -> session = session.copy(feeling = if (i == 0) null else i) }
            feeling.view.id = R.id.logFeeling
            addView(IndoorUi.labelled(ctx, "How it felt (1 = hard going, 5 = great)", feeling.view, "Your own rating"), IndoorUi.lp(ctx, 12))
        }, IndoorUi.lp(this, 12))

        wentWell = IndoorUi.field(this, "What went well", session.wentWell, 3, R.id.logWentWell)
        improve = IndoorUi.field(this, "What needs improvement", session.needsImprovement, 3, R.id.logImprove)
        feedback = IndoorUi.field(this, "What your instructor said", session.instructorFeedback, 3, R.id.logFeedback)
        notes = IndoorUi.field(this, "Anything else", session.notes, 3, R.id.logNotes)
        col.addView(IndoorUi.row(this,
            Style.card(this, 16).apply {
                addView(IndoorUi.labelled(ctx, "What went well", wentWell))
                addView(IndoorUi.labelled(ctx, "What needs improvement", improve), IndoorUi.lp(ctx, 12))
            },
            Style.card(this, 16).apply {
                addView(IndoorUi.labelled(ctx, "Instructor feedback", feedback, "In your words, from what your instructor told you."))
                addView(IndoorUi.labelled(ctx, "Personal notes", notes), IndoorUi.lp(ctx, 12))
            }), IndoorUi.lp(this, 12))

        goalBox = Style.vbox(this)
        col.addView(Style.card(this, 16).apply {
            addView(IndoorUi.sectionTitle(ctx, "Goals", "Did you meet the goals you set? Your call, with your instructor."))
            addView(goalBox, IndoorUi.lp(ctx, 6))
            val add = IndoorUi.field(ctx, "Add a goal", "", 1, R.id.logAddGoal)
            addView(Style.hbox(ctx).apply {
                addView(add, LinearLayout.LayoutParams(0, -2, 1f))
                addView(Style.button(ctx, "Add", R.drawable.ic_add, Style.Kind.QUIET, 48) {
                    val t = add.text.toString().trim(); if (t.isEmpty()) return@button
                    collect(); session = session.copy(goals = session.goals + Goal(t)); add.setText(""); renderGoals()
                }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = Style.dp(ctx, 8) })
            }, IndoorUi.lp(ctx, 10))
        }, IndoorUi.lp(this, 12))

        col.addView(Style.hbox(this).apply {
            addView(Style.button(ctx, if (isNew) "Save session" else "Save changes", null, Style.Kind.PRIMARY, 60) { save() }.apply { id = R.id.btnLogSave },
                LinearLayout.LayoutParams(0, -2, 1.4f))
            if (!isNew) addView(Style.button(ctx, "Delete", null, Style.Kind.DANGER, 60) { delete() }.apply { id = R.id.btnLogDelete },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 10) })
        }, IndoorUi.lp(this, 16))

        scroll.setBackgroundColor(Style.BG)
        setContentView(scroll)
        feeling.select(session.feeling ?: 0)
        render()
    }

    override fun onResume() { super.onResume(); Ui.hideSystemBars(this) }

    /** A new session prefilled from the active plan (focus, course, goals), if there is one. */
    private fun fromPlan(log: TrainingLog): TrainingSession {
        val now = System.currentTimeMillis()
        val p = log.activePlan
        val profile = p?.profileId ?: TrainingProfiles.ALL.first().id
        return TrainingSession(TrainingLog.newId(now), now, profile, focus = "", courseFile = p?.courseFile, planId = p?.id,
            goals = p?.goals.orEmpty().map { Goal(it) },
            notes = "")
    }

    private fun render() {
        dateText.text = IndoorUi.dateTime(session.dateMs)
        profileText.text = TrainingProfiles.byId(session.profileId)?.title ?: session.profileId
        val c = IndoorStore.courseFile(this, session.courseFile)?.let { IndoorStore.loadCourse(it) }
        courseText.text = c?.let { "${it.name}\n${IndoorCourse.describe(it)}" } ?: if (session.courseFile != null) "${session.courseFile} (deleted)" else "None"
        renderGoals()
    }

    private fun renderGoals() {
        val ctx = this
        goalBox.removeAllViews()
        if (session.goals.isEmpty()) goalBox.addView(Style.text(this, "No goals for this session.", 14f, Style.FAINT))
        session.goals.forEachIndexed { i, g ->
            val seg = Segmented(ctx, listOf("Not rated", "Not yet", "Met")) { k ->
                session = session.copy(goals = session.goals.toMutableList().also { it[i] = g.copy(achieved = when (k) { 1 -> false; 2 -> true; else -> null }) })
            }
            seg.select(when (g.achieved) { null -> 0; false -> 1; true -> 2 })
            goalBox.addView(Style.hbox(ctx).apply {
                tag = "goal_$i"
                addView(Style.text(ctx, g.text, 16f, Style.TEXT), LinearLayout.LayoutParams(0, -2, 1f))
                addView(seg.view, LinearLayout.LayoutParams(Style.dp(ctx, 280), -2).apply { marginStart = Style.dp(ctx, 10) })
                addView(Style.text(ctx, "✕", 18f, Style.FAINT).apply {
                    val p = Style.dp(ctx, 10); setPadding(p, p, p, p); contentDescription = "Remove goal"
                    setOnClickListener { collect(); session = session.copy(goals = session.goals.filterIndexed { j, _ -> j != i }); renderGoals() }
                })
            }, IndoorUi.lp(ctx, 8))
        }
    }

    private fun num(e: EditText): Int? = e.text.toString().trim().toIntOrNull()?.takeIf { it >= 0 }

    private fun collect() {
        session = session.copy(
            focus = focus.text.toString().trim(), durationMin = num(duration), repetitions = num(reps),
            wentWell = wentWell.text.toString().trim(), needsImprovement = improve.text.toString().trim(),
            instructorFeedback = feedback.text.toString().trim(), notes = notes.text.toString().trim())
    }

    private fun save() {
        collect()
        val badDuration = duration.text.isNotBlank() && session.durationMin == null
        val badReps = reps.text.isNotBlank() && session.repetitions == null
        if (badDuration || badReps) { Toast.makeText(this, "Use whole numbers, or leave the field empty.", Toast.LENGTH_LONG).show(); return }
        if ((session.durationMin ?: 0) > 600) { Toast.makeText(this, "Duration looks too long (over 10 hours).", Toast.LENGTH_LONG).show(); return }
        IndoorStore.update(this) { it.withSession(session) }
        Toast.makeText(this, "Session saved", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun delete() {
        AlertDialog.Builder(this).setTitle("Delete this session?")
            .setPositiveButton("Delete") { _, _ -> IndoorStore.update(this) { it.withoutSession(session.id) }; finish() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun pickDate() {
        val cal = Calendar.getInstance().apply { timeInMillis = session.dateMs }
        DatePickerDialog(this, { _, y, m, d ->
            cal.set(y, m, d)
            TimePickerDialog(this, { _, h, min ->
                cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, min)
                session = session.copy(dateMs = cal.timeInMillis); render()
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
            datePicker.maxDate = System.currentTimeMillis()
        }.show()
    }

    private fun pickProfile() {
        val all = TrainingProfiles.ALL
        AlertDialog.Builder(this).setTitle("Focus profile")
            .setItems(all.map { it.title }.toTypedArray()) { _, i -> session = session.copy(profileId = all[i].id); render() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun pickCourse() {
        val files = IndoorStore.listCourses(this).mapNotNull { f -> IndoorStore.loadCourse(f)?.let { f to it } }
        AlertDialog.Builder(this).setTitle("Virtual course used for planning")
            .setItems((listOf("None") + files.map { (_, c) -> c.name }).toTypedArray()) { _, i ->
                session = session.copy(courseFile = if (i == 0) null else files[i - 1].first.name); render()
            }.setNegativeButton("Cancel", null).show()
    }

}
