package com.skigatehud.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CourseTest {
    @Test fun gatesAlternateRedBlueAndSides() {
        val c = TreadmillCourse.build(TreadmillSettings(gateCount = 12))
        assertEquals(12, c.gates.size)
        c.gates.forEachIndexed { i, g -> assertEquals(if (i % 2 == 0) GateColor.RED else GateColor.BLUE, g.color) }
        c.gates.zipWithNext().forEach { (a, b) -> assertTrue(a.centerX * b.centerX < 0) }
        assertEquals(GateColor.FINISH, c.finish.color)
        assertTrue(c.finish.distanceM > c.gates.last().distanceM)
    }

    @Test fun steadyRhythmPutsGatesExactlyOneIntervalApart() {
        val st = TreadmillSettings(secondsBetweenGates = 1.5, gateCount = 10)
        val c = TreadmillCourse.build(st)
        for ((a, b) in c.gates.zipWithNext()) assertEquals(1.5, (b.distanceM - a.distanceM) / st.approachMps, 1e-9)
        assertEquals(TreadmillCourse.leadInSeconds(st), c.gates[0].distanceM / st.approachMps, 1e-9)
        assertTrue(c.gates[0].distanceM >= TreadmillCourse.MIN_LEAD_IN_M - 1e-9)
        assertEquals(TreadmillCourse.SPACING_M / 1.5, st.approachMps, 1e-12)
    }

    @Test fun variedRhythmStaysWithin20Percent() {
        val st = TreadmillSettings(secondsBetweenGates = 1.0, gateCount = 60, rhythm = Rhythm.VARIED)
        val gaps = TreadmillCourse.build(st).gates.zipWithNext().map { (a, b) -> (b.distanceM - a.distanceM) / st.approachMps }
        assertTrue(gaps.all { it in 0.8..1.2 }, gaps.toString())
        assertFalse(gaps.all { abs(it - 1.0) < 1e-9 })
        assertEquals(TreadmillCourse.build(st).gates, TreadmillCourse.build(st).gates) // deterministic
    }

    @Test fun offsetSetsTheGateSide() {
        for (o in GateOffset.entries) assertTrue(TreadmillCourse.build(TreadmillSettings(offset = o)).gates.all { abs(abs(it.centerX) - o.offsetM) < 1e-9 })
    }

    @Test fun settingsAreClamped() {
        val s = TreadmillSettings(secondsBetweenGates = 0.1, gateCount = 9999, countInSeconds = 0).clamped()
        assertEquals(TreadmillSettings.MIN_INTERVAL_S, s.secondsBetweenGates)
        assertEquals(TreadmillSettings.MAX_GATES, s.gateCount)
        assertEquals(TreadmillSettings.MIN_COUNT_IN_S, s.countInSeconds)
        assertEquals(1.3, TreadmillSettings(secondsBetweenGates = 1.27).clamped().secondsBetweenGates, 1e-9)
    }

    @Test fun lineThroughGateCentres() {
        val c = TreadmillCourse.build(TreadmillSettings())
        for (g in c.gates) assertTrue(abs(c.lateralAt(g.distanceM) - g.centerX) < 1e-9)
        assertEquals(0.0, c.lateralAt(0.0))
    }
}
