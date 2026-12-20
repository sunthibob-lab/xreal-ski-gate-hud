package com.skigatehud.app.indoor

import android.content.Context
import android.util.Log
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.Gpx
import com.skigatehud.core.indoor.IndoorCourse
import com.skigatehud.core.indoor.TrainingLog
import com.skigatehud.core.indoor.TrainingLogJson
import java.io.File

/**
 * On-device storage for the Alpine Factory mode: one JSON file for plans, sessions and profile
 * notes, and a separate folder of virtual indoor courses (GPX, like other courses) so they never
 * mix with courses on a real hill. Nothing leaves the device.
 */
object IndoorStore {
    private const val TAG = "SkiGateHud"

    fun logFile(ctx: Context) = File(ctx.filesDir, "indoor/training_log.json")
    fun coursesDir(ctx: Context) = File(ctx.filesDir, "indoor_courses").apply { mkdirs() }

    fun load(ctx: Context): TrainingLog {
        val f = logFile(ctx)
        if (!f.isFile) return TrainingLog()
        return try { TrainingLogJson.read(f.readText()) } catch (e: Exception) {
            // Keep the unreadable file aside instead of losing it.
            Log.w(TAG, "training log unreadable", e)
            f.renameTo(File(f.path + ".damaged-" + System.currentTimeMillis()))
            TrainingLog()
        }
    }

    fun save(ctx: Context, log: TrainingLog) {
        val f = logFile(ctx); f.parentFile?.mkdirs()
        val tmp = File(f.path + ".part")
        tmp.writeText(TrainingLogJson.write(log))
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    /** Applies [change] to the stored log and saves it; returns the new log. */
    fun update(ctx: Context, change: (TrainingLog) -> TrainingLog): TrainingLog = change(load(ctx)).also { save(ctx, it) }

    private fun safe(name: String) = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().take(60).ifEmpty { "Indoor course" }

    fun listCourses(ctx: Context): List<File> =
        coursesDir(ctx).listFiles { f -> f.name.endsWith(".gpx") }.orEmpty().sortedByDescending { it.lastModified() }

    fun loadCourse(f: File): GeoCourse? = runCatching { f.inputStream().use { Gpx.read(it, f.nameWithoutExtension).course } }.getOrNull()
        ?.takeIf { IndoorCourse.isVirtual(it) }

    fun courseFile(ctx: Context, name: String?): File? = name?.let { File(coursesDir(ctx), it) }?.takeIf { it.isFile }

    /** Saves a virtual course (always marked virtual); [replacing] is removed when the name changed. */
    fun saveCourse(ctx: Context, c: GeoCourse, replacing: File? = null): File {
        val course = if (IndoorCourse.isVirtual(c)) c else c.copy(hill = IndoorCourse.TAG)
        val f = File(coursesDir(ctx), "${safe(course.name)}.gpx")
        f.writeText(Gpx.writeCourse(course))
        if (replacing != null && replacing.name != f.name && replacing.isFile) {
            replacing.delete()
            // Keep plans and sessions pointing at the renamed file.
            val old = replacing.name
            if (logFile(ctx).isFile) update(ctx) { l ->
                l.copy(plans = l.plans.map { if (it.courseFile == old) it.copy(courseFile = f.name) else it },
                    sessions = l.sessions.map { if (it.courseFile == old) it.copy(courseFile = f.name) else it })
            }
        }
        return f
    }

    fun deleteCourse(f: File) = f.delete()
}
