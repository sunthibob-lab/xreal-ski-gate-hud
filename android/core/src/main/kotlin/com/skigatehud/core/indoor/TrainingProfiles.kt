package com.skigatehud.core.indoor

/**
 * Training profiles for indoor revolving-slope (ski treadmill) sessions.
 *
 * These are **starting points for your own notes**, not coaching instructions: every objective is
 * editable, and what you actually practise is decided with your instructor on the day. The
 * suggested session structure only describes how a session could be organised; the slope's speed
 * and pitch are always set by facility staff, never by this app.
 */
object TrainingProfiles {

    data class Profile(
        val id: String,
        val title: String,
        /** One or two sentences on what the profile is about. */
        val description: String,
        /** Default objectives; the user edits them (see [ProfileSettings]). */
        val objectives: List<String>,
        /** A suggested way to organise a session, step by step. Not a prescription. */
        val sessionStructure: List<String>,
        /** Accent for cards: red or blue gate colour. */
        val redAccent: Boolean,
    )

    /** Shown wherever objectives or session structures appear. */
    const val DISCLAIMER = "Suggestions for your own notes, not coaching instructions. Agree goals with your instructor; " +
        "they decide what is practised, and staff set the slope's speed and pitch."

    val ALL: List<Profile> = listOf(
        Profile("fundamentals", "Beginner fundamentals",
            "Getting comfortable on the moving surface: stance, balance and controlled stopping, at the pace your instructor sets.",
            listOf("Balanced, centred stance on the moving slope", "Confident, controlled stops when asked",
                "Relaxed upper body and quiet hands", "Linking simple turns"),
            listOf("Talk through today's goal with your instructor", "Short familiarisation runs", "One focus at a time, with rests between runs",
                "Ask for one thing to keep working on", "Write notes straight after (off the slope)"), redAccent = false),
        Profile("parallel", "Parallel turns",
            "Moving from wedge to parallel: matching the skis and steering both legs together.",
            listOf("Skis matched earlier in each turn", "Even pressure on both skis", "Steady rhythm across several turns",
                "Upper body facing down the slope"),
            listOf("Agree the focus with your instructor", "Warm-up runs", "Focus blocks with feedback between them",
                "A final run putting it together", "Note what felt different"), redAccent = true),
        Profile("short_radius", "Short-radius turns",
            "Quick, rhythmic turns: timing, pole touch and keeping the upper body quiet while the legs turn.",
            listOf("Consistent rhythm", "Quiet, stable upper body", "Pole touch timed with the turn", "Turn shape kept round, not skidded"),
            listOf("Agree rhythm and focus with your instructor", "Warm-up runs", "Short sets with rests",
                "Feedback between sets", "Note the cue that helped most"), redAccent = false),
        Profile("long_radius", "Long-radius turns",
            "Longer, patient turns: building the edge gradually and finishing each turn before starting the next.",
            listOf("Patient turn start", "Gradual edge build-up", "Complete each turn", "Balanced through the transition"),
            listOf("Agree the focus with your instructor", "Warm-up runs", "Focus blocks", "Feedback between blocks", "Note what to repeat next time"),
            redAccent = true),
        Profile("carving", "Carving practice",
            "Working on clean edges with less skidding, as far as the session and your instructor allow.",
            listOf("Cleaner edge engagement", "Less skidding at the start of the turn", "Angulation with a stable upper body",
                "Smooth edge change between turns"),
            listOf("Agree the drill(s) with your instructor", "Warm-up runs", "Drill blocks with rests",
                "Feedback between blocks", "Note what the instructor saw"), redAccent = false),
        Profile("slalom", "Slalom technique",
            "Turn timing and line ideas for slalom. A revolving slope has no real gates: any course in this app is a visualisation only.",
            listOf("Early, quick edge change", "Rhythm you could hold in a course", "Hands forward, stable upper body",
                "Body position you would use around a gate"),
            listOf("Discuss what can be practised on the revolving slope with your instructor", "Warm-up runs",
                "Rhythm and timing blocks", "Feedback between blocks", "Afterwards: compare notes with a course visualisation"),
            redAccent = true),
        Profile("conditioning", "General ski conditioning",
            "Time on skis to build ski-specific endurance and comfort, at the intensity your instructor and you agree.",
            listOf("Steady, comfortable effort", "Good form maintained as you tire", "Recovery between runs", "Consistent technique run to run"),
            listOf("Agree intensity with your instructor", "Easy warm-up runs", "Work blocks with full rests",
                "Stop when form drops", "Note how you felt"), redAccent = false),
    )

    fun byId(id: String?): Profile? = ALL.firstOrNull { it.id == id }
}
