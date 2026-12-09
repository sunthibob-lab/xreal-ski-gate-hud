package com.skigatehud.app.terrain

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import com.skigatehud.app.ui.Style
import com.skigatehud.core.geo.BuckHill
import com.skigatehud.core.geo.Dem
import com.skigatehud.core.geo.Enu
import com.skigatehud.core.geo.GeoPoint
import com.skigatehud.core.geo.Geo
import com.skigatehud.core.geo.LocalProjection
import com.skigatehud.core.geo.TerrainGround
import com.skigatehud.core.geo.TerrainMesh
import com.skigatehud.core.geo.TileMath
import java.util.Locale
import kotlin.math.hypot

/**
 * Terrain for one screen: loads the elevation tiles around an area, then keeps a [TerrainGround]
 * for the screen's projection and a [TerrainMesh] around its focus. [status] always says in words
 * whether real terrain is shown, and if not, why.
 */
class TerrainState(private val activity: Activity, private val maxCells: Int = 160, private val onChange: () -> Unit) {
    var dem: Dem? = null; private set
    var ground: TerrainGround? = null; private set
    /** Read from the GL thread: replaced, never mutated. */
    @Volatile var mesh: TerrainMesh? = null; private set
    var loading = false; private set
    var last: TerrainRepository.Result? = null; private set
    private var requestedCenter: GeoPoint? = null
    private var requestedRadius = 0.0
    private var proj: LocalProjection? = null
    private var meshCenter: Enu? = null
    private var meshHalf = 0.0

    val loaded get() = ground != null

    /** Loads (from cache, downloading what's missing) unless this area is already covered. */
    fun request(center: GeoPoint, radiusM: Double, force: Boolean = false) {
        val prev = requestedCenter
        if (!force && prev != null && Geo.distanceM(prev, center) + radiusM <= requestedRadius && (loading || dem != null)) return
        requestedCenter = center; requestedRadius = radiusM
        Log.i("SkiGateHud", String.format(Locale.US, "terrain request %.5f,%.5f r=%.0f m", center.lat, center.lon, radiusM))
        loading = true; onChange()
        TerrainRepository.load(activity, center, radiusM, download = true) { r ->
            if (activity.isFinishing || activity.isDestroyed) return@load
            loading = false; last = r
            if (r.dem != null) dem = r.dem
            proj?.let { p -> ground = dem?.let { TerrainGround.of(it, p) } }
            meshCenter = null // rebuild
            onChange()
        }
    }

    /**
     * Uses [projection] for heights and keeps a mesh around [focus] at least [halfSizeM] each way.
     * Returns true when the mesh was rebuilt.
     */
    fun bind(projection: LocalProjection, focus: Enu, halfSizeM: Double): Boolean {
        if (proj?.origin != projection.origin) {
            proj = projection; ground = dem?.let { TerrainGround.of(it, projection) }; meshCenter = null; mesh = null
        }
        val g = ground ?: run { if (mesh != null) mesh = null; return false }
        val c = meshCenter
        if (c != null && hypot(focus.east - c.east, focus.north - c.north) + halfSizeM <= meshHalf * 1.05 && halfSizeM >= meshHalf * 0.4) return false
        // Built off the main thread (tens of thousands of DEM samples); the old mesh stays until then.
        val half = halfSizeM * 1.3
        meshCenter = focus; meshHalf = half
        val gen = ++generation
        val minCell = TileMath.metersPerPixel(projection.origin.lat, g.dem.zoom)
        builder.execute {
            val t0 = System.nanoTime()
            val m = TerrainMesh.build(g, focus, half, maxCells = maxCells, minCellM = minCell, elevationOffsetM = g.referenceM)
            Log.i("SkiGateHud", String.format(Locale.US, "terrain mesh %.0f m half-size, %d triangles, %.0f ms", half, m.triangleCount, (System.nanoTime() - t0) / 1e6))
            Handler(Looper.getMainLooper()).post {
                if (gen != generation || activity.isDestroyed) return@post
                mesh = m; onChange()
            }
        }
        return true
    }

    private var generation = 0

    val status: String get() {
        val r = last
        return when {
            loading && ground == null -> "Loading terrain…"
            ground != null && r != null && !r.complete -> "Real terrain, partly loaded (${r.loaded}/${r.wanted} tiles: ${r.error ?: "missing"})"
            ground != null -> "Real terrain · ${r?.source ?: "AWS Terrain Tiles"} · " + ground!!.resolutionText()
            r == null -> "Terrain not loaded"
            r.dem != null -> "Terrain loaded, but not around this course"
            else -> "Terrain not loaded (${r.error ?: "unknown"}) · flat plane shown, estimated"
        }
    }

    val level: Style.Level get() = when {
        ground != null && last?.complete == true -> Style.Level.OK
        loading || ground != null -> Style.Level.LIMITED
        else -> Style.Level.NONE
    }

    companion object {
        private val builder = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "terrain-mesh").apply { isDaemon = true } }

        fun showSources(a: Activity) {
            val body = TextView(a).apply {
                val p = Style.dp(a, 20); setPadding(p, Style.dp(a, 8), p, p); textSize = 13f
                text = BuckHill.ATTRIBUTION + "\n\n" + BuckHill.DNR_ATTRIBUTION + "\n\n" + TerrainRepository.ATTRIBUTION
            }
            AlertDialog.Builder(a).setTitle("Terrain data sources").setView(ScrollView(a).apply { addView(body) })
                .setPositiveButton("Close", null).show()
        }
    }
}
