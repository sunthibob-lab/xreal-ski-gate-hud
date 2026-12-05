package com.skigatehud.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RunSessionTest {
    private fun RunSession.run(seconds: Double, dt: Double = 1.0 / 60) {
        var t = 0.0
        while (t < seconds) { update(dt); t += dt }
    }

    @Test fun readyUntilStarted() {
        val s = RunSession(CourseLevel.BEGINNER)
        s.run(2.0)
        assertEquals(RunStatus.READY, s.status)
        assertEquals(0.0, s.distanceM)
        assertEquals(0.0, s.elapsedSeconds)
    }

    @Test fun speedRampsSmoothlyToTarget() {
        val s = RunSession(CourseLevel.BEGINNER)
        s.start()
        s.run(0.5)
        val early = s.motion.speedKmh
        assertTrue(early > 0 && early < s.motion.targetKmh)
        s.run(5.0)
        assertEquals(s.motion.targetKmh, s.motion.speedKmh, 1e-6)
    }

    @Test fun pauseFreezesTimeAndDistance() {
        val s = RunSession(CourseLevel.BEGINNER)
        s.start(); s.run(3.0)
        s.pause()
        val d = s.distanceM; val t = s.elapsedSeconds
        s.run(2.0)
        assertEquals(RunStatus.PAUSED, s.status)
        assertEquals(d, s.distanceM); assertEquals(t, s.elapsedSeconds)
        assertEquals(0.0, s.motion.speedKmh, 1e-9) // decelerated to rest
        s.toggleStartPause()
        assertEquals(RunStatus.RUNNING, s.status)
    }

    @Test fun countsEveryGateAndFinishes() {
        val s = RunSession(CourseLevel.ADVANCED)
        val passed = mutableListOf<Int>()
        var finished = false
        s.onGatePassed = { passed += it.index }
        s.onFinished = { finished = true }
        s.start()
        s.run(300.0)
        assertEquals(RunStatus.FINISHED, s.status)
        assertTrue(finished)
        assertEquals((0 until CourseLevel.ADVANCED.gateCount).toList(), passed)
        val snap = s.snapshot()
        assertEquals(snap.totalGates, snap.gatesPassed)
        assertNull(snap.nextGate)
        assertEquals("FINISH", HudFormat.gateColor(snap.currentGateColor))
    }

    @Test fun nextGateColourAlternates() {
        val s = RunSession(CourseLevel.BEGINNER)
        assertEquals(GateColor.RED, s.snapshot().currentGateColor)
        s.start()
        while (s.gatesPassed == 0) s.update(1.0 / 60)
        assertEquals(GateColor.BLUE, s.snapshot().currentGateColor)
    }

    @Test fun speedLimitsFollowLevel() {
        val s = RunSession(CourseLevel.BEGINNER)
        repeat(50) { s.adjustSpeed(5.0) }
        assertEquals(CourseLevel.BEGINNER.maxSpeedKmh, s.motion.targetKmh)
        repeat(50) { s.adjustSpeed(-5.0) }
        assertEquals(CourseLevel.BEGINNER.minSpeedKmh, s.motion.targetKmh)
    }

    @Test fun cannotSwitchCourseWhileRunning() {
        val s = RunSession(CourseLevel.BEGINNER)
        s.start()
        assertFalse(s.selectLevel(CourseLevel.ADVANCED))
        s.pause()
        assertTrue(s.selectLevel(CourseLevel.ADVANCED))
        assertEquals(CourseLevel.ADVANCED, s.course.level)
        assertEquals(RunStatus.READY, s.status)
        assertEquals(CourseLevel.ADVANCED.defaultSpeedKmh, s.motion.targetKmh)
    }

    @Test fun resetReturnsToStart() {
        val s = RunSession(CourseLevel.BEGINNER)
        s.start(); s.run(10.0); s.reset()
        assertEquals(RunStatus.READY, s.status)
        assertEquals(0, s.gatesPassed)
        assertEquals(0.0, s.distanceM)
    }

    @Test fun largeFrameGapsAreClamped() {
        val s = RunSession(CourseLevel.BEGINNER)
        s.start(); s.update(5.0)
        assertTrue(s.elapsedSeconds <= 0.1 + 1e-9)
    }

    @Test fun hudFormatting() {
        assertEquals("0:00.0", HudFormat.time(0.0))
        assertEquals("1:07.4", HudFormat.time(67.45))
        assertEquals("43", HudFormat.speed(42.6))
        assertEquals("3/12", HudFormat.gates(3, 12))
    }
}
