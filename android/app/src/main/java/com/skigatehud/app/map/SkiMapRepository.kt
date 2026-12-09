package com.skigatehud.app.map

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.skigatehud.core.geo.BuckHill
import com.skigatehud.core.geo.OverpassParser
import com.skigatehud.core.geo.SkiMap
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Buck Hill's runs and lifts from OpenStreetMap, through the public Overpass API
 * (overpass-api.de). A copy downloaded on 9 Dec 2026 is built into the app (assets/osm); "Download
 * runs" fetches a newer one, cached on the device (filesDir/osm/buckhill.json). Shown with
 * "© OpenStreetMap contributors" (ODbL). Nothing is made up: names and difficulties shown on the
 * map are checked against the official trail maps in [com.skigatehud.core.geo.BuckHillTrails].
 */
object SkiMapRepository {
    private const val TAG = "SkiGateHud"
    const val ENDPOINT = "https://overpass-api.de/api/interpreter"
    /**
     * Public Overpass instances tried in order when the main one fails or answers with an error
     * page (all serve the same OpenStreetMap data under ODbL; see the Overpass API wiki's list of
     * public instances).
     */
    val ENDPOINTS = listOf(ENDPOINT, "https://overpass.kumi.systems/api/interpreter", "https://overpass.private.coffee/api/interpreter")

    data class State(val map: SkiMap, val source: String, val error: String?, val loading: Boolean)

    @Volatile var state = State(SkiMap.EMPTY, "not loaded", null, false); private set
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "osm").apply { isDaemon = true } }

    /** Replaceable for tests: posts the Overpass query and returns the JSON text, or throws. */
    @Volatile var fetcher: (String) -> String = ::httpPost

    fun cacheFile(ctx: Context) = File(ctx.filesDir, "osm/buckhill.json")

    fun query() = OverpassParser.query(BuckHill.SOUTH, BuckHill.WEST, BuckHill.NORTH, BuckHill.EAST)

    /** Loads the cached copy (if any) without network. [done] runs on the main thread. */
    fun loadCached(ctx: Context, done: (State) -> Unit) {
        val app = ctx.applicationContext
        exec.execute {
            val f = cacheFile(app)
            val s = if (!f.isFile) bundled(app) else try {
                val m = OverpassParser.parse(f.readText())
                State(m, "OpenStreetMap, downloaded ${java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(f.lastModified()))}" +
                    (m.timestamp?.let { " (data as of ${it.take(10)})" } ?: ""), null, false)
            } catch (e: Exception) {
                Log.w(TAG, "osm cache unreadable", e); f.delete()
                bundled(app).copy(error = "saved copy was damaged and was removed")
            }
            post { state = s; done(s) }
        }
    }

    /** Downloads fresh data from OpenStreetMap; keeps the old copy if that fails. */
    fun download(ctx: Context, done: (State) -> Unit) {
        val app = ctx.applicationContext
        state = state.copy(loading = true, error = null)
        exec.execute {
            val s = try {
                val json = fetcher(query())
                val m = OverpassParser.parse(json) // validate before replacing the cache
                val f = cacheFile(app); f.parentFile?.mkdirs()
                val tmp = File(f.path + ".part"); tmp.writeText(json); if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
                Log.i(TAG, "osm downloaded: ${m.runs.size} runs, ${m.lifts.size} lifts, ${m.areas.size} areas")
                State(m, "OpenStreetMap, downloaded just now" + (m.timestamp?.let { " (data as of ${it.take(10)})" } ?: ""), null, false)
            } catch (e: Exception) {
                val why = when (e) {
                    is java.net.UnknownHostException -> "no internet connection"
                    is java.net.SocketTimeoutException -> "OpenStreetMap server timed out"
                    else -> e.message ?: e.javaClass.simpleName
                }
                Log.w(TAG, "osm download failed: $why")
                state.copy(loading = false, error = why)
            }
            post { state = s; done(s) }
        }
    }

    /** Path of the OSM extract built into the app (tools/osm_xml_to_overpass.py). */
    const val ASSET = "osm/buckhill_osm.json"
    /** When the built-in extract was downloaded from api.openstreetmap.org. */
    const val BUNDLED_DATE = "9 Dec 2026"

    /** The Buck Hill runs and lifts built into the app: works offline, replaced by a newer download. */
    fun bundled(ctx: Context): State = try {
        val m = ctx.assets.open(ASSET).use { OverpassParser.parse(it.readBytes().toString(Charsets.UTF_8)) }
        State(m, "OpenStreetMap, built in (downloaded $BUNDLED_DATE)", null, false)
    } catch (e: Exception) {
        Log.w(TAG, "bundled osm unreadable", e)
        State(SkiMap.EMPTY, "not downloaded yet", null, false)
    }

    private fun post(r: () -> Unit) = Handler(Looper.getMainLooper()).post(r)

    /** Tries each server in [ENDPOINTS]; the first JSON answer wins. Throws the last error. */
    private fun httpPost(q: String): String {
        var last: Exception? = null
        for (url in ENDPOINTS) {
            try {
                val body = httpPost(url, q)
                if (body.trimStart().startsWith("{")) return body
                last = IOException("${URL(url).host} answered with an error page instead of data")
            } catch (e: Exception) { last = e }
            Log.w(TAG, "osm server $url failed: ${last?.message}")
        }
        throw last ?: IOException("no OpenStreetMap server")
    }

    private fun httpPost(endpoint: String, q: String): String {
        val c = URL(endpoint).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 40_000
        c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("User-Agent", "SkiGateHud (Android; course planning)")
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        try {
            c.outputStream.use { it.write(("data=" + URLEncoder.encode(q, "UTF-8")).toByteArray()) }
            if (c.responseCode == 429) throw IOException("OpenStreetMap server is busy (rate limit); try again in a minute")
            if (c.responseCode != 200) throw IOException("OpenStreetMap server answered HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally { c.disconnect() }
    }

    fun resetForTest() { state = State(SkiMap.EMPTY, "not loaded", null, false) }
}
