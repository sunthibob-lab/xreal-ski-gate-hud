package com.skigatehud.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CourseTest {
    @Test fun gatesAlternateRedBlue() {
        for (level in CourseLevel.entries) {
            val c = Course.generate(level)
            assertEquals(level.gateCount, c.gates.size)
            c.gates.forEachIndexed { i, g ->
                assertEquals(if (i % 2 == 0) GateColor.RED else GateColor.BLUE, g.color)
            }
            assertEquals(GateColor.FINISH, c.finish.color)
        }
    }

    @Test fun gatesAreOrderedAndAlternateSides() {
        val c = Course.generate(CourseLevel.ADVANCED)
        c.gates.zipWithNext().forEach { (a, b) ->
            assertTrue(b.distanceM > a.distanceM + 5, "gates too close: $a $b")
            assertTrue(a.centerX * b.centerX < 0, "consecutive gates should be on opposite sides")
        }
        assertTrue(c.finish.distanceM > c.gates.last().distanceM)
    }

    @Test fun racingLinePassesThroughGateCentres() {
        val c = Course.generate(CourseLevel.BEGINNER)
        for (g in c.gates) assertTrue(abs(c.lateralAt(g.distanceM) - g.centerX) < 1e-9)
        assertEquals(0.0, c.lateralAt(0.0))
    }

    @Test fun advancedIsHarderThanBeginner() {
        val b = CourseLevel.BEGINNER; val a = CourseLevel.ADVANCED
        assertTrue(a.gateCount > b.gateCount)
        assertTrue(a.gateSpacingM < b.gateSpacingM)
        assertTrue(a.defaultSpeedKmh > b.defaultSpeedKmh)
    }

    @Test fun generationIsDeterministic() {
        assertEquals(Course.generate(CourseLevel.ADVANCED, 3).gates, Course.generate(CourseLevel.ADVANCED, 3).gates)
    }
}
