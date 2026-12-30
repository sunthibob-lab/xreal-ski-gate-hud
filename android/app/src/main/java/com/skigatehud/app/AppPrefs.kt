package com.skigatehud.app

import android.content.Context
import com.skigatehud.core.GateOffset
import com.skigatehud.core.Rhythm
import com.skigatehud.core.TreadmillSettings

/** The few settings the app keeps, stored in SharedPreferences. */
object AppPrefs {
    private const val FILE = "settings"
    private const val STEREO = "ar_side_by_side"
    private const val EYE_HEIGHT = "ar_eye_height_m"
    private const val CALIBRATION = "ar_calibration"
    private const val CAL_TIME = "ar_calibration_time"
    private const val SEE_THROUGH = "ar_see_through_report"
    private const val TRANSPARENCY = "ar_transparency_test"
    private const val METHOD = "ar_glasses_method"
    private const val T_INTERVAL = "treadmill_interval_s"
    private const val T_OFFSET = "treadmill_offset"
    private const val T_GATES = "treadmill_gates"
    private const val T_RHYTHM = "treadmill_rhythm"
    private const val T_COUNT_IN = "treadmill_count_in_s"
    private const val T_BEEP = "treadmill_beep"

    /** Glasses: draw two side-by-side eye images (for glasses set to 3D/SBS mode). Unverified on hardware. */
    @Volatile var sideBySide = false; private set
    /** Eye height above the floor/snow for the calibration pattern, metres. */
    @Volatile var eyeHeightM = 1.7; private set
    /** Calibration chosen by eye on the calibration screen (defaults = not calibrated). */
    @Volatile var calibration = com.skigatehud.core.ArCalibration.DEFAULT; private set
    /** When the calibration was last saved (ms since epoch), or 0. */
    @Volatile var calibrationTimeMs = 0L; private set
    /**
     * How views for the glasses render. GL_BLACK (the original method) unless the user chose another
     * one in the transparency test after seeing the room through the glasses with it.
     */
    @Volatile var glassesMethod = com.skigatehud.core.TransparencyTest.Method.GL_BLACK; private set
    /** Last treadmill settings used. */
    @Volatile var treadmill = TreadmillSettings(); private set
    /** Pole clack when each gate is hit, and beeps on the count-in. */
    @Volatile var beep = true; private set

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val p = prefs(ctx)
        sideBySide = p.getBoolean(STEREO, false)
        eyeHeightM = p.getFloat(EYE_HEIGHT, 1.7f).toDouble()
        calibration = com.skigatehud.core.ArCalibration.decode(p.getString(CALIBRATION, null))
        calibrationTimeMs = p.getLong(CAL_TIME, 0L)
        glassesMethod = com.skigatehud.core.TransparencyTest.Method.values().firstOrNull { it.name == p.getString(METHOD, null) }
            ?: com.skigatehud.core.TransparencyTest.Method.GL_BLACK
        val d = TreadmillSettings()
        treadmill = TreadmillSettings(
            secondsBetweenGates = p.getFloat(T_INTERVAL, d.secondsBetweenGates.toFloat()).toDouble(),
            offset = GateOffset.entries.firstOrNull { it.name == p.getString(T_OFFSET, null) } ?: d.offset,
            gateCount = p.getInt(T_GATES, d.gateCount),
            rhythm = Rhythm.entries.firstOrNull { it.name == p.getString(T_RHYTHM, null) } ?: d.rhythm,
            countInSeconds = p.getInt(T_COUNT_IN, d.countInSeconds),
        ).clamped()
        beep = p.getBoolean(T_BEEP, true)
    }

    fun setTreadmill(ctx: Context, s: TreadmillSettings) {
        val v = s.clamped()
        prefs(ctx).edit().putFloat(T_INTERVAL, v.secondsBetweenGates.toFloat()).putString(T_OFFSET, v.offset.name)
            .putInt(T_GATES, v.gateCount).putString(T_RHYTHM, v.rhythm.name).putInt(T_COUNT_IN, v.countInSeconds).apply()
        treadmill = v
    }

    fun setBeep(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean(T_BEEP, on).apply(); beep = on }

    fun setGlassesMethod(ctx: Context, m: com.skigatehud.core.TransparencyTest.Method) { prefs(ctx).edit().putString(METHOD, m.name).apply(); glassesMethod = m }

    /** Transparency test results: "<METHOD>.room" / ".poles" = yes|no|unsure (the user's answers), ".pixels" = read-back summary, ".time", ".display". */
    fun transparencyResults(ctx: Context): Map<String, String> = readMap(ctx, TRANSPARENCY)
    fun setTransparencyResults(ctx: Context, r: Map<String, String>) = writeMap(ctx, TRANSPARENCY, r)

    private fun readMap(ctx: Context, key: String): Map<String, String> =
        prefs(ctx).getString(key, null)?.split('\n')?.mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }?.toMap() ?: emptyMap()
    private fun writeMap(ctx: Context, key: String, r: Map<String, String>) {
        prefs(ctx).edit().putString(key, r.entries.joinToString("\n") { "${it.key}=${it.value.replace('\n', ' ')}" }).apply()
    }

    fun setEyeHeight(ctx: Context, m: Double) { val v = m.coerceIn(0.8, 2.2); prefs(ctx).edit().putFloat(EYE_HEIGHT, v.toFloat()).apply(); eyeHeightM = v }
    fun setSideBySide(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean(STEREO, on).apply(); sideBySide = on }
    fun setCalibration(ctx: Context, c: com.skigatehud.core.ArCalibration) {
        val v = c.clamped(); val t = if (v.isDefault) 0L else System.currentTimeMillis()
        prefs(ctx).edit().putString(CALIBRATION, v.encode()).putLong(CAL_TIME, t).apply(); calibration = v; calibrationTimeMs = t
    }

    /**
     * The see-through checklist as answered by the user looking through the glasses: item key →
     * "pass" / "fail" / "unsure", plus the time and the display it was answered for. Stored verbatim;
     * shown as "reported by you", never as a measurement.
     */
    fun seeThroughReport(ctx: Context): Map<String, String> = readMap(ctx, SEE_THROUGH)
    fun setSeeThroughReport(ctx: Context, r: Map<String, String>) = writeMap(ctx, SEE_THROUGH, r)
}
