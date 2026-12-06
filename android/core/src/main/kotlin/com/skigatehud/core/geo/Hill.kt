package com.skigatehud.core.geo

import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Where the hill shape came from. */
enum class HillSource(val label: String, val measured: Boolean) {
    /** Real elevation data (AWS Terrain Tiles DEM): measured, but on a grid of several metres. */
    TERRAIN("from terrain elevation data", true),
    /** Plane fitted through GPS altitudes stored with the gates (measured, but GPS altitude is ±several m). */
    GPS_ALTITUDE("from GPS altitude of the gates (±)", true),
    /** Steepness typed by the user; falls along the course direction. */
    USER_SLOPE("estimated from the slope you set", false),
    /** No information: drawn flat. */
    NONE("unknown (drawn flat)", false),
}

/**
 * The hill as a plane through the first gate: height = gradEast·east + gradNorth·north
 * (metres, relative to the first gate / projection origin). A plane is the honest maximum
 * without terrain data; real slopes curve.
 */
data class HillModel(val gradEast: Double, val gradNorth: Double, val source: HillSource) : Ground {

    override fun heightAt(e: Enu): Double = gradEast * e.east + gradNorth * e.north
    override val description: String get() = source.label

    /** Steepest slope angle of the plane, degrees. */
    val slopeDeg: Double get() = Math.toDegrees(atan(hypot(gradEast, gradNorth)))

    /** Compass bearing of the fall line (downhill), or null on a flat plane. */
    val fallLineDeg: Double? get() = if (hypot(gradEast, gradNorth) < 1e-6) null
        else (Math.toDegrees(atan2(-gradEast, -gradNorth)) + 360) % 360

    companion object {
        val FLAT = HillModel(0.0, 0.0, HillSource.NONE)

        /** A plane falling at [slopeDeg] toward compass bearing [downhillDeg]. */
        fun slope(slopeDeg: Double, downhillDeg: Double, source: HillSource = HillSource.USER_SLOPE): HillModel {
            val g = tan(Math.toRadians(slopeDeg.coerceIn(0.0, 60.0)))
            val b = Math.toRadians(downhillDeg)
            return HillModel(-g * sin(b), -g * cos(b), source)
        }

        /**
         * The hill for [course] in [projection]: the user's slope if set (falls along the
         * course direction), else a least-squares plane through gate GPS altitudes (needs 3+
         * gates with altitude, not in a line), else flat.
         */
        fun of(course: GeoCourse, projection: LocalProjection): HillModel {
            val bearing = course.bearingDeg
            course.slopeDeg?.let { s -> if (bearing != null) return slope(s, bearing) }
            return fitGps(course, projection) ?: FLAT
        }

        fun fitGps(course: GeoCourse, projection: LocalProjection): HillModel? {
            val pts = course.gates.mapNotNull { g -> g.point.altM?.let { projection.toLocal(g.point) to it } }
            if (pts.size < 3) return null
            // Least squares z = a·e + b·n + c on centred data.
            val me = pts.sumOf { it.first.east } / pts.size; val mn = pts.sumOf { it.first.north } / pts.size
            val mz = pts.sumOf { it.second } / pts.size
            var see = 0.0; var snn = 0.0; var sen = 0.0; var sez = 0.0; var snz = 0.0
            for ((e, z) in pts) {
                val de = e.east - me; val dn = e.north - mn; val dz = z - mz
                see += de * de; snn += dn * dn; sen += de * dn; sez += de * dz; snz += dn * dz
            }
            val det = see * snn - sen * sen
            // Collinear gates (or all at one spot) can't define a plane.
            if (det < 1e-6 * (see + snn) * (see + snn) || see + snn < 25.0) return null
            val a = (sez * snn - snz * sen) / det
            val b = (snz * see - sez * sen) / det
            if (abs(a) > 2 || abs(b) > 2) return null // > 63°: not a ski slope, bad data
            return HillModel(a, b, HillSource.GPS_ALTITUDE)
        }
    }
}

/** Course summary numbers for the editor and the home screen. */
data class CourseSummary(
    val gateCount: Int,
    val lengthM: Double,
    /** Height of the first gate above the last on the hill model; null when unknown. */
    val dropM: Double?,
    val dropSource: HillSource,
) {
    companion object {
        /** With [terrain] (in the course's own projection) the drop comes from elevation data. */
        fun of(course: GeoCourse, terrain: Ground? = null): CourseSummary {
            val proj = course.projection() ?: return CourseSummary(0, 0.0, null, HillSource.NONE)
            if (terrain != null && terrain.isTerrain && course.gates.size >= 2) {
                val a = terrain.heightAt(proj.toLocal(course.gates.first().point))
                val b = terrain.heightAt(proj.toLocal(course.gates.last().point))
                if (a != null && b != null) return CourseSummary(course.gates.size, course.lengthM, a - b, HillSource.TERRAIN)
            }
            val hill = HillModel.of(course, proj)
            val drop = if (course.gates.size >= 2 && hill.source != HillSource.NONE)
                hill.heightAt(proj.toLocal(course.gates.first().point)) - hill.heightAt(proj.toLocal(course.gates.last().point)) else null
            return CourseSummary(course.gates.size, course.lengthM, drop, if (drop == null) HillSource.NONE else hill.source)
        }
    }
}

/** How far along a course a position is, measured along the straight lines gate to gate. */
data class CourseProgress(
    /** Metres along the course line (0 at gate 1, clamped to 0..length). */
    val alongM: Double,
    val lengthM: Double,
    /** Distance from the course line, metres. */
    val offsetM: Double,
    /** Gates whose position along the line is behind you. */
    val gatesPassed: Int,
    val gateCount: Int,
) {
    val fraction: Double get() = if (lengthM <= 0) 0.0 else (alongM / lengthM).coerceIn(0.0, 1.0)

    companion object {
        /**
         * Progress for [pos], or null when the course has < 2 gates or the position is more than
         * [maxOffsetM] from the course line (not on this course). GPS error makes this an
         * estimate: it says "roughly where on the course", not "gate passed".
         */
        fun of(course: GeoCourse, pos: GeoPoint, maxOffsetM: Double = 60.0): CourseProgress? {
            if (course.gates.size < 2) return null
            val proj = LocalProjection(course.gates[0].point.copy(altM = null))
            val pts = course.gates.map { proj.toLocal(it.point) }
            val p = proj.toLocal(pos)
            val cum = DoubleArray(pts.size)
            for (i in 1 until pts.size) cum[i] = cum[i - 1] + hypot(pts[i].east - pts[i - 1].east, pts[i].north - pts[i - 1].north)
            var bestOff = Double.MAX_VALUE; var bestAlong = 0.0
            for (i in 0 until pts.size - 1) {
                val a = pts[i]; val b = pts[i + 1]
                val dx = b.east - a.east; val dy = b.north - a.north
                val len2 = dx * dx + dy * dy
                val t = if (len2 < 1e-9) 0.0 else (((p.east - a.east) * dx + (p.north - a.north) * dy) / len2).coerceIn(0.0, 1.0)
                val off = hypot(p.east - (a.east + t * dx), p.north - (a.north + t * dy))
                if (off < bestOff) { bestOff = off; bestAlong = cum[i] + t * sqrt(len2) }
            }
            if (bestOff > maxOffsetM) return null
            val passed = cum.count { it < bestAlong - 0.5 }
            return CourseProgress(bestAlong, cum.last(), bestOff, passed, pts.size)
        }
    }
}
