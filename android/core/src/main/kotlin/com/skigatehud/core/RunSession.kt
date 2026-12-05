package com.skigatehud.core

enum class RunStatus(val label: String) {
    READY("READY"), RUNNING("RUNNING"), PAUSED("PAUSED"), FINISHED("FINISHED")
}

/** Immutable view of a run, safe to hand to the render thread. */
data class RunSnapshot(
    val course: Course,
    val status: RunStatus,
    val distanceM: Double,
    val lateralM: Double,
    val speedKmh: Double,
    val targetSpeedKmh: Double,
    val elapsedSeconds: Double,
    val gatesPassed: Int,
    /** Next gate to pass, or null once all gates are behind the skier. */
    val nextGate: Gate?,
    /** Elapsed time when the most recent gate was passed (drives a flash effect). */
    val lastGatePassedAt: Double,
    val motionLabel: String,
) {
    val totalGates: Int get() = course.gates.size
    val currentGateColor: GateColor? get() = nextGate?.color
}

/**
 * Drives one slalom run. Not thread-safe: call every method from one thread
 * (the UI thread in the Android app) and share [snapshot] results instead.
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
    var gatesPassed = 0
        private set
    private var lastGatePassedAt = -10.0

    /** Called whenever a gate is passed (index of the gate). */
    var onGatePassed: ((Gate) -> Unit)? = null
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
        lastGatePassedAt = -10.0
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

    /** Advance the simulation by [dtSeconds] (clamped to avoid jumps after stalls). */
    fun update(dtSeconds: Double) {
        val dt = dtSeconds.coerceIn(0.0, 0.1)
        val running = status == RunStatus.RUNNING
        motion.step(dt, running)
        if (!running) return

        elapsedSeconds += dt
        distanceM += motion.speedMps * dt

        while (gatesPassed < course.gates.size && distanceM >= course.gates[gatesPassed].distanceM) {
            val gate = course.gates[gatesPassed]
            gatesPassed++
            lastGatePassedAt = elapsedSeconds
            onGatePassed?.invoke(gate)
        }
        if (distanceM >= course.lengthM) {
            distanceM = course.lengthM
            status = RunStatus.FINISHED
            motion.reset()
            onFinished?.invoke()
        }
    }

    fun snapshot() = RunSnapshot(
        course = course,
        status = status,
        distanceM = distanceM,
        lateralM = course.lateralAt(distanceM),
        speedKmh = motion.speedKmh,
        targetSpeedKmh = motion.targetKmh,
        elapsedSeconds = elapsedSeconds,
        gatesPassed = gatesPassed,
        nextGate = course.gates.getOrNull(gatesPassed),
        lastGatePassedAt = lastGatePassedAt,
        motionLabel = motion.label,
    )
}

private fun SimulatedMotionSource.applyLimits(level: CourseLevel) {
    minKmh = level.minSpeedKmh
    maxKmh = level.maxSpeedKmh
}
