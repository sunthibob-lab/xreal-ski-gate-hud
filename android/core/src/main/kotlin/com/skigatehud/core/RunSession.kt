package com.skigatehud.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class RunStatus(val label: String) {
    READY("READY"), RUNNING("RUNNING"), PAUSED("PAUSED"), FINISHED("FINISHED")
}

/** Immutable view of a run, safe to hand to the render thread. */
data class RunSnapshot(
    val course: Course,
    val status: RunStatus,
    val distanceM: Double,
    /** Skier's lateral position (metres, + = right). Driven by steering, or by auto-steer. */
    val lateralM: Double,
    /** Skier's lateral velocity (m/s); with forward speed this gives the heading. */
    val lateralVelocityMps: Double,
    val speedKmh: Double,
    val targetSpeedKmh: Double,
    val elapsedSeconds: Double,
    /** Gates reached so far (cleared + missed). */
    val gatesPassed: Int,
    val gatesCleared: Int,
    val gatesMissed: Int,
    /** Next gate to pass, or null once all gates are behind the skier. */
    val nextGate: Gate?,
    /** Elapsed time when the most recent gate was cleared (drives a green flash). */
    val lastGatePassedAt: Double,
    /** Elapsed time when the most recent gate was missed (drives a red flash). */
    val lastGateMissedAt: Double,
    val steer: Double,
    val autoSteer: Boolean,
    val motionLabel: String,
) {
    val totalGates: Int get() = course.gates.size
    val currentGateColor: GateColor? get() = nextGate?.color
}

/**
 * Drives one slalom run. Not thread-safe: call every method from one thread
 * (the UI thread in the Android app) and share [snapshot] results instead.
 *
 * Forward motion comes from [motion] (simulated speed). Lateral motion comes
 * from the player's [steer] input (-1 = hard left .. +1 = hard right), or from
 * the built-in racing line when [autoSteer] is on. A gate is cleared when the
 * skier is between its poles at the moment it is reached, otherwise missed.
 */
class RunSession(level: CourseLevel, private val seed: Long = 7L) {

    var course: Course = Course.generate(level, seed)
        private set

    val motion = SimulatedMotionSource(level.defaultSpeedKmh).also { it.applyLimits(level) }

    var status = RunStatus.READY
        private set
    var distanceM = 0.0
        private set
    var elapsedSeconds = 0.0
        private set
    /** Gates reached (cleared + missed). */
    var gatesPassed = 0
        private set
    var gatesCleared = 0
        private set
    var gatesMissed = 0
        private set
    var lateralM = 0.0
        private set
    var lateralVelocityMps = 0.0
        private set
    private var lastGatePassedAt = -10.0
    private var lastGateMissedAt = -10.0

    /** Player steering input in -1..1. Held at its last value until changed. */
    var steer: Double = 0.0
        set(value) { field = value.coerceIn(-1.0, 1.0) }

    /** When true the skier follows the ideal racing line (hands-free mode). */
    var autoSteer: Boolean = false

    /** Called whenever a gate is reached; `cleared` is false for a missed gate. */
    var onGatePassed: ((gate: Gate, cleared: Boolean) -> Unit)? = null
    var onFinished: (() -> Unit)? = null

    fun start() {
        when (status) {
            RunStatus.READY, RunStatus.PAUSED -> status = RunStatus.RUNNING
            RunStatus.FINISHED -> { reset(); status = RunStatus.RUNNING }
            RunStatus.RUNNING -> Unit
        }
    }

    fun pause() {
        if (status == RunStatus.RUNNING) status = RunStatus.PAUSED
    }

    fun toggleStartPause() = if (status == RunStatus.RUNNING) pause() else start()

    /** Back to the start line of the current course. */
    fun reset() {
        status = RunStatus.READY
        distanceM = 0.0
        elapsedSeconds = 0.0
        gatesPassed = 0
        gatesCleared = 0
        gatesMissed = 0
        lateralM = 0.0
        lateralVelocityMps = 0.0
        lastGatePassedAt = -10.0
        lastGateMissedAt = -10.0
        motion.reset()
    }

    /** Switch difficulty. Only allowed when not running; returns true if switched. */
    fun selectLevel(level: CourseLevel): Boolean {
        if (status == RunStatus.RUNNING) return false
        course = Course.generate(level, seed)
        motion.applyLimits(level)
        motion.setTarget(level.defaultSpeedKmh)
        reset()
        return true
    }

    fun adjustSpeed(deltaKmh: Double) = motion.adjustTarget(deltaKmh)

    /** Fastest sideways speed the skier can carve at the current forward speed. */
    fun maxLateralMps(): Double = max(MIN_LATERAL_MPS, motion.speedMps * CARVE_RATIO)

    /** Advance the simulation by [dtSeconds] (clamped to avoid jumps after stalls). */
    fun update(dtSeconds: Double) {
        val dt = dtSeconds.coerceIn(0.0, 0.1)
        val running = status == RunStatus.RUNNING
        motion.step(dt, running)
        if (!running) return

        elapsedSeconds += dt
        val prevDistance = distanceM
        distanceM += motion.speedMps * dt
        stepLateral(dt)

        while (gatesPassed < course.gates.size && distanceM >= course.gates[gatesPassed].distanceM) {
            val gate = course.gates[gatesPassed]
            // Lateral position at the moment of crossing (interpolated within this frame).
            val t = if (distanceM > prevDistance) (gate.distanceM - prevDistance) / (distanceM - prevDistance) else 1.0
            val xAtGate = lateralM - lateralVelocityMps * dt * (1 - t.coerceIn(0.0, 1.0))
            val cleared = abs(xAtGate - gate.centerX) <= gate.widthM / 2 - SceneStyle.POLE_THICKNESS / 2
            gatesPassed++
            if (cleared) { gatesCleared++; lastGatePassedAt = elapsedSeconds } else { gatesMissed++; lastGateMissedAt = elapsedSeconds }
            onGatePassed?.invoke(gate, cleared)
        }
        if (distanceM >= course.lengthM) {
            distanceM = course.lengthM
            status = RunStatus.FINISHED
            motion.reset()
            lateralVelocityMps = 0.0
            onFinished?.invoke()
        }
    }

    private fun stepLateral(dt: Double) {
        val maxLat = maxLateralMps()
        val desired = if (autoSteer) {
            // Head for the centre of the next gate (or the finish) so it is reached in time.
            val target = course.gates.getOrNull(gatesPassed) ?: course.finish
            val timeToGate = max((target.distanceM - distanceM) / max(motion.speedMps, 0.5), 0.2)
            ((target.centerX - lateralM) / timeToGate).coerceIn(-maxLat, maxLat)
        } else {
            steer * maxLat
        }
        // Edges respond quickly but not instantly: smooth, ski-like carving.
        val blend = min(1.0, dt / STEER_RESPONSE_S)
        lateralVelocityMps += (desired - lateralVelocityMps) * blend
        lateralM = (lateralM + lateralVelocityMps * dt).coerceIn(-PISTE_HALF_WIDTH_M, PISTE_HALF_WIDTH_M)
        if (abs(lateralM) >= PISTE_HALF_WIDTH_M) lateralVelocityMps = 0.0
    }

    fun snapshot() = RunSnapshot(
        course = course,
        status = status,
        distanceM = distanceM,
        lateralM = lateralM,
        lateralVelocityMps = lateralVelocityMps,
        speedKmh = motion.speedKmh,
        targetSpeedKmh = motion.targetKmh,
        elapsedSeconds = elapsedSeconds,
        gatesPassed = gatesPassed,
        gatesCleared = gatesCleared,
        gatesMissed = gatesMissed,
        nextGate = course.gates.getOrNull(gatesPassed),
        lastGatePassedAt = lastGatePassedAt,
        lastGateMissedAt = lastGateMissedAt,
        steer = steer,
        autoSteer = autoSteer,
        motionLabel = motion.label,
    )

    companion object {
        /** Sideways speed as a fraction of forward speed at full steering lock (~37° carve). */
        const val CARVE_RATIO = 0.75
        const val MIN_LATERAL_MPS = 2.5
        const val STEER_RESPONSE_S = 0.15
        /** The skier can't leave the piste. */
        const val PISTE_HALF_WIDTH_M = 12.0
    }
}

private fun SimulatedMotionSource.applyLimits(level: CourseLevel) {
    minKmh = level.minSpeedKmh
    maxKmh = level.maxSpeedKmh
}
