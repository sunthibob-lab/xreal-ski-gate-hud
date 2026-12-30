package com.skigatehud.core

import kotlin.math.roundToInt
import kotlin.random.Random

/** How far each gate sits from the centre line. */
enum class GateOffset(val label: String, val offsetM: Double) {
    NARROW("Narrow", 0.8), MEDIUM("Medium", 1.3), WIDE("Wide", 1.8);
    fun next(): GateOffset = entries[(ordinal + 1) % entries.size]
}

/** Gate timing: every gate the same interval apart, or each interval varied by up to ±20 %. */
enum class Rhythm(val label: String) {
    STEADY("Steady"), VARIED("Varied ±20 %");
    fun next(): Rhythm = entries[(ordinal + 1) % entries.size]
}

/**
 * Settings for one treadmill set. The user chooses the rhythm ([secondsBetweenGates]); the gates
 * are drawn [TreadmillCourse.SPACING_M] apart, so they approach at SPACING_M / interval. That
 * approach speed is only how the picture moves: the app does not measure the belt or the skier.
 */
data class TreadmillSettings(
    val secondsBetweenGates: Double = 1.2,
    val offset: GateOffset = GateOffset.MEDIUM,
    val gateCount: Int = 30,
    val rhythm: Rhythm = Rhythm.STEADY,
    val countInSeconds: Int = 5,
) {
    /** The same settings kept inside the allowed ranges. */
    fun clamped() = copy(
        secondsBetweenGates = ((secondsBetweenGates * 10).roundToInt() / 10.0).coerceIn(MIN_INTERVAL_S, MAX_INTERVAL_S),
        gateCount = gateCount.coerceIn(MIN_GATES, MAX_GATES),
        countInSeconds = countInSeconds.coerceIn(MIN_COUNT_IN_S, MAX_COUNT_IN_S),
    )

    /** Speed at which the gates move towards the viewer in the picture (m/s). */
    val approachMps: Double get() = TreadmillCourse.SPACING_M / secondsBetweenGates
    val approachKmh: Double get() = approachMps * 3.6

    /** Expected length of the set from "go" to the finish arch (seconds; ≈ when the rhythm varies). */
    val durationSeconds: Double get() = TreadmillCourse.leadInSeconds(this) + (gateCount - 1) * secondsBetweenGates + TreadmillCourse.FINISH_AFTER_S

    companion object {
        const val MIN_INTERVAL_S = 0.6
        const val MAX_INTERVAL_S = 3.0
        const val INTERVAL_STEP_S = 0.1
        const val MIN_GATES = 5
        const val MAX_GATES = 200
        const val MIN_COUNT_IN_S = 3
        const val MAX_COUNT_IN_S = 15
    }
}

/** Builds the gate set for [TreadmillSettings]. */
object TreadmillCourse {
    /** Distance between gates in the picture (metres). */
    const val SPACING_M = 7.0
    const val GATE_WIDTH_M = 1.4
    /** The first gate reaches the viewer at least this long after "go"… */
    const val LEAD_IN_S = 2.0
    /** …and starts at least this far ahead, so even wide gates at a slow rhythm start in view. */
    const val MIN_LEAD_IN_M = 12.0
    /** The finish arch arrives this long after the last gate. */
    const val FINISH_AFTER_S = 1.5
    /** At most this many gates are drawn ahead, so the glasses view stays uncluttered. */
    const val GATES_AHEAD = 6
    /**
     * Gates are "hit" (counter, clack, flash, knock) on a line this far in front of the eye, so the
     * hit can be seen: a gate level with you would be beside you, outside the glasses' view.
     */
    const val HIT_ZONE_M = 5.0

    /** Seconds from "go" until the first gate reaches the viewer. */
    fun leadInSeconds(settings: TreadmillSettings): Double = maxOf(LEAD_IN_S, MIN_LEAD_IN_M / settings.clamped().approachMps)

    fun build(settings: TreadmillSettings, seed: Long = 7L): Course {
        val s = settings.clamped()
        val v = s.approachMps
        val rnd = Random(seed)
        var t = leadInSeconds(s)
        val gates = (0 until s.gateCount).map { i ->
            if (i > 0) t += s.secondsBetweenGates * if (s.rhythm == Rhythm.VARIED) 1 + (rnd.nextDouble() * 2 - 1) * 0.2 else 1.0
            val side = if (i % 2 == 0) -1.0 else 1.0
            Gate(i, t * v, side * s.offset.offsetM, GATE_WIDTH_M, if (i % 2 == 0) GateColor.RED else GateColor.BLUE)
        }
        val finish = Gate(s.gateCount, (t + FINISH_AFTER_S) * v, 0.0, 3.0, GateColor.FINISH)
        return Course(gates, finish)
    }
}

enum class TreadmillStatus(val label: String) {
    READY("READY"), COUNTDOWN("GET READY"), RUNNING("RUNNING"), PAUSED("PAUSED"), FINISHED("DONE")
}

/** Immutable view of a set, safe to hand to the render thread. */
data class TreadmillSnapshot(
    val course: Course,
    val settings: TreadmillSettings,
    val status: TreadmillStatus,
    /** How far the gates have moved towards the viewer since "go" (metres). */
    val distanceM: Double,
    val elapsedSeconds: Double,
    /** Seconds left in the count-in (0 outside it). */
    val countdownSeconds: Double,
    /** Gates that have reached the viewer. Nothing is judged: there is no position tracking. */
    val gatesPassed: Int,
    val nextGate: Gate?,
    /** Elapsed time when the latest gate reached the viewer (a short pulse on the counter). */
    val lastGateAt: Double,
) {
    val totalGates: Int get() = course.gates.size
    /** "LEFT" / "RIGHT" for the next gate, from its side of the centre line; null at the finish. */
    val nextSide: String? get() = nextGate?.let { if (it.centerX < 0) "LEFT" else "RIGHT" }
    /** Seconds until the next gate reaches the viewer, or null. */
    val secondsToNextGate: Double? get() = nextGate?.let { ((it.distanceM - distanceM) / settings.approachMps).coerceAtLeast(0.0) }
}

/**
 * One treadmill set: a count-in, then gates move towards the viewer at the chosen rhythm until
 * the finish arch. The viewer stays still (head-relative picture, no tracking). Not thread-safe:
 * call it from one thread and hand [snapshot]s to the renderers.
 */
class TreadmillSession(settings: TreadmillSettings = TreadmillSettings(), private val seed: Long = 7L) {
    var settings: TreadmillSettings = settings.clamped(); private set
    var course: Course = TreadmillCourse.build(this.settings, seed); private set
    var status = TreadmillStatus.READY; private set
    var distanceM = 0.0; private set
    var elapsedSeconds = 0.0; private set
    var countdownSeconds = 0.0; private set
    var gatesPassed = 0; private set
    private var lastGateAt = -10.0

    var onGatePassed: ((Gate) -> Unit)? = null
    var onCountdownTick: ((secondsLeft: Int) -> Unit)? = null
    var onFinished: (() -> Unit)? = null

    /** Changes the settings; only between sets (returns false while one is running or counting in). */
    fun applySettings(s: TreadmillSettings): Boolean {
        if (status == TreadmillStatus.RUNNING || status == TreadmillStatus.COUNTDOWN) return false
        settings = s.clamped()
        course = TreadmillCourse.build(settings, seed)
        stop()
        return true
    }

    /** READY / FINISHED → count-in; PAUSED → running again (no second count-in). */
    fun start() {
        when (status) {
            TreadmillStatus.READY -> { countdownSeconds = settings.countInSeconds.toDouble(); status = TreadmillStatus.COUNTDOWN }
            TreadmillStatus.FINISHED -> { stop(); start() }
            TreadmillStatus.PAUSED -> status = TreadmillStatus.RUNNING
            else -> Unit
        }
    }

    fun pause() {
        when (status) {
            TreadmillStatus.RUNNING -> status = TreadmillStatus.PAUSED
            TreadmillStatus.COUNTDOWN -> stop()
            else -> Unit
        }
    }

    fun toggle() = if (status == TreadmillStatus.RUNNING || status == TreadmillStatus.COUNTDOWN) pause() else start()

    /** Back to the start of the set. */
    fun stop() {
        status = TreadmillStatus.READY
        distanceM = 0.0; elapsedSeconds = 0.0; countdownSeconds = 0.0; gatesPassed = 0; lastGateAt = -10.0
    }

    /** Advances by [dtSeconds] (clamped, so a stalled frame never jumps the gates). */
    fun update(dtSeconds: Double) {
        val dt = dtSeconds.coerceIn(0.0, 0.1)
        when (status) {
            TreadmillStatus.COUNTDOWN -> {
                val before = kotlin.math.ceil(countdownSeconds).toInt()
                countdownSeconds -= dt
                val after = kotlin.math.ceil(countdownSeconds).toInt()
                if (countdownSeconds <= 0) { countdownSeconds = 0.0; status = TreadmillStatus.RUNNING; onCountdownTick?.invoke(0) }
                else if (after != before) onCountdownTick?.invoke(after)
            }
            TreadmillStatus.RUNNING -> {
                elapsedSeconds += dt
                distanceM += settings.approachMps * dt
                while (gatesPassed < course.gates.size && distanceM >= course.gates[gatesPassed].distanceM) {
                    val g = course.gates[gatesPassed]
                    gatesPassed++; lastGateAt = elapsedSeconds
                    onGatePassed?.invoke(g)
                }
                if (distanceM >= course.lengthM) {
                    distanceM = course.lengthM
                    status = TreadmillStatus.FINISHED
                    onFinished?.invoke()
                }
            }
            else -> Unit
        }
    }

    fun snapshot() = TreadmillSnapshot(course, settings, status, distanceM, elapsedSeconds, countdownSeconds,
        gatesPassed, course.gates.getOrNull(gatesPassed), lastGateAt)
}
