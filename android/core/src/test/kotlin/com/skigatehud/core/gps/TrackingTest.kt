package com.skigatehud.core.gps

import com.skigatehud.core.geo.Geo
import com.skigatehud.core.geo.GeoPoint
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Synthetic GPS fixes for tests: straight descent from [start] at [speedMps]. */
object FakeGps {
    val START = GeoPoint(47.1300, 10.2650, 2000.0)

    fun descent(
        seconds: Int, speedMps: Double, accuracyM: Double = 4.0, noiseM: Double = 0.0, doppler: Boolean = true,
        bearing: Double = 160.0, startNanos: Long = 1_000_000_000L, seed: Long = 1, dropPerM: Double = 0.25,
        source: FixSource = FixSource.GPS,
    ): List<GpsFix> {
        val rnd = Random(seed)
        return (0..seconds).map { t ->
            val ideal = Geo.destination(START, bearing, speedMps * t)
            val noisy = if (noiseM > 0) Geo.destination(ideal, rnd.nextDouble() * 360, rnd.nextGaussian().let { kotlin.math.abs(it) } * noiseM) else ideal
            GpsFix(
                timeMs = 1_700_000_000_000L + t * 1000L, elapsedNanos = startNanos + t * 1_000_000_000L,
                lat = noisy.lat, lon = noisy.lon, altitudeM = 2000.0 - speedMps * t * dropPerM,
                accuracyM = accuracyM, speedMps = if (doppler) speedMps else null, speedAccuracyMps = if (doppler) 0.3 else null,
                source = source,
            )
        }
    }
}

class TrackingTest {

    @Test fun qualityGrades() {
        val f = FakeGps.descent(0, 0.0, accuracyM = 3.0).first()
        assertEquals(GpsLevel.GOOD, GpsQuality.classify(f, f.elapsedNanos).level)
        assertEquals(GpsLevel.FAIR, GpsQuality.classify(f.copy(accuracyM = 12.0), f.elapsedNanos).level)
        val bad = GpsQuality.classify(f.copy(accuracyM = 40.0), f.elapsedNanos)
        assertEquals(GpsLevel.INSUFFICIENT, bad.level); assertTrue(!bad.usable)
        assertEquals(GpsLevel.INSUFFICIENT, GpsQuality.classify(f.copy(accuracyM = null), f.elapsedNanos).level)
        assertEquals(GpsLevel.STALE, GpsQuality.classify(f, f.elapsedNanos + 6_000_000_000L).level)
        assertEquals(GpsLevel.NO_FIX, GpsQuality.classify(null, 0).level)
        assertEquals(GpsLevel.NO_RECEIVER, GpsQuality.classify(null, 0, hasReceiver = false).level)
        assertEquals(GpsLevel.INSUFFICIENT, GpsQuality.classify(f.copy(source = FixSource.NETWORK), f.elapsedNanos).level)
    }

    @Test fun dopplerSpeedIsUsedDirectly() {
        val est = SpeedEstimator()
        val fixes = FakeGps.descent(5, 10.0)
        val s = fixes.map { est.update(it) }.last()
        assertEquals(SpeedSource.DOPPLER, s.source)
        assertEquals(36.0, s.kmh!!, 0.01)
    }

    @Test fun speedDerivedFromPositionsWithoutDoppler() {
        val est = SpeedEstimator()
        val results = FakeGps.descent(6, 12.0, doppler = false).map { est.update(it) }
        assertNull(results[0].mps, "a single fix has no speed")
        assertNull(results[1].mps, "needs at least a 2 s window")
        val last = results.last()
        assertEquals(SpeedSource.POSITIONS, last.source)
        assertEquals(12.0, last.mps!!, 0.2)
    }

    @Test fun poorAccuracyGivesNoSpeed() {
        val est = SpeedEstimator()
        val s = FakeGps.descent(5, 10.0, accuracyM = 30.0).map { est.update(it) }.last()
        assertNull(s.mps); assertEquals(SpeedSource.NONE, s.source)
    }

    @Test fun networkFixesNeverGiveSpeed() {
        val est = SpeedEstimator()
        val s = FakeGps.descent(5, 10.0, accuracyM = 5.0, source = FixSource.NETWORK).map { est.update(it) }.last()
        assertNull(s.mps)
    }

    @Test fun stationaryJitterDoesNotAddDistance() {
        val acc = DistanceAccumulator()
        val est = SpeedEstimator()
        // Standing still for 10 minutes with 4 m noise and Doppler ~0.
        FakeGps.descent(600, 0.0, accuracyM = 5.0, noiseM = 3.0, doppler = true).forEach { acc.add(it, est.update(it)) }
        assertTrue(acc.distanceM < 25.0, "jitter accumulated ${acc.distanceM} m")
        assertEquals(0.0, acc.movingSeconds, 1e-9)
    }

    @Test fun stationaryJitterWithoutDopplerStaysSmall() {
        val acc = DistanceAccumulator()
        val est = SpeedEstimator()
        FakeGps.descent(600, 0.0, accuracyM = 5.0, noiseM = 3.0, doppler = false).forEach { acc.add(it, est.update(it)) }
        assertTrue(acc.distanceM < 60.0, "jitter accumulated ${acc.distanceM} m over 10 min")
    }

    @Test fun walkingWithoutDopplerIsStillCounted() {
        val acc = DistanceAccumulator()
        val est = SpeedEstimator()
        FakeGps.descent(300, 1.4, accuracyM = 5.0, noiseM = 2.0, doppler = false).forEach { acc.add(it, est.update(it)) }
        assertEquals(420.0, acc.distanceM, 40.0)
    }

    @Test fun recorderMeasuresDistanceTimeAndMaxSpeed() {
        val r = RunRecorder()
        val fixes = FakeGps.descent(60, 15.0, noiseM = 1.0)
        r.start(fixes.first().elapsedNanos, 0L)
        fixes.forEach { r.onFix(it) }
        val now = fixes.last().elapsedNanos
        val live = r.live(now)
        assertEquals(60.0, live.elapsedSeconds, 1e-6)
        assertEquals(900.0, live.distanceM, 30.0)
        assertEquals(15.0, r.maxSpeedMps, 1e-6)
        assertEquals(61, live.pointCount)
    }

    @Test fun pauseExcludesTimeAndDoesNotBridgeGap() {
        val r = RunRecorder()
        val a = FakeGps.descent(20, 10.0)
        r.start(a.first().elapsedNanos, 0L)
        a.forEach { r.onFix(it) }
        r.pause(a.last().elapsedNanos)
        // While paused the skier rides a lift 500 m away: not recorded.
        val lift = FakeGps.descent(30, 10.0, startNanos = a.last().elapsedNanos + 1_000_000_000L, bearing = 340.0)
        lift.forEach { r.onFix(it) }
        val resumeAt = lift.last().elapsedNanos + 1_000_000_000L
        r.resume(resumeAt)
        val b = FakeGps.descent(10, 10.0, startNanos = resumeAt, bearing = 70.0)
        b.forEach { r.onFix(it) }
        val run = r.stop(b.last().elapsedNanos, "test")
        assertEquals(30.0, run.activeSeconds!!, 1e-6)
        assertEquals(RecordingState.STOPPED, r.state)
        assertEquals(setOf(0, 1), run.points.map { it.segment }.toSet())
        // 20 s + 10 s at 10 m/s; the gap between segments is not counted.
        assertEquals(300.0, r.distanceM, 15.0)
    }

    @Test fun statsFromRecordedRun() {
        val r = RunRecorder()
        val fixes = FakeGps.descent(90, 12.0, noiseM = 1.0)
        r.start(fixes.first().elapsedNanos, 0L)
        fixes.forEach { r.onFix(it) }
        val run = r.stop(fixes.last().elapsedNanos, "stats")
        val s = RunStats.of(run)
        assertEquals(90.0, s.durationSeconds, 1e-6)
        assertEquals(r.distanceM, s.distanceM, 1e-6)
        assertEquals(43.2, s.maxSpeedKmh!!, 0.01)
        assertEquals(43.2, s.avgMovingSpeedKmh!!, 2.0)
        assertEquals(270.0, s.verticalRangeM!!, 1.0) // 1080 m * 0.25
        assertEquals(270.0, s.totalDescentM!!, 6.0)
        assertEquals(100.0, s.usablePercent, 1e-9)
        assertTrue(!s.lowConfidence)
    }

    @Test fun statsFlagLowConfidence() {
        val fixes = FakeGps.descent(30, 10.0, accuracyM = 25.0)
        val r = RunRecorder(); r.start(fixes.first().elapsedNanos, 0L); fixes.forEach { r.onFix(it) }
        val s = RunStats.of(r.stop(fixes.last().elapsedNanos, "bad"))
        assertTrue(s.lowConfidence)
        assertNull(s.maxSpeedKmh)
        assertEquals(0.0, s.distanceM, 1e-9)
    }
}
