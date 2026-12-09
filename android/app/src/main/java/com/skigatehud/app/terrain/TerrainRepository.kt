package com.skigatehud.app.terrain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.skigatehud.core.geo.BuckHill
import com.skigatehud.core.geo.Dem
import com.skigatehud.core.geo.DemTile
import com.skigatehud.core.geo.Geo
import com.skigatehud.core.geo.GeoPoint
import com.skigatehud.core.geo.Terrarium
import com.skigatehud.core.geo.TileId
import com.skigatehud.core.geo.TileMath
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Real elevation data from the public AWS Terrain Tiles dataset (Terrarium PNG, see
 * tilezen/joerd docs/formats.md). Tiles are downloaded once and cached under
 * filesDir/terrain/z/x/y.png, so a hill works offline after it has been loaded once.
 * Nothing is ever invented: tiles that can't be loaded are simply missing, and the views say so.
 */
object TerrainRepository {
    private const val TAG = "SkiGateHud"
    /** Upper bound per request: keeps downloads (~100 kB per tile) and memory reasonable. */
    const val MAX_TILES = 30

    data class Result(
        val dem: Dem?,
        val zoom: Int,
        val wanted: Int,
        val fromCache: Int,
        val downloaded: Int,
        val failed: Int,
        /** Last error in words, e.g. "no internet connection"; null when everything loaded. */
        val error: String?,
        /** Where the elevations came from, in words. */
        val source: String = "AWS Terrain Tiles",
        /** True for the built-in Buck Hill lidar tiles. */
        val builtIn: Boolean = false,
    ) {
        val loaded get() = fromCache + downloaded
        val complete get() = wanted > 0 && loaded == wanted
    }

    private val memory = object : LinkedHashMap<TileId, DemTile>(96, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<TileId, DemTile>?) = size > 72
    }
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "terrain").apply { isDaemon = true } }

    /** Replaceable for tests: fetches one tile's PNG bytes, or throws. */
    @Volatile var fetcher: (TileId) -> ByteArray = ::httpGet

    /** z15 (~3 m pixels) for a ski run, z14 for a wider area. */
    fun zoomFor(radiusM: Double) = if (radiusM <= 900) Terrarium.MAX_ZOOM else 14

    /** Tests can switch the built-in Buck Hill tiles off to exercise the download path. */
    @Volatile var useBuiltIn = true

    /** Which of the two built-in Buck Hill lidar surveys to use (Settings). */
    @Volatile var buckHillLidar: BuckHill.Lidar = BuckHill.Lidar.USGS_2022
        set(v) { if (v != field) { field = v; synchronized(memory) { memory.clear() } } }

    fun tilesFor(center: GeoPoint, radiusM: Double, zoom: Int = zoomFor(radiusM), maxTiles: Int = MAX_TILES): List<TileId> {
        val sw = Geo.destination(Geo.destination(center, 180.0, radiusM), 270.0, radiusM)
        val ne = Geo.destination(Geo.destination(center, 0.0, radiusM), 90.0, radiusM)
        return TileMath.tilesCovering(sw, ne, zoom).take(maxTiles)
    }

    fun cacheFile(ctx: Context, t: TileId) = File(ctx.filesDir, "terrain/${t.z}/${t.x}/${t.y}.png")

    /** True when every tile for the area is already on the device (no download needed). */
    fun isCached(ctx: Context, center: GeoPoint, radiusM: Double) = tilesFor(center, radiusM).all { cacheFile(ctx, it).isFile }

    /** Loads on a background thread and calls [done] on the main thread. */
    fun load(ctx: Context, center: GeoPoint, radiusM: Double, download: Boolean, done: (Result) -> Unit) {
        val app = ctx.applicationContext
        exec.execute {
            val r = try { loadBlocking(app, center, radiusM, download) } catch (e: Exception) {
                Log.w(TAG, "terrain load failed", e)
                Result(null, zoomFor(radiusM), 0, 0, 0, 0, e.message ?: e.javaClass.simpleName)
            }
            Handler(Looper.getMainLooper()).post { done(r) }
        }
    }

    /**
     * Loads the built-in Buck Hill lidar tiles (zoom 17, from the APK's assets) covering the area.
     * Tiles outside the built-in area are reported as missing, never filled in.
     */
    fun loadBuiltIn(ctx: Context, center: GeoPoint, radiusM: Double): Result {
        val ids = tilesFor(center, radiusM, BuckHill.ZOOM, maxTiles = 64)
        val lidar = buckHillLidar
        val tiles = ArrayList<DemTile>()
        var failed = 0
        for (id in ids) {
            val mem = synchronized(memory) { memory[id] }
            if (mem != null) { tiles += mem; continue }
            val t = if (BuckHill.hasTile(id)) runCatching {
                ctx.assets.open("${lidar.assetDir}/${id.z}/${id.x}/${id.y}.png").use { decode(id, it.readBytes()) }
            }.getOrNull() else null
            if (t == null) { failed++; continue }
            synchronized(memory) { memory[id] = t }
            tiles += t
        }
        Log.i(TAG, "terrain built-in Buck Hill ${lidar.name} z${BuckHill.ZOOM} wanted=${ids.size} loaded=${tiles.size} outside=$failed")
        return Result(if (tiles.isEmpty()) null else Dem(BuckHill.ZOOM, tiles), BuckHill.ZOOM, ids.size, tiles.size, 0, failed,
            if (failed > 0) "outside the built-in Buck Hill area" else null, lidar.sourceShort, builtIn = true)
    }

    /** Loads cached tiles and (if [download]) fetches the missing ones. Call off the main thread. */
    fun loadBlocking(ctx: Context, center: GeoPoint, radiusM: Double, download: Boolean): Result {
        if (useBuiltIn && BuckHill.covers(center, radiusM)) return loadBuiltIn(ctx, center, radiusM)
        val zoom = zoomFor(radiusM)
        val ids = tilesFor(center, radiusM, zoom)
        val tiles = ArrayList<DemTile>()
        var cached = 0; var got = 0; var failed = 0; var error: String? = null
        for (id in ids) {
            val mem = synchronized(memory) { memory[id] }
            if (mem != null) { tiles += mem; cached++; continue }
            val f = cacheFile(ctx, id)
            var bytes: ByteArray? = if (f.isFile) f.readBytes() else null
            val fromCache = bytes != null
            if (bytes == null && download) {
                try {
                    bytes = fetcher(id)
                    f.parentFile?.mkdirs()
                    val tmp = File(f.path + ".part")
                    tmp.writeBytes(bytes); if (!tmp.renameTo(f)) tmp.delete()
                } catch (e: Exception) {
                    error = describe(e); Log.w(TAG, "terrain tile $id: $error")
                }
            }
            val tile = bytes?.let { decode(id, it) }
            if (tile == null) {
                if (bytes != null) { error = "tile $id could not be decoded"; f.delete() }
                failed++; continue
            }
            synchronized(memory) { memory[id] = tile }
            tiles += tile
            if (fromCache) cached++ else got++
        }
        if (failed > 0 && error == null) error = "not downloaded yet"
        Log.i(TAG, "terrain z$zoom wanted=${ids.size} cache=$cached downloaded=$got failed=$failed${error?.let { " ($it)" } ?: ""}")
        return Result(if (tiles.isEmpty()) null else Dem(zoom, tiles), zoom, ids.size, cached, got, failed, error)
    }

    fun decode(id: TileId, png: ByteArray): DemTile? {
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inScaled = false; inPremultiplied = false }
        val bmp = BitmapFactory.decodeByteArray(png, 0, png.size, opts) ?: return null
        try {
            if (bmp.width != TileMath.SIZE || bmp.height != TileMath.SIZE) return null
            val px = IntArray(TileMath.SIZE * TileMath.SIZE)
            bmp.getPixels(px, 0, TileMath.SIZE, 0, 0, TileMath.SIZE, TileMath.SIZE)
            return DemTile(id, Terrarium.decodeArgb(px))
        } finally { bmp.recycle() }
    }

    private fun httpGet(id: TileId): ByteArray {
        val c = URL(Terrarium.url(id)).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "SkiGateHud (Android)")
        try {
            if (c.responseCode != 200) throw IOException("server answered HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    private fun describe(e: Exception): String = when (e) {
        is java.net.UnknownHostException -> "no internet connection"
        is java.net.SocketTimeoutException -> "download timed out"
        else -> e.message ?: e.javaClass.simpleName
    }

    fun clearMemoryForTest() = synchronized(memory) { memory.clear() }

    /** Required attribution for the AWS Terrain Tiles sources (tilezen/joerd docs/attribution.md). */
    const val ATTRIBUTION_SHORT = "Terrain: AWS Terrain Tiles (Mapzen/Tilezen) · SRTM, EU-DEM, 3DEP and others"
    const val ATTRIBUTION = """Elevation data: AWS Terrain Tiles (Mapzen / Tilezen joerd), Terrarium format.

• ArcticDEM terrain data DEM(s) were created from DigitalGlobe, Inc., imagery and funded under National Science Foundation awards 1043681, 1559691, and 1542736;
• Australia terrain data © Commonwealth of Australia (Geoscience Australia) 2017;
• Austria terrain data © offene Daten Österreichs – Digitales Geländemodell (DGM) Österreich;
• Canada terrain data contains information licensed under the Open Government Licence – Canada;
• Europe terrain data produced using Copernicus data and information funded by the European Union - EU-DEM layers;
• Global ETOPO1 terrain data U.S. National Oceanic and Atmospheric Administration;
• Mexico terrain data source: INEGI, Continental relief, 2016;
• New Zealand terrain data Copyright 2011 Crown copyright (c) Land Information New Zealand and the New Zealand Government (All rights reserved);
• Norway terrain data © Kartverket;
• United Kingdom terrain data © Environment Agency copyright and/or database right 2015. All rights reserved;
• United States 3DEP (formerly NED) and global GMTED2010 and SRTM terrain data courtesy of the U.S. Geological Survey.

Accuracy: the grid is several metres at best, and the source data is often coarser (around 25–30 m in much of Europe). It shows the shape of the hill, not snow depth, bumps or the exact piste surface."""
}
