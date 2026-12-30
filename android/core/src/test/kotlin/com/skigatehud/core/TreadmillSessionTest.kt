package com.skigatehud.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TreadmillSessionTest {
    private fun run(s: TreadmillSession, seconds: Double) { var t = 0.0; while (t < seconds - 1e-9) { s.update(1.0 / 60); t += 1.0 / 60 } }

    @Test fun countInThenGatesArriveOnTheRhythm() {
        val s = TreadmillSession(TreadmillSettings(secondsBetweenGates = 1.0, gateCount = 5, countInSeconds = 3))
        val ticks = ArrayList<Int>(); val gateTimes = ArrayList<Double>()
        s.onCountdownTick = { ticks += it }
        s.onGatePassed = { gateTimes += s.elapsedSeconds }
        s.start()
        assertEquals(TreadmillStatus.COUNTDOWN, s.status)
        run(s, 1.0)
        assertEquals(0, s.gatesPassed); assertEquals(0.0, s.distanceM) // nothing moves during the count-in
        run(s, 2.05)
        assertEquals(listOf(2, 1, 0), ticks)
        assertEquals(TreadmillStatus.RUNNING, s.status)
        run(s, TreadmillCourse.LEAD_IN_S + 4.5)
        assertEquals(5, s.gatesPassed)
        // First gate at the lead-in, then one per second (within a frame).
        gateTimes.forEachIndexed { i, t -> assertEquals(TreadmillCourse.LEAD_IN_S + i, t, 1.0 / 30) }
        assertNull(s.snapshot().nextGate)
        run(s, TreadmillCourse.FINISH_AFTER_S + 0.1)
        assertEquals(TreadmillStatus.FINISHED, s.status)
    }

    @Test fun pauseFreezesAndStopResets() {
        val s = TreadmillSession(TreadmillSettings(countInSeconds = 3))
        s.start(); run(s, 3.1); run(s, 2.0)
        s.pause(); val d = s.distanceM
        run(s, 5.0); assertEquals(d, s.distanceM)
        s.start(); assertEquals(TreadmillStatus.RUNNING, s.status) // resume: no second count-in
        s.stop(); assertEquals(TreadmillStatus.READY, s.status); assertEquals(0.0, s.distanceM); assertEquals(0, s.gatesPassed)
        // Pausing during the count-in cancels it.
        s.start(); s.pause(); assertEquals(TreadmillStatus.READY, s.status)
    }

    @Test fun settingsChangeOnlyBetweenSets() {
        val s = TreadmillSession()
        assertTrue(s.applySettings(TreadmillSettings(secondsBetweenGates = 2.0, gateCount = 8)))
        assertEquals(8, s.course.gates.size)
        s.start()
        assertFalse(s.applySettings(TreadmillSettings(gateCount = 50)))
        assertEquals(8, s.course.gates.size)
    }

    @Test fun snapshotSaysWhichSideIsNext() {
        val s = TreadmillSession(TreadmillSettings(countInSeconds = 3))
        val snap = s.snapshot()
        assertEquals("LEFT", snap.nextSide); assertEquals("RED · LEFT", HudFormat.nextGate(snap))
        s.start(); run(s, 3.05); run(s, TreadmillCourse.leadInSeconds(s.settings) + 0.05)
        assertEquals("BLUE · RIGHT", HudFormat.nextGate(s.snapshot()))
        assertEquals(1.2 - (s.elapsedSeconds - TreadmillCourse.leadInSeconds(s.settings)), s.snapshot().secondsToNextGate!!, 1e-6)
    }
}
