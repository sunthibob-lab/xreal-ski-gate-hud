package com.skigatehud.core.indoor

import com.skigatehud.core.geo.MiniJson
import java.util.Calendar
import java.util.TimeZone

/** One item of the pre-session equipment checklist. */
data class ChecklistItem(val text: String, val checked: Boolean = false)

/** A personal goal, with your own tick after the session (null = not reviewed yet). */
data class Goal(val text: String, val achieved: Boolean? = null)

/** A dated note from your instructor, written down by you. */
data class FeedbackNote(val dateMs: Long, val text: String)

/** Your edited objectives and instructor notes for one [TrainingProfiles.Profile]. */
data class ProfileSettings(
    val profileId: String,
    /** Null = still the profile's defaults. */
    val objectives: List<String>? = null,
    val feedback: List<FeedbackNote> = emptyList(),
)

/**
 * Pre-session preparation, filled in before entering the slope area. Everything here is typed by
 * the user; nothing is measured.
 */
data class TrainingPlan(
    val id: String,
    val createdMs: Long,
    val profileId: String,
    /** File name of a saved indoor course visualisation, or null. */
    val courseFile: String? = null,
    val goals: List<String> = emptyList(),
    val notes: String = "",
    val checklist: List<ChecklistItem> = DEFAULT_CHECKLIST,
    val instructorDiscussion: String = "",
) {
    companion object {
        /** Editable; the facility's own instructions come first. */
        val DEFAULT_CHECKLIST = listOf(
            ChecklistItem("Lesson booked (by appointment; drop-ins not permitted)"),
            ChecklistItem("Release form on file (photo ID if 18+; parent or guardian signs under 18)"),
            ChecklistItem("Arrive early (site: about 10 min on About Us, at least 15 min in the Terms)"),
            ChecklistItem("Checked in at the front counter"),
            ChecklistItem("Boots: your own or the facility's (skis, poles and boards are the facility's; leave yours at home)"),
            ChecklistItem("Helmet (required; the facility has helmets)"),
            ChecklistItem("Athletic clothing: long sleeves, long pants, long athletic socks"),
            ChecklistItem("Water bottle"),
            ChecklistItem("Phone, headphones and glasses put away before the slope area"),
        )    }
}

/**
 * A session logged afterwards. Every number is what the user typed: the app collects no speed,
 * edge angle, turn radius or other measurement on a revolving slope. Null = not entered.
 */
data class TrainingSession(
    val id: String,
    val dateMs: Long,
    val profileId: String,
    val focus: String = "",
    val courseFile: String? = null,
    val planId: String? = null,
    /** Minutes on the slope, as entered. */
    val durationMin: Int? = null,
    /** Runs / repetitions, as entered. */
    val repetitions: Int? = null,
    val wentWell: String = "",
    val needsImprovement: String = "",
    val instructorFeedback: String = "",
    val notes: String = "",
    /** How the session felt to you, 1–5 (your own rating, not a measurement). */
    val feeling: Int? = null,
    val goals: List<Goal> = emptyList(),
)

/** Everything the Alpine Factory mode stores, in one JSON file. */
data class TrainingLog(
    val plans: List<TrainingPlan> = emptyList(),
    val sessions: List<TrainingSession> = emptyList(),
    val profiles: List<ProfileSettings> = emptyList(),
    /** Plan prepared for the next session, or null. */
    val activePlanId: String? = null,
) {
    val activePlan: TrainingPlan? get() = plans.firstOrNull { it.id == activePlanId }

    /** Newest first. */
    val sessionsNewestFirst: List<TrainingSession> get() = sessions.sortedByDescending { it.dateMs }

    fun settingsFor(profileId: String): ProfileSettings = profiles.firstOrNull { it.profileId == profileId } ?: ProfileSettings(profileId)

    /** The objectives in force for a profile: your edits, else the profile's defaults. */
    fun objectivesFor(profileId: String): List<String> =
        settingsFor(profileId).objectives ?: TrainingProfiles.byId(profileId)?.objectives.orEmpty()

    fun withSettings(s: ProfileSettings) = copy(profiles = profiles.filter { it.profileId != s.profileId } + s)

    fun withPlan(p: TrainingPlan, active: Boolean = true) =
        copy(plans = plans.filter { it.id != p.id } + p, activePlanId = if (active) p.id else activePlanId)

    fun withSession(s: TrainingSession) = copy(sessions = sessions.filter { it.id != s.id } + s,
        activePlanId = if (s.planId != null && s.planId == activePlanId) null else activePlanId)

    fun withoutSession(id: String) = copy(sessions = sessions.filter { it.id != id })

    companion object {
        const val VERSION = 1
        fun newId(nowMs: Long, salt: Int = 0) = "t" + nowMs.toString(36) + (if (salt != 0) "-$salt" else "")
    }
}

/** Reads and writes [TrainingLog] as JSON (no dependencies). Unknown fields are ignored. */
object TrainingLogJson {

    fun write(log: TrainingLog): String = enc(obj(
        "version" to TrainingLog.VERSION,
        "activePlanId" to log.activePlanId,
        "plans" to log.plans.map { p -> obj(
            "id" to p.id, "createdMs" to p.createdMs, "profileId" to p.profileId, "courseFile" to p.courseFile,
            "goals" to p.goals, "notes" to p.notes, "instructorDiscussion" to p.instructorDiscussion,
            "checklist" to p.checklist.map { obj("text" to it.text, "checked" to it.checked) }) },
        "sessions" to log.sessions.map { s -> obj(
            "id" to s.id, "dateMs" to s.dateMs, "profileId" to s.profileId, "focus" to s.focus, "courseFile" to s.courseFile,
            "planId" to s.planId, "durationMin" to s.durationMin, "repetitions" to s.repetitions, "wentWell" to s.wentWell,
            "needsImprovement" to s.needsImprovement, "instructorFeedback" to s.instructorFeedback, "notes" to s.notes,
            "feeling" to s.feeling, "goals" to s.goals.map { obj("text" to it.text, "achieved" to it.achieved) }) },
        "profiles" to log.profiles.map { p -> obj(
            "profileId" to p.profileId, "objectives" to p.objectives,
            "feedback" to p.feedback.map { obj("dateMs" to it.dateMs, "text" to it.text) }) },
    ))

    fun read(text: String): TrainingLog {
        val root = MiniJson.parse(text) as? Map<*, *> ?: throw MiniJson.ParseException("Not an object")
        return TrainingLog(
            plans = list(root["plans"]).map { p -> TrainingPlan(
                id = str(p["id"]) ?: "", createdMs = long(p["createdMs"]) ?: 0L, profileId = str(p["profileId"]) ?: "",
                courseFile = str(p["courseFile"]), goals = strings(p["goals"]), notes = str(p["notes"]) ?: "",
                checklist = list(p["checklist"]).map { ChecklistItem(str(it["text"]) ?: "", it["checked"] == true) },
                instructorDiscussion = str(p["instructorDiscussion"]) ?: "") },
            sessions = list(root["sessions"]).map { s -> TrainingSession(
                id = str(s["id"]) ?: "", dateMs = long(s["dateMs"]) ?: 0L, profileId = str(s["profileId"]) ?: "",
                focus = str(s["focus"]) ?: "", courseFile = str(s["courseFile"]), planId = str(s["planId"]),
                durationMin = long(s["durationMin"])?.toInt(), repetitions = long(s["repetitions"])?.toInt(),
                wentWell = str(s["wentWell"]) ?: "", needsImprovement = str(s["needsImprovement"]) ?: "",
                instructorFeedback = str(s["instructorFeedback"]) ?: "", notes = str(s["notes"]) ?: "",
                feeling = long(s["feeling"])?.toInt()?.takeIf { it in 1..5 },
                goals = list(s["goals"]).map { Goal(str(it["text"]) ?: "", it["achieved"] as? Boolean) }) },
            profiles = list(root["profiles"]).map { p -> ProfileSettings(
                profileId = str(p["profileId"]) ?: "",
                objectives = (p["objectives"] as? List<*>)?.mapNotNull { it as? String },
                feedback = list(p["feedback"]).map { FeedbackNote(long(it["dateMs"]) ?: 0L, str(it["text"]) ?: "") }) },
            activePlanId = str(root["activePlanId"]),
        )
    }

    // ---- tiny JSON writer ----

    private class Obj(val pairs: List<Pair<String, Any?>>)
    private fun obj(vararg p: Pair<String, Any?>) = Obj(p.toList())

    private fun enc(v: Any?): String = when (v) {
        null -> "null"
        is Boolean -> v.toString()
        is Int, is Long -> v.toString()
        is Number -> v.toDouble().let { if (it.isFinite()) it.toString() else "null" }
        is String -> quote(v)
        is Obj -> v.pairs.joinToString(",", "{", "}") { (k, x) -> quote(k) + ":" + enc(x) }
        is List<*> -> v.joinToString(",", "[", "]") { enc(it) }
        else -> quote(v.toString())
    }

    fun quote(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' -> append(String.format("\\u%04x", c.code))
            else -> append(c)
        }
        append('"')
    }

    private fun list(v: Any?): List<Map<*, *>> = (v as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
    private fun strings(v: Any?): List<String> = (v as? List<*>).orEmpty().filterIsInstance<String>()
    private fun str(v: Any?): String? = v as? String
    private fun long(v: Any?): Long? = (v as? Double)?.takeIf { it.isFinite() }?.toLong()
}

/**
 * Progress from logged sessions. Only what the user entered is counted; a session without a
 * duration adds nothing to the minutes and is reported in [sessionsWithoutDuration].
 */
data class TrainingProgress(
    val sessions: Int,
    val totalMinutes: Int,
    val sessionsWithoutDuration: Int,
    val totalRepetitions: Int,
    val sessionsWithoutRepetitions: Int,
    val perProfile: Map<String, Int>,
    /** (date, minutes) for sessions with a duration, oldest first. */
    val minutesSeries: List<Pair<Long, Double>>,
    val repetitionsSeries: List<Pair<Long, Double>>,
    /** (date, your 1–5 rating), oldest first. */
    val feelingSeries: List<Pair<Long, Double>>,
    /** (week start, sessions that week) for the last [WEEKS] weeks, oldest first. */
    val sessionsPerWeek: List<Pair<Long, Int>>,
    /** Goals ticked achieved / goals reviewed. */
    val goalsAchieved: Int,
    val goalsReviewed: Int,
) {
    companion object {
        const val WEEKS = 8

        fun of(sessions: List<TrainingSession>, nowMs: Long, tz: TimeZone = TimeZone.getDefault()): TrainingProgress {
            val s = sessions.sortedBy { it.dateMs }
            val cal = Calendar.getInstance(tz).apply {
                timeInMillis = nowMs; firstDayOfWeek = Calendar.MONDAY
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                if (timeInMillis > nowMs) add(Calendar.WEEK_OF_YEAR, -1)
            }
            val weeks = (WEEKS - 1 downTo 0).map { k -> (cal.clone() as Calendar).apply { add(Calendar.WEEK_OF_YEAR, -k) }.timeInMillis }
            val perWeek = weeks.mapIndexed { i, start ->
                val end = weeks.getOrNull(i + 1) ?: (cal.clone() as Calendar).apply { add(Calendar.WEEK_OF_YEAR, 1) }.timeInMillis
                start to s.count { it.dateMs in start until end }
            }
            val reviewed = s.flatMap { it.goals }.filter { it.achieved != null }
            return TrainingProgress(
                sessions = s.size,
                totalMinutes = s.sumOf { it.durationMin ?: 0 },
                sessionsWithoutDuration = s.count { it.durationMin == null },
                totalRepetitions = s.sumOf { it.repetitions ?: 0 },
                sessionsWithoutRepetitions = s.count { it.repetitions == null },
                perProfile = s.groupingBy { it.profileId }.eachCount(),
                minutesSeries = s.mapNotNull { x -> x.durationMin?.let { x.dateMs to it.toDouble() } },
                repetitionsSeries = s.mapNotNull { x -> x.repetitions?.let { x.dateMs to it.toDouble() } },
                feelingSeries = s.mapNotNull { x -> x.feeling?.let { x.dateMs to it.toDouble() } },
                sessionsPerWeek = perWeek,
                goalsAchieved = reviewed.count { it.achieved == true },
                goalsReviewed = reviewed.size,
            )
        }
    }
}
