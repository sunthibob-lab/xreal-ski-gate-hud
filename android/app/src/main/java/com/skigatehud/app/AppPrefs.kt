package com.skigatehud.app

import android.content.Context
import com.skigatehud.app.terrain.TerrainRepository
import com.skigatehud.core.geo.BuckHill

/** The few settings the Settings tab changes, stored in SharedPreferences. */
object AppPrefs {
    private const val FILE = "settings"
    private const val LIDAR = "buckhill_lidar"
    private const val STEREO = "ar_side_by_side"
    private const val EYE_HEIGHT = "ar_eye_height_m"
    private const val CALIBRATION = "ar_calibration"
    private const val CAL_TIME = "ar_calibration_time"
    private const val SEE_THROUGH = "ar_see_through_report"
    private const val TRANSPARENCY = "ar_transparency_test"
    private const val METHOD = "ar_glasses_method"

    /** AR preview: draw two side-by-side eye images (for glasses set to 3D/SBS mode). Unverified on hardware. */
    @Volatile var sideBySide = false; private set
    /** AR preview: eye height above the snow, metres (standing skier). */
    @Volatile var eyeHeightM = 1.7; private set
    /** AR calibration chosen by eye on the calibration screen (defaults = not calibrated). */
    @Volatile var calibration = com.skigatehud.core.ArCalibration.DEFAULT; private set
    /** When the calibration was last saved (ms since epoch), or 0. */
    @Volatile var calibrationTimeMs = 0L; private set
    /**
     * How the AR Preview renders for the glasses. GL_BLACK (the original method) unless the user
     * chose another one in the transparency test after seeing the room through the glasses with it.
     */
    @Volatile var glassesMethod = com.skigatehud.core.TransparencyTest.Method.GL_BLACK; private set

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val p = prefs(ctx)
        TerrainRepository.buckHillLidar = BuckHill.Lidar.parse(p.getString(LIDAR, null))
        sideBySide = p.getBoolean(STEREO, false)
        eyeHeightM = p.getFloat(EYE_HEIGHT, 1.7f).toDouble()
        calibration = com.skigatehud.core.ArCalibration.decode(p.getString(CALIBRATION, null))
        calibrationTimeMs = p.getLong(CAL_TIME, 0L)
        glassesMethod = com.skigatehud.core.TransparencyTest.Method.values().firstOrNull { it.name == p.getString(METHOD, null) }
            ?: com.skigatehud.core.TransparencyTest.Method.GL_BLACK
    }

    fun setGlassesMethod(ctx: Context, m: com.skigatehud.core.TransparencyTest.Method) { prefs(ctx).edit().putString(METHOD, m.name).apply(); glassesMethod = m }

    /** Transparency test results: "<METHOD>.room" / ".poles" = yes|no|unsure (the user's answers), ".pixels" = read-back summary, ".time", ".display". */
    fun transparencyResults(ctx: Context): Map<String, String> = readMap(ctx, TRANSPARENCY)
    fun setTransparencyResults(ctx: Context, r: Map<String, String>) = writeMap(ctx, TRANSPARENCY, r)

    private fun readMap(ctx: Context, key: String): Map<String, String> =
        prefs(ctx).getString(key, null)?.split('\n')?.mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }?.toMap() ?: emptyMap()
    private fun writeMap(ctx: Context, key: String, r: Map<String, String>) {
        prefs(ctx).edit().putString(key, r.entries.joinToString("\n") { "${it.key}=${it.value.replace('\n', ' ')}" }).apply()
    }

    fun setLidar(ctx: Context, l: BuckHill.Lidar) { prefs(ctx).edit().putString(LIDAR, l.name).apply(); TerrainRepository.buckHillLidar = l }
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
    fun seeThroughReport(ctx: Context): Map<String, String> =
        prefs(ctx).getString(SEE_THROUGH, null)?.split('\n')?.mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }?.toMap() ?: emptyMap()

    fun setSeeThroughReport(ctx: Context, r: Map<String, String>) {
        prefs(ctx).edit().putString(SEE_THROUGH, r.entries.joinToString("\n") { "${it.key}=${it.value.replace('\n', ' ')}" }).apply()
    }

    fun setEyeHeight(ctx: Context, m: Double) { val v = m.coerceIn(0.8, 2.2); prefs(ctx).edit().putFloat(EYE_HEIGHT, v.toFloat()).apply(); eyeHeightM = v }
}
