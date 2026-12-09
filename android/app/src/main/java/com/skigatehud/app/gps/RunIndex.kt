package com.skigatehud.app.gps

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.skigatehud.core.geo.DemoData
import com.skigatehud.core.gps.PersonalBests
import com.skigatehud.core.gps.RunSummary
import java.util.concurrent.Executors

/**
 * Summaries of the saved runs for Home, read from the GPX files off the main thread and cached by
 * file (path + size + modified time), so returning to Home does not re-parse every run.
 * Everything here is computed from the recorded points; nothing is invented.
 */
object RunIndex {
    private data class Key(val path: String, val size: Long, val modified: Long)
    private val cache = HashMap<Key, RunSummary>()
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "run-index").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    data class Overview(
        /** All readable runs, newest first. */
        val runs: List<RunSummary>,
        val unreadable: Int,
    ) {
        fun isDemo(r: RunSummary) = r.name.startsWith(DemoData.PREFIX)
        /** Real recordings only (simulated demo runs left out). */
        val real: List<RunSummary> get() = runs.filter { !isDemo(it) }
        val bests: PersonalBests get() = PersonalBests.of(real)
        val totalDistanceM: Double get() = real.sumOf { it.stats.distanceM }
        val totalSeconds: Double get() = real.sumOf { it.stats.durationSeconds }
    }

    /** Loads in the background and calls [done] on the main thread. */
    fun load(ctx: Context, done: (Overview) -> Unit) {
        val files = Storage.listRuns(ctx)
        io.execute {
            var bad = 0
            val list = files.mapNotNull { f ->
                val key = Key(f.absolutePath, f.length(), f.lastModified())
                synchronized(cache) { cache[key] } ?: runCatching { Storage.load(f).run }.getOrNull()?.let { run ->
                    RunSummary.of(f.absolutePath, run).also { s -> synchronized(cache) { cache[key] = s } }
                } ?: run { bad++; null }
            }
            main.post { done(Overview(list, bad)) }
        }
    }

    fun clearForTest() = synchronized(cache) { cache.clear() }
}
