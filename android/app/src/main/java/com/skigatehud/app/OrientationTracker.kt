package com.skigatehud.app

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import com.skigatehud.app.gps.LocationHub
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Orientation of THIS device (phone / Beam Pro) from Android's rotation-vector
 * sensor, corrected from magnetic to true north when a GPS fix is known.
 * It is not head tracking: the Air 2's own IMU is only reachable through the
 * XREAL Unity SDK (see the Unity build).
 */
class OrientationTracker(context: Context) : SensorEventListener {
    private val sm = context.getSystemService(SensorManager::class.java)
    private val sensor = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val r = FloatArray(9)
    @Volatile private var hasReading = false
    @Volatile private var forward = doubleArrayOf(0.0, 1.0, 0.0)
    @Volatile private var up = doubleArrayOf(0.0, 0.0, 1.0)
    /** Display rotation (Surface.ROTATION_*), set by the activity. */
    var displayRotation = Surface.ROTATION_90

    val available: Boolean get() = sensor != null
    val ready: Boolean get() = hasReading

    fun start() { sensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) } }
    fun stop() { sm?.unregisterListener(this); hasReading = false }

    /** Where the back of the device points, (east, north, up). */
    fun forwardEnu(): DoubleArray = forward
    /** Screen-up direction, (east, north, up). */
    fun upEnu(): DoubleArray = up

    /** Compass heading of the back camera direction, degrees from true north. */
    fun headingDeg(): Double {
        val f = forward
        if (hypot(f[0], f[1]) < 0.2) { // pointing at the sky/ground: use screen-up instead
            return (Math.toDegrees(atan2(up[0], up[1])) + 360) % 360
        }
        return (Math.toDegrees(atan2(f[0], f[1])) + 360) % 360
    }

    override fun onSensorChanged(e: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(r, e.values)
        // Columns of r are the device axes in world (east, north, up) coordinates.
        val f = doubleArrayOf(-r[2].toDouble(), -r[5].toDouble(), -r[8].toDouble())
        val u = when (displayRotation) {
            Surface.ROTATION_90 -> doubleArrayOf(r[0].toDouble(), r[3].toDouble(), r[6].toDouble())
            Surface.ROTATION_270 -> doubleArrayOf(-r[0].toDouble(), -r[3].toDouble(), -r[6].toDouble())
            Surface.ROTATION_180 -> doubleArrayOf(-r[1].toDouble(), -r[4].toDouble(), -r[7].toDouble())
            else -> doubleArrayOf(r[1].toDouble(), r[4].toDouble(), r[7].toDouble())
        }
        val decl = declinationRad()
        forward = rotate(f, decl); up = rotate(u, decl); hasReading = true
    }

    override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit

    private fun declinationRad(): Double {
        val fix = LocationHub.lastFix ?: return 0.0
        return Math.toRadians(GeomagneticField(fix.lat.toFloat(), fix.lon.toFloat(), (fix.altitudeM ?: 0.0).toFloat(), fix.timeMs).declination.toDouble())
    }

    /** Rotate clockwise (seen from above) by [a]: magnetic heading -> true heading. */
    private fun rotate(v: DoubleArray, a: Double) = doubleArrayOf(v[0] * cos(a) + v[1] * sin(a), -v[0] * sin(a) + v[1] * cos(a), v[2])
}
