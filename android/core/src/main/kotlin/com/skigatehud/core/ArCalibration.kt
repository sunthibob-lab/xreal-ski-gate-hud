package com.skigatehud.core

import java.util.Locale
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * User calibration of the AR preview on optical see-through glasses, set on the stationary
 * calibration screen by looking through the glasses. These are visual corrections chosen by eye,
 * not measurements: nothing here is read from the glasses' hardware.
 *
 * - [centerX], [centerY]: shift of the whole image, in normalised device units (1 = half the view).
 * - [eyeShift]: side-by-side 3D only: the left image moves by −eyeShift and the right by +eyeShift
 *   (horizontal, normalised units of each half). Use it until the cross fuses into one.
 * - [rollDeg]: horizon roll (positive = image turns clockwise as seen).
 * - [sizeScale]: magnification. > 1 shows things bigger (narrower field of view). Used to make a
 *   virtual gate as large as a real object of known size seen at a known distance.
 * - [distanceOffsetM]: moves the viewpoint backwards (+) or forwards (−) along the view direction.
 */
data class ArCalibration(
    val centerX: Float = 0f,
    val centerY: Float = 0f,
    val eyeShift: Float = 0f,
    val rollDeg: Float = 0f,
    val sizeScale: Float = 1f,
    val distanceOffsetM: Float = 0f,
) {
    init {
        require(sizeScale > 0f) { "sizeScale must be > 0" }
    }

    val isDefault get() = this == DEFAULT

    /** Field of view that gives [sizeScale] magnification of a display with [fovYDeg]. */
    fun scaledFovYDeg(fovYDeg: Float): Float =
        Math.toDegrees(2 * atan(tan(Math.toRadians(fovYDeg / 2.0)) / sizeScale)).toFloat()

    /**
     * Normalised-device-coordinate translation for one eye (−1 = left image, +1 = right image,
     * 0 = single image), as a column-major 4×4 matrix to put in front of the projection matrix.
     */
    fun ndcMatrix(eye: Int): FloatArray {
        val m = Mat4.identity()
        m[12] = centerX + eye * eyeShift
        m[13] = centerY
        return m
    }

    /** Up vector for a camera looking along [fwd] (scene x, y, z), rolled by [rollDeg]. */
    fun rolledUp(fwdX: Float, fwdY: Float, fwdZ: Float): FloatArray {
        if (rollDeg == 0f) return floatArrayOf(0f, 1f, 0f)
        val fl = sqrt(fwdX * fwdX + fwdY * fwdY + fwdZ * fwdZ).takeIf { it > 1e-6f } ?: return floatArrayOf(0f, 1f, 0f)
        val fx = fwdX / fl; val fy = fwdY / fl; val fz = fwdZ / fl
        // Rodrigues rotation of world up (0,1,0) about the forward axis; positive roll turns the
        // image clockwise as seen, i.e. the up vector turns counter-clockwise about forward.
        val a = Math.toRadians(-rollDeg.toDouble())
        val c = cos(a).toFloat(); val s = sin(a).toFloat()
        // k × v with v = (0,1,0): (−fz, 0, fx); k·v = fy
        val ux = 0f * c + (-fz) * s + fx * fy * (1 - c)
        val uy = 1f * c + 0f * s + fy * fy * (1 - c)
        val uz = 0f * c + fx * s + fz * fy * (1 - c)
        return floatArrayOf(ux, uy, uz)
    }

    fun encode(): String = String.format(Locale.US, "v1;%.4f;%.4f;%.4f;%.3f;%.4f;%.2f", centerX, centerY, eyeShift, rollDeg, sizeScale, distanceOffsetM)

    fun describe(): String = if (isDefault) "Not calibrated (defaults)" else String.format(Locale.US,
        "Centre %+.0f%% / %+.0f%% · eye offset %+.1f%% · horizon roll %+.1f° · size ×%.2f · distance %+.1f m",
        centerX * 100, centerY * 100, eyeShift * 100, rollDeg, sizeScale, distanceOffsetM)

    /** Clamped to the ranges the calibration screen offers. */
    fun clamped() = ArCalibration(
        centerX.coerceIn(-MAX_CENTER, MAX_CENTER), centerY.coerceIn(-MAX_CENTER, MAX_CENTER),
        eyeShift.coerceIn(-MAX_EYE, MAX_EYE), rollDeg.coerceIn(-MAX_ROLL, MAX_ROLL),
        sizeScale.coerceIn(MIN_SIZE, MAX_SIZE), distanceOffsetM.coerceIn(-MAX_DIST, MAX_DIST))

    companion object {
        val DEFAULT = ArCalibration()
        const val MAX_CENTER = 0.4f
        const val MAX_EYE = 0.15f
        const val MAX_ROLL = 10f
        const val MIN_SIZE = 0.5f
        const val MAX_SIZE = 2.0f
        const val MAX_DIST = 30f

        /** Parses [encode] output; anything unreadable gives the defaults. */
        fun decode(s: String?): ArCalibration {
            val p = s?.split(';') ?: return DEFAULT
            if (p.size != 7 || p[0] != "v1") return DEFAULT
            val v = p.drop(1).map { it.toFloatOrNull() ?: return DEFAULT }
            if (v[4] <= 0f) return DEFAULT
            return ArCalibration(v[0], v[1], v[2], v[3], v[4], v[5]).clamped()
        }
    }
}

/**
 * The view and projection matrices for one frame and eye, shared by the GL renderer and the
 * software renderer in the tests, so both apply the calibration in exactly the same way.
 */
object FrameProjection {
    /** Projection for [eye] (−1 left, 0 single image, +1 right) including the calibration shift. */
    fun projection(frame: SceneFrame, aspect: Float, eye: Int, out: FloatArray = FloatArray(16)): FloatArray {
        val p = Mat4.perspective(frame.fovYDeg, aspect, SceneStyle.NEAR, frame.far)
        val cal = frame.calibration ?: return p.copyInto(out)
        return Mat4.multiply(cal.ndcMatrix(eye), p, out)
    }

    /** View matrix for camera [c] (an eye of [frame]), with the calibration's horizon roll. */
    fun view(frame: SceneFrame, c: CameraPose, out: FloatArray = FloatArray(16)): FloatArray {
        val up = frame.calibration?.takeIf { it.rollDeg != 0f }?.rolledUp(c.targetX - c.eyeX, c.targetY - c.eyeY, c.targetZ - c.eyeZ)
            ?: floatArrayOf(c.upX, c.upY, c.upZ)
        return Mat4.lookAt(c.eyeX, c.eyeY, c.eyeZ, c.targetX, c.targetY, c.targetZ, up[0], up[1], up[2], out)
    }

    /** The eye cameras of [frame]: one, or (stereo) left then right, shifted along the camera's right vector. */
    fun eyes(frame: SceneFrame): List<Pair<Int, CameraPose>> {
        val c = frame.camera
        if (frame.stereoIpdM <= 0f) return listOf(0 to c)
        var rx = c.targetZ - c.eyeZ; var rz = -(c.targetX - c.eyeX)
        val len = sqrt(rx * rx + rz * rz).takeIf { it > 1e-6f } ?: 1f
        rx = -rx / len; rz = -rz / len
        return listOf(-1, 1).map { eye ->
            val dx = rx * eye * 0.5f * frame.stereoIpdM; val dz = rz * eye * 0.5f * frame.stereoIpdM
            eye to c.copy(eyeX = c.eyeX + dx, eyeZ = c.eyeZ + dz, targetX = c.targetX + dx, targetZ = c.targetZ + dz)
        }
    }
}
