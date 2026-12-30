package com.skigatehud.core.indoor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class IndoorTrainingTest {

    @Test fun sevenProfilesWithObjectivesAndStructure() {
        val titles = TrainingProfiles.ALL.map { it.title }
        assertEquals(listOf("Beginner fundamentals", "Parallel turns", "Short-radius turns", "Long-radius turns",
            "Carving practice", "Slalom technique", "General ski conditioning"), titles)
        for (p in TrainingProfiles.ALL) {
            assertTrue(p.title, p.description.isNotBlank() && p.objectives.isNotEmpty() && p.sessionStructure.isNotEmpty())
            assertEquals(p, TrainingProfiles.byId(p.id))
        }
        assertEquals(TrainingProfiles.ALL.size, TrainingProfiles.ALL.map { it.id }.toSet().size)
        assertTrue(TrainingProfiles.DISCLAIMER.contains("not coaching instructions"))
    }

    @Test fun editedObjectivesReplaceDefaultsOnlyForThatProfile() {
        var log = TrainingLog()
        assertEquals(TrainingProfiles.byId("carving")!!.objectives, log.objectivesFor("carving"))
        log = log.withSettings(ProfileSettings("carving", listOf("My own goal"), listOf(FeedbackNote(5L, "Hands forward"))))
        assertEquals(listOf("My own goal"), log.objectivesFor("carving"))
        assertEquals(TrainingProfiles.byId("slalom")!!.objectives, log.objectivesFor("slalom"))
        assertEquals("Hands forward", log.settingsFor("carving").feedback.single().text)
    }

    @Test fun jsonRoundTripKeepsEverythingAndMissingNumbersStayMissing() {
        val plan = TrainingPlan("p1", 1000L, "slalom", "Tight.gpx", listOf("Early edge change", "Quiet hands"),
            "Notes with \"quotes\"\nand a line break", TrainingPlan.DEFAULT_CHECKLIST.mapIndexed { i, c -> c.copy(checked = i % 2 == 0) },
            "Ask about pole plant")
        val s1 = TrainingSession("s1", 2000L, "slalom", "Timing", "Tight.gpx", "p1", 45, 12, "Rhythm", "Upper body", "Looser ankles", "ok",
            4, listOf(Goal("Early edge change", true), Goal("Quiet hands", false), Goal("Unreviewed")))
        val s2 = TrainingSession("s2", 3000L, "carving") // nothing entered
        val log = TrainingLog(listOf(plan), listOf(s1, s2), listOf(ProfileSettings("slalom", listOf("A", "B"), listOf(FeedbackNote(7L, "Feet")))), "p1")
        val back = TrainingLogJson.read(TrainingLogJson.write(log))
        assertEquals(log, back)
        assertNull(back.sessions[1].durationMin); assertNull(back.sessions[1].repetitions); assertNull(back.sessions[1].feeling)
    }

    @Test fun loggingTheSessionOfTheActivePlanClearsIt() {
        val plan = TrainingPlan("p1", 1L, "parallel")
        var log = TrainingLog().withPlan(plan)
        assertEquals(plan, log.activePlan)
        log = log.withSession(TrainingSession("s", 2L, "parallel", planId = "p1"))
        assertNull(log.activePlan)
        assertEquals(1, log.sessions.size)
        assertEquals(0, log.withoutSession("s").sessions.size)
    }

    @Test fun progressCountsOnlyWhatWasEntered() {
        val tz = TimeZone.getTimeZone("America/Chicago")
        val day = 86_400_000L
        val now = 1_766_000_000_000L // Dec 2025
        val sessions = listOf(
            TrainingSession("a", now - 20 * day, "slalom", durationMin = 30, repetitions = 10, feeling = 3, goals = listOf(Goal("x", true), Goal("y", false))),
            TrainingSession("b", now - 2 * day, "slalom", durationMin = 45, feeling = 4),
            TrainingSession("c", now - day, "carving", repetitions = 8, goals = listOf(Goal("z"))),
        )
        val p = TrainingProgress.of(sessions, now, tz)
        assertEquals(3, p.sessions)
        assertEquals(75, p.totalMinutes); assertEquals(1, p.sessionsWithoutDuration)
        assertEquals(18, p.totalRepetitions); assertEquals(1, p.sessionsWithoutRepetitions)
        assertEquals(mapOf("slalom" to 2, "carving" to 1), p.perProfile)
        assertEquals(listOf(30.0, 45.0), p.minutesSeries.map { it.second })
        assertEquals(listOf(10.0, 8.0), p.repetitionsSeries.map { it.second })
        assertEquals(listOf(3.0, 4.0), p.feelingSeries.map { it.second })
        assertEquals(1, p.goalsAchieved); assertEquals(2, p.goalsReviewed)
        assertEquals(TrainingProgress.WEEKS, p.sessionsPerWeek.size)
        assertEquals(3, p.sessionsPerWeek.sumOf { it.second })
        assertTrue(p.sessionsPerWeek.zipWithNext().all { (x, y) -> x.first < y.first })
        val empty = TrainingProgress.of(emptyList(), now, tz)
        assertEquals(0, empty.sessions); assertTrue(empty.minutesSeries.isEmpty())
    }

    @Test fun noEquipmentIntegration() {
        assertEquals(AlpineFactory.Integration.NONE, AlpineFactory.INTEGRATION)
        assertEquals(4, AlpineFactory.INTEGRATION_CONDITIONS.size)
    }
}
