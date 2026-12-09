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

    /** AR preview: draw two side-by-side eye images (for glasses set to 3D/SBS mode). Unverified on hardware. */
    @Volatile var sideBySide = false; private set
    /** AR preview: eye height above the snow, metres (standing skier). */
    @Volatile var eyeHeightM = 1.7; private set

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val p = prefs(ctx)
        TerrainRepository.buckHillLidar = BuckHill.Lidar.parse(p.getString(LIDAR, null))
        sideBySide = p.getBoolean(STEREO, false)
        eyeHeightM = p.getFloat(EYE_HEIGHT, 1.7f).toDouble()
    }

    fun setLidar(ctx: Context, l: BuckHill.Lidar) { prefs(ctx).edit().putString(LIDAR, l.name).apply(); TerrainRepository.buckHillLidar = l }
    fun setSideBySide(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean(STEREO, on).apply(); sideBySide = on }
    fun setEyeHeight(ctx: Context, m: Double) { val v = m.coerceIn(0.8, 2.2); prefs(ctx).edit().putFloat(EYE_HEIGHT, v.toFloat()).apply(); eyeHeightM = v }
}
