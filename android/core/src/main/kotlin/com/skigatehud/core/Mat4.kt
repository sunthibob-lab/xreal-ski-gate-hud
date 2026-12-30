package com.skigatehud.core

import kotlin.math.sqrt
import kotlin.math.tan

/** Minimal column-major 4x4 matrix helpers (OpenGL convention), allocation-light. */
object Mat4 {
    fun identity(out: FloatArray = FloatArray(16)): FloatArray {
        out.fill(0f); out[0] = 1f; out[5] = 1f; out[10] = 1f; out[15] = 1f
        return out
    }

    /** Right-handed perspective projection; [fovYDeg] vertical field of view. */
    fun perspective(fovYDeg: Float, aspect: Float, near: Float, far: Float, out: FloatArray = FloatArray(16)): FloatArray {
        val f = (1.0 / tan(Math.toRadians(fovYDeg / 2.0))).toFloat()
        out.fill(0f)
        out[0] = f / aspect
        out[5] = f
        out[10] = (far + near) / (near - far)
        out[11] = -1f
        out[14] = 2f * far * near / (near - far)
        return out
    }

    fun lookAt(
        ex: Float, ey: Float, ez: Float,
        cx: Float, cy: Float, cz: Float,
        ux: Float, uy: Float, uz: Float,
        out: FloatArray = FloatArray(16),
    ): FloatArray {
        var fx = cx - ex; var fy = cy - ey; var fz = cz - ez
        val fl = sqrt(fx * fx + fy * fy + fz * fz); fx /= fl; fy /= fl; fz /= fl
        var sx = fy * uz - fz * uy; var sy = fz * ux - fx * uz; var sz = fx * uy - fy * ux
        val sl = sqrt(sx * sx + sy * sy + sz * sz); sx /= sl; sy /= sl; sz /= sl
        val ux2 = sy * fz - sz * fy; val uy2 = sz * fx - sx * fz; val uz2 = sx * fy - sy * fx
        out[0] = sx; out[1] = ux2; out[2] = -fx; out[3] = 0f
        out[4] = sy; out[5] = uy2; out[6] = -fy; out[7] = 0f
        out[8] = sz; out[9] = uz2; out[10] = -fz; out[11] = 0f
        out[12] = -(sx * ex + sy * ey + sz * ez)
        out[13] = -(ux2 * ex + uy2 * ey + uz2 * ez)
        out[14] = fx * ex + fy * ey + fz * ez
        out[15] = 1f
        return out
    }

    /** out = a * b (out must not alias a or b). */
    fun multiply(a: FloatArray, b: FloatArray, out: FloatArray = FloatArray(16)): FloatArray {
        for (c in 0 until 4) for (r in 0 until 4) {
            var s = 0f
            for (k in 0 until 4) s += a[k * 4 + r] * b[c * 4 + k]
            out[c * 4 + r] = s
        }
        return out
    }

    /** Model matrix T * Ry(yaw) * Rz(tilt) * Ry(spin) * S mapping a unit cube (-0.5..0.5) onto [box]. */
    fun boxModel(box: BoxItem, out: FloatArray = FloatArray(16)): FloatArray {
        identity(out)
        if (box.spinRad != 0f) {
            val ry = { a: Float -> identity().also { val c = kotlin.math.cos(a); val s = kotlin.math.sin(a); it[0] = c; it[2] = -s; it[8] = s; it[10] = c } }
            val rz = identity().also { val c = kotlin.math.cos(box.tiltRad); val s = kotlin.math.sin(box.tiltRad); it[0] = c; it[1] = s; it[4] = -s; it[5] = c }
            val sc = identity().also { it[0] = box.sx; it[5] = box.sy; it[10] = box.sz }
            val m = multiply(multiply(ry(box.yawRad), rz), multiply(ry(box.spinRad), sc))
            m.copyInto(out)
        } else if (box.yawRad == 0f && box.tiltRad == 0f) {
            out[0] = box.sx; out[5] = box.sy; out[10] = box.sz
        } else {
            val c = kotlin.math.cos(box.yawRad); val s = kotlin.math.sin(box.yawRad)
            val ct = kotlin.math.cos(box.tiltRad); val st = kotlin.math.sin(box.tiltRad)
            // column 0 = Ry·Rz·X, column 1 = Ry·Rz·Y, column 2 = Ry·Z
            out[0] = c * ct * box.sx; out[1] = st * box.sx; out[2] = -s * ct * box.sx
            out[4] = -c * st * box.sy; out[5] = ct * box.sy; out[6] = s * st * box.sy
            out[8] = s * box.sz; out[10] = c * box.sz
        }
        out[12] = box.cx; out[13] = box.cy; out[14] = box.cz
        return out
    }

    /** Transform point (x,y,z,1) by m; returns [x,y,z,w]. */
    fun transform(m: FloatArray, x: Float, y: Float, z: Float): FloatArray = floatArrayOf(
        m[0] * x + m[4] * y + m[8] * z + m[12],
        m[1] * x + m[5] * y + m[9] * z + m[13],
        m[2] * x + m[6] * y + m[10] * z + m[14],
        m[3] * x + m[7] * y + m[11] * z + m[15],
    )
}
