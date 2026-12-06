package com.skigatehud.core

import kotlin.math.sqrt
import kotlin.math.tan

data class ScreenPt(val x: Float, val y: Float)

/**
 * Screen <-> scene maths for a [CameraPose] rendered by GateRenderer
 * (Mat4.perspective with the frame's vertical FOV, viewport [w] x [h]).
 * Scene axes: +X east, +Y up, -Z north.
 */
class ScreenMath(private val camera: CameraPose, private val fovYDeg: Float, private val w: Float, private val h: Float) {
    private val viewProj: FloatArray = Mat4.multiply(
        Mat4.perspective(fovYDeg, w / h, SceneStyle.NEAR, 10_000f),
        Mat4.lookAt(camera.eyeX, camera.eyeY, camera.eyeZ, camera.targetX, camera.targetY, camera.targetZ, camera.upX, camera.upY, camera.upZ),
    )

    /** Pixel position of scene point, or null when it is behind the camera. */
    fun project(x: Float, y: Float, z: Float): ScreenPt? {
        val c = Mat4.transform(viewProj, x, y, z)
        if (c[3] <= 1e-4f) return null
        return ScreenPt((c[0] / c[3] + 1f) / 2f * w, (1f - c[1] / c[3]) / 2f * h)
    }

    /** Unit direction (scene coordinates) of the viewing ray through pixel ([sx], [sy]). */
    fun ray(sx: Float, sy: Float): FloatArray {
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
        val d = ray(sx, sy)
        // eye + t·d on plane: ey + t·dy = gx·(ex + t·dx) + gz·(ez + t·dz)
        val den = d[1] - gx * d[0] - gz * d[2]
        val num = gx * camera.eyeX + gz * camera.eyeZ - camera.eyeY
        if (kotlin.math.abs(den) < 1e-9) return null
        val t = num / den
        if (t <= 0 || t > maxDist) return null
        return (camera.eyeX + t * d[0]) to (camera.eyeZ + t * d[2])
    }
}
