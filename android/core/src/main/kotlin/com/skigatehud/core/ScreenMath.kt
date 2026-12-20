package com.skigatehud.core

import kotlin.math.sqrt
import kotlin.math.tan

data class ScreenPt(val x: Float, val y: Float)

/**
 * Screen <-> scene maths for a [CameraPose] rendered by GateRenderer
 * (Mat4.perspective with the frame's vertical FOV, viewport [w] x [h]).
 * Scene axes: +X east, +Y up, -Z north.
 */
class ScreenMath(
    private val camera: CameraPose, private val fovYDeg: Float, private val w: Float, private val h: Float,
    /**
     * True for the 2D trail map: a straight-down orthographic view centred on the camera target,
     * rotated so the camera's horizontal heading points up, at the scale the perspective camera
     * has at its target (so switching 2D/3D keeps the zoom). Heights are ignored.
     */
    val ortho: Boolean = false,
) {
    /** Metres per pixel of the orthographic view (also the perspective scale at the target). */
    val metersPerPx: Double = run {
        val dx = (camera.targetX - camera.eyeX).toDouble(); val dy = (camera.targetY - camera.eyeY).toDouble(); val dz = (camera.targetZ - camera.eyeZ).toDouble()
        2 * sqrt(dx * dx + dy * dy + dz * dz) * tan(Math.toRadians(fovYDeg / 2.0)) / h
    }
    // Orthographic frame: forward (screen up) and right as unit vectors in scene (x, z).
    private val fx: Double; private val fz: Double; private val rx: Double; private val rz: Double
    init {
        var ax = (camera.targetX - camera.eyeX).toDouble(); var az = (camera.targetZ - camera.eyeZ).toDouble()
        val l = sqrt(ax * ax + az * az)
        if (l < 1e-9) { ax = 0.0; az = -1.0 } else { ax /= l; az /= l } // straight down: north up
        fx = ax; fz = az; rx = -az; rz = ax
    }

    /** Affine map (east, north) → pixel as [a, b, c, d, e, f]: x = a·E + b·N + c, y = d·E + e·N + f. Ortho only. */
    fun groundAffine(): DoubleArray {
        val m = metersPerPx; val tx = camera.targetX.toDouble(); val tz = camera.targetZ.toDouble()
        return doubleArrayOf(rx / m, -rz / m, w / 2.0 - (tx * rx + tz * rz) / m,
            -fx / m, fz / m, h / 2.0 + (tx * fx + tz * fz) / m)
    }

    private val viewProj: FloatArray = Mat4.multiply(
        Mat4.perspective(fovYDeg, w / h, SceneStyle.NEAR, 10_000f),
        Mat4.lookAt(camera.eyeX, camera.eyeY, camera.eyeZ, camera.targetX, camera.targetY, camera.targetZ, camera.upX, camera.upY, camera.upZ),
    )

    /** Pixel position of scene point, or null when it is behind the camera. */
    fun project(x: Float, y: Float, z: Float): ScreenPt? {
        if (ortho) {
            val dx = x - camera.targetX.toDouble(); val dz = z - camera.targetZ.toDouble()
            return ScreenPt((w / 2.0 + (dx * rx + dz * rz) / metersPerPx).toFloat(), (h / 2.0 - (dx * fx + dz * fz) / metersPerPx).toFloat())
        }
        val c = Mat4.transform(viewProj, x, y, z)
        if (c[3] <= 1e-4f) return null
        return ScreenPt((c[0] / c[3] + 1f) / 2f * w, (1f - c[1] / c[3]) / 2f * h)
    }

    /** Unit direction (scene coordinates) of the viewing ray through pixel ([sx], [sy]). */
    fun ray(sx: Float, sy: Float): FloatArray {
        if (ortho) return floatArrayOf(0f, -1f, 0f)
        var fx = camera.targetX - camera.eyeX; var fy = camera.targetY - camera.eyeY; var fz = camera.targetZ - camera.eyeZ
        val fl = sqrt(fx * fx + fy * fy + fz * fz); fx /= fl; fy /= fl; fz /= fl
        var rx = fy * camera.upZ - fz * camera.upY; var ry = fz * camera.upX - fx * camera.upZ; var rz = fx * camera.upY - fy * camera.upX
        val rl = sqrt(rx * rx + ry * ry + rz * rz); rx /= rl; ry /= rl; rz /= rl
        val ux = ry * fz - rz * fy; val uy = rz * fx - rx * fz; val uz = rx * fy - ry * fx
        val t = tan(Math.toRadians(fovYDeg / 2.0)).toFloat()
        val nx = (2f * sx / w - 1f) * t * (w / h)
        val ny = (1f - 2f * sy / h) * t
        var dx = fx + rx * nx + ux * ny; var dy = fy + ry * nx + uy * ny; var dz = fz + rz * nx + uz * ny
        val dl = sqrt(dx * dx + dy * dy + dz * dz); dx /= dl; dy /= dl; dz /= dl
        return floatArrayOf(dx, dy, dz)
    }

    /**
     * Where the ray through ([sx], [sy]) meets the plane y = gx·x + gz·z (a hill plane in scene
     * coordinates), as (x, z); null for the sky or beyond [maxDist].
     */
    fun hitPlane(sx: Float, sy: Float, gx: Double = 0.0, gz: Double = 0.0, maxDist: Double = 5000.0): Pair<Double, Double>? {
        if (ortho) return orthoGround(sx, sy)
        val d = ray(sx, sy)
        // eye + t·d on plane: ey + t·dy = gx·(ex + t·dx) + gz·(ez + t·dz)
        val den = d[1] - gx * d[0] - gz * d[2]
        val num = gx * camera.eyeX + gz * camera.eyeZ - camera.eyeY
        if (kotlin.math.abs(den) < 1e-9) return null
        val t = num / den
        if (t <= 0 || t > maxDist) return null
        return (camera.eyeX + t * d[0]) to (camera.eyeZ + t * d[2])
    }

    /**
     * Where the ray through ([sx], [sy]) first meets the ground y = [height](x, z), as (x, z):
     * marches along the ray, then refines by bisection. Null for the sky, beyond [maxDist], or
     * where the height is unknown along the way.
     */
    fun hitGround(sx: Float, sy: Float, maxDist: Double = 5000.0, height: (x: Double, z: Double) -> Double?): Pair<Double, Double>? {
        if (ortho) return orthoGround(sx, sy).takeIf { (x, z) -> height(x, z) != null }
        val d = ray(sx, sy)
        fun above(t: Double): Boolean? {
            val x = camera.eyeX + t * d[0]; val z = camera.eyeZ + t * d[2]
            val g = height(x, z) ?: return null
            return camera.eyeY + t * d[1] > g
        }
        var prev = 0.0
        var t = 0.5
        while (t <= maxDist) {
            when (above(t)) {
                false -> {
                    var lo = prev; var hi = t
                    repeat(30) { val m = (lo + hi) / 2; if (above(m) == false) hi = m else lo = m }
                    return (camera.eyeX + hi * d[0]) to (camera.eyeZ + hi * d[2])
                }
                else -> Unit // above ground, or no data yet (the camera may be outside the terrain)
            }
            prev = t
            t += kotlin.math.max(0.5, t * 0.01)
        }
        return null
    }

    /** Ground (x, z) under a pixel of the orthographic view. */
    private fun orthoGround(sx: Float, sy: Float): Pair<Double, Double> {
        val dx = (sx - w / 2.0) * metersPerPx; val dy = (h / 2.0 - sy) * metersPerPx
        return (camera.targetX + dx * rx + dy * fx) to (camera.targetZ + dx * rz + dy * fz)
    }
}
