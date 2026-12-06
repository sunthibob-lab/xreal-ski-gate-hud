package com.skigatehud.core.gps

import kotlin.math.max

enum class RecordingState { IDLE, RECORDING, PAUSED, STOPPED }

/** A recorded fix plus the speed estimated at that moment. */
data class TrackPoint(
    val fix: GpsFix,
    val segment: Int,
    val speedMps: Double?,
    val speedSource: SpeedSource,
)

/** A finished (or imported) run. Statistics are derived by [RunStats.of]. */
data class RecordedRun(
    val name: String,
    val startTimeMs: Long,
    val points: List<TrackPoint>,
    /** Recording time excluding pauses; null for imported files (derived from timestamps). */
    val activeSeconds: Double?,
    val courseName: String? = null,
)

/** What the dashboard shows each update. */
data class LiveStats(
    val state: RecordingState,
    val elapsedSeconds: Double,
    val distanceM: Double,
    val speed: SpeedEstimate,
    val maxSpeedMps: Double,
    val pointCount: Int,
)

/**
 * Records a run from real GPS fixes. Single-threaded: call from one thread.
 * Times come from the monotonic clock passed in by the caller
 * (SystemClock.elapsedRealtimeNanos on Android), so wall-clock changes don't
 * affect the run time.
 */
class RunRecorder {
    var state = RecordingState.IDLE
        private set
    private val points = ArrayList<TrackPoint>()
    private val speedEstimator = SpeedEstimator()
    private val distance = DistanceAccumulator()
    private var segment = 0
    private var activeNanos = 0L
    private var resumedAtNanos = 0L
    private var startTimeMs = 0L
    var lastSpeed: SpeedEstimate = SpeedEstimate.NONE
        private set
    var maxSpeedMps = 0.0
        private set

    val pointCount: Int get() = points.size
    val distanceM: Double get() = distance.distanceM

    fun start(nowNanos: Long, wallClockMs: Long) {
        points.clear(); speedEstimator.reset(); distance.reset()
        segment = 0; activeNanos = 0; maxSpeedMps = 0.0; lastSpeed = SpeedEstimate.NONE
        startTimeMs = wallClockMs
        resumedAtNanos = nowNanos
        state = RecordingState.RECORDING
    }

    fun pause(nowNanos: Long) {
        if (state != RecordingState.RECORDING) return
        activeNanos += nowNanos - resumedAtNanos
        state = RecordingState.PAUSED
    }

    fun resume(nowNanos: Long) {
        if (state != RecordingState.PAUSED) return
        resumedAtNanos = nowNanos
        segment++
        distance.breakSegment(); speedEstimator.reset()
        state = RecordingState.RECORDING
    }

    fun stop(nowNanos: Long, name: String, courseName: String? = null): RecordedRun {
        if (state == RecordingState.RECORDING) activeNanos += nowNanos - resumedAtNanos
        state = RecordingState.STOPPED
        return RecordedRun(name, startTimeMs, points.toList(), activeNanos / 1e9, courseName)
    }

    fun elapsedSeconds(nowNanos: Long): Double = when (state) {
        RecordingState.RECORDING -> (activeNanos + (nowNanos - resumedAtNanos)) / 1e9
        RecordingState.PAUSED, RecordingState.STOPPED -> activeNanos / 1e9
        RecordingState.IDLE -> 0.0
    }

    /** Feed every fix. Recorded only while RECORDING; the speed estimate is always updated. */
    fun onFix(fix: GpsFix): SpeedEstimate {
        val speed = speedEstimator.update(fix)
        lastSpeed = speed
        if (state != RecordingState.RECORDING) return speed
        points += TrackPoint(fix, segment, speed.mps, speed.source)
        distance.add(fix, speed)
        speed.mps?.let { maxSpeedMps = max(maxSpeedMps, it) }
        return speed
    }

    fun live(nowNanos: Long) = LiveStats(state, elapsedSeconds(nowNanos), distance.distanceM, lastSpeed, maxSpeedMps, points.size)
}
