package com.skigatehud.core.indoor

import com.skigatehud.core.GateColor
import com.skigatehud.core.geo.Geo
import com.skigatehud.core.geo.Gpx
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

    @Test fun virtualCourseFollowsTheSpecAndIsMarkedVirtual() {
        val spec = IndoorCourse.Spec("Tight rhythm", gateCount = 12, spacingM = 7.0, courseWidthM = 3.0, pitchDeg = 16.0, firstBlue = true, gateWidthM = 3.5)
        val c = IndoorCourse.build(spec)
        assertTrue(IndoorCourse.isVirtual(c))
        assertEquals(12, c.gates.size)
        assertEquals(GateColor.BLUE, c.gates[0].color); assertEquals(GateColor.RED, c.gates[1].color)
        for ((a, b) in c.gates.zipWithNext()) assertEquals(Math.hypot(7.0, 3.0), Geo.distanceM(a.point, b.point), 0.05)
        assertEquals(16.0, c.slopeDeg!!, 1e-9)
        assertEquals(7.0 * 13, Geo.distanceM(c.start!!, c.finish!!), 0.05)
        val back = IndoorCourse.specOf(c)!!
        assertEquals(spec, back)
        assertEquals("12 gates · 7 m apart · 3 m wide · 16° · blue first", IndoorCourse.describe(c))
        // Survives the GPX file the app stores courses in.
        val reread = Gpx.read(Gpx.writeCourse(c).byteInputStream(), "x").course!!
        assertTrue(IndoorCourse.isVirtual(reread))
        assertEquals(spec, IndoorCourse.specOf(reread))
    }

    @Test fun virtualCourseLimitsAndGround() {
        val c = IndoorCourse.build(IndoorCourse.Spec(gateCount = 500, spacingM = 1.0, courseWidthM = 99.0, pitchDeg = 80.0))
        assertEquals(IndoorCourse.MAX_GATES, c.gates.size)
        val s = IndoorCourse.specOf(c)!!
        assertEquals(IndoorCourse.MIN_SPACING_M, s.spacingM, 1e-9)
        assertEquals(IndoorCourse.MAX_WIDTH_M, s.courseWidthM, 1e-9)
        assertEquals(IndoorCourse.MAX_PITCH_DEG, s.pitchDeg, 1e-9)
        // The imaginary slope falls along the course (south): ground ahead is lower.
        val g = IndoorCourse.ground(c)
        assertTrue(g.heightAt(com.skigatehud.core.geo.Enu(0.0, -10.0)) < g.heightAt(com.skigatehud.core.geo.Enu(0.0, 0.0)))
        assertFalse(IndoorCourse.isVirtual(c.copy(hill = "Buck Hill")))
        assertNull(IndoorCourse.specOf(c.copy(hill = null)))
        assertTrue(IndoorCourse.notes(IndoorCourse.Spec(spacingM = 5.0, courseWidthM = 0.5)).size >= 2)
    }

    @Test fun noEquipmentIntegration() {
        assertEquals(AlpineFactory.Integration.NONE, AlpineFactory.INTEGRATION)
        assertEquals(4, AlpineFactory.INTEGRATION_CONDITIONS.size)
    }
}
