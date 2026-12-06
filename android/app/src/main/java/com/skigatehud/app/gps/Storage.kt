package com.skigatehud.app.gps

import android.content.Context
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.Gpx
import com.skigatehud.core.geo.GpxContent
import com.skigatehud.core.gps.RecordedRun
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Runs and courses are plain GPX 1.1 files in app-private storage. */
object Storage {
    private const val PREFS = "skigatehud"
    private const val KEY_COURSE = "selected_course"

    fun runsDir(ctx: Context) = File(ctx.filesDir, "runs").apply { mkdirs() }
    fun coursesDir(ctx: Context) = File(ctx.filesDir, "courses").apply { mkdirs() }

    private fun safe(name: String) = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().take(60).ifEmpty { "untitled" }

    fun defaultRunName(timeMs: Long): String =
        "Run " + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(timeMs))

    fun saveRun(ctx: Context, run: RecordedRun, course: GeoCourse?): File {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(run.startTimeMs))
        val f = File(runsDir(ctx), "$stamp ${safe(run.name)}.gpx")
        f.writeText(Gpx.writeRun(run, course))
        return f
    }

    fun listRuns(ctx: Context): List<File> =
        runsDir(ctx).listFiles { f -> f.name.endsWith(".gpx") }.orEmpty().sortedByDescending { it.name }

    fun load(file: File): GpxContent = file.inputStream().use { Gpx.read(it, file.nameWithoutExtension) }

    fun saveCourse(ctx: Context, course: GeoCourse): File {
        val f = File(coursesDir(ctx), "${safe(course.name)}.gpx")
        f.writeText(Gpx.writeCourse(course))
        return f
    }

    fun listCourses(ctx: Context): List<File> =
        coursesDir(ctx).listFiles { f -> f.name.endsWith(".gpx") }.orEmpty().sortedBy { it.name.lowercase() }

    /** Deletes a saved course file (and clears the Live Run selection if it was selected). */
    fun deleteCourse(ctx: Context, file: File): Boolean {
        if (selectedCourseFile(ctx)?.name == file.name) selectCourse(ctx, null)
        return file.delete()
    }

    fun loadCourse(file: File): GeoCourse? = runCatching { load(file).course }.getOrNull()

    fun selectedCourseFile(ctx: Context): File? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_COURSE, null)
            ?.let { File(coursesDir(ctx), it) }?.takeIf { it.exists() }

    fun selectCourse(ctx: Context, file: File?) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_COURSE, file?.name).apply()

    fun selectedCourse(ctx: Context): GeoCourse? = selectedCourseFile(ctx)?.let { loadCourse(it) }

    private const val KEY_HILL = "hill_name"

    /** Ski hill name typed by the user (the app has no map database to look it up). */
    fun hillName(ctx: Context): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_HILL, null)?.takeIf { it.isNotBlank() }

    fun setHillName(ctx: Context, name: String?) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_HILL, name?.trim()?.takeIf { it.isNotEmpty() }).apply()

    fun runCount(ctx: Context): Int = runsDir(ctx).list { _, n -> n.endsWith(".gpx") }?.size ?: 0

    /** Start time of the newest run, from its file name (no parsing of GPX). */
    fun lastRunTimeMs(ctx: Context): Long? = listRuns(ctx).firstOrNull()?.name?.take(15)?.let {
        runCatching { SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).parse(it)?.time }.getOrNull()
    }
}
