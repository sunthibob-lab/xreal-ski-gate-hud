package com.skigatehud.app

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.EditText
import android.widget.ScrollView
import android.widget.SeekBar
import com.skigatehud.app.glasses.ArPreviewActivity
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.indoor.AlpineFactoryActivity
import com.skigatehud.app.indoor.IndoorCourseActivity
import com.skigatehud.app.indoor.IndoorStore
import com.skigatehud.app.indoor.SessionHistoryActivity
import com.skigatehud.app.indoor.SessionLogActivity
import com.skigatehud.app.indoor.SessionPrepActivity
import com.skigatehud.app.indoor.TrainingProfilesActivity
import com.skigatehud.core.geo.HillModel
import com.skigatehud.core.indoor.Goal
import com.skigatehud.core.indoor.IndoorCourse
import com.skigatehud.core.indoor.TrainingLog
import com.skigatehud.core.indoor.TrainingPlan
import com.skigatehud.core.indoor.TrainingSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * Alpine Factory training mode: every screen opens, the flows store what was typed (and only
 * that), AR and calibration sit behind the stationary confirmation, virtual courses stay out of
 * the hill courses. Screenshots go to build/screenshots/af_*.png; the sessions in them are
 * example entries made by this test, not real training data.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w891dp-h411dp-land-xhdpi")
class AlpineFactoryTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val out = File("build/screenshots").apply { mkdirs() }

    @Before fun setUp() {
        com.skigatehud.app.terrain.TerrainRepository.fetcher = { throw java.io.IOException("offline (test)") }
        com.skigatehud.app.terrain.TerrainRepository.clearMemoryForTest()
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        LocationHub.resetForTest()
        HomeActivity.safetyShown = true
        IndoorStore.logFile(app).delete()
        IndoorStore.coursesDir(app).deleteRecursively()
        Storage.coursesDir(app).deleteRecursively(); Storage.selectCourse(app, null)
    }

    @After fun tearDown() = LocationHub.resetForTest()

    private fun settle(a: Activity, ms: Int = 400) {
        repeat(ms / 16) { ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS) }
        a.window.decorView.apply { measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)); layout(0, 0, width, height) }
    }

    private fun shot(a: Activity, name: String) {
        val root = a.window.decorView
        val bmp = Bitmap.createBitmap(root.width.coerceAtLeast(1), root.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        FileOutputStream(File(out, "af_$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The whole scrolling page (first ScrollView) drawn at its full height. */
    private fun page(a: Activity, name: String) {
        val sv = find(a.window.decorView) { it is ScrollView } as ScrollView
        val child = sv.getChildAt(0)
        val bmp = Bitmap.createBitmap(child.width, child.height.coerceAtMost(4000), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(com.skigatehud.app.ui.Style.BG); child.draw(c)
        FileOutputStream(File(out, "af_$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun find(v: View, pred: (View) -> Boolean): View? {
        if (pred(v)) return v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), pred)?.let { return it }
        return null
    }

    private fun texts(v: View): String = buildString {
        if (v is android.widget.TextView) append(v.text).append('\n')
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) append(texts(v.getChildAt(i)))
    }

    private fun <T : Activity> start(cls: Class<T>, i: Intent? = null): T =
        (if (i == null) Robolectric.buildActivity(cls) else Robolectric.buildActivity(cls, i)).setup().get().also { settle(it) }

    /** Example entries for the screenshots and charts (made by the test, labelled as such). */
    private fun exampleLog(): TrainingLog {
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        val course = IndoorStore.saveCourse(app, IndoorCourse.build(IndoorCourse.Spec(name = "Short slalom drill", gateCount = 8, spacingM = 7.0, courseWidthM = 3.0, pitchDeg = 16.0)))
        val ex = listOf(
            TrainingSession("s1", now - 20 * day, "fundamentals", "Balance over the middle of the skis", null, null, 30, 8, "Calmer stance", "Leaning back at the bottom", "Hands forward, look ahead", "Example entry", 3,
                listOf(Goal("Stay centred", true), Goal("Quiet upper body", false))),
            TrainingSession("s2", now - 13 * day, "parallel", "Matching skis early", course.name, null, 45, 12, "Skis together sooner", "Uphill ski lags", "Start the turn with both feet", "Example entry", 4,
                listOf(Goal("Match before the fall line", true))),
            TrainingSession("s3", now - 6 * day, "slalom", "Rhythm", course.name, null, null, 10, "Kept rhythm in the middle", "Late at gate 5", "", "Example entry, duration not noted", 4,
                listOf(Goal("Early pressure", false), Goal("Quiet hands", true))),
            TrainingSession("s4", now - 1 * day, "short_radius", "Pole plant timing", null, null, 40, null, "Pole timing", "", "Good progress on timing", "Example entry, runs not counted", 5),
        )
        var log = TrainingLog()
        ex.forEach { log = log.withSession(it) }
        log = log.withPlan(TrainingPlan("p1", now, "slalom", course.name, listOf("Early pressure", "Quiet hands", "Look two gates ahead"), "Example plan", instructorDiscussion = "Example: work on timing first"))
        IndoorStore.save(app, log)
        return log
    }

    @Test fun homeOpensTheTrainingMode() {
        val home = start(HomeActivity::class.java)
        val card = home.findViewById<View>(R.id.btnAlpineFactory)
        assertTrue(texts(card).contains("ALPINE FACTORY TRAINING"))
        card.performClick()
        assertEquals(AlpineFactoryActivity::class.java.name, shadowOf(home).nextStartedActivity.component!!.className)
    }

    @Test fun dashboardShowsRuleAndOpensEachAction() {
        exampleLog()
        val a = start(AlpineFactoryActivity::class.java)
        val all = texts(a.window.decorView)
        assertTrue(all.contains("prohibits cell phones"))
        assertTrue(all.contains("never on the slope"))
        assertTrue(all.contains("No public data interface"))
        val expect = mapOf(
            R.id.btnIndoorStart to SessionPrepActivity::class.java, R.id.btnIndoorFocus to TrainingProfilesActivity::class.java,
            R.id.btnIndoorSessions to SessionHistoryActivity::class.java, R.id.btnIndoorReview to SessionHistoryActivity::class.java,
            R.id.btnIndoorCourse to IndoorCourseActivity::class.java, R.id.btnIndoorProgress to SessionHistoryActivity::class.java,
            R.id.btnIndoorLogPlan to SessionLogActivity::class.java)
        for ((id, cls) in expect) {
            a.findViewById<View>(id).performClick()
            assertEquals(cls.name, shadowOf(a).nextStartedActivity.component!!.className)
        }
        a.findViewById<View>(R.id.btnIndoorReview).performClick()
        assertEquals(SessionHistoryActivity.TAB_REVIEW, shadowOf(a).nextStartedActivity.getIntExtra(SessionHistoryActivity.EXTRA_TAB, -1))
        shot(a, "dashboard"); page(a, "dashboard_full")
    }

    @Test fun profilesKeepEditedGoalsAndFeedback() {
        val a = start(TrainingProfilesActivity::class.java, Intent(app, TrainingProfilesActivity::class.java).putExtra(TrainingProfilesActivity.EXTRA_PROFILE, "carving"))
        assertTrue(texts(a.window.decorView).contains("not coaching instructions"))
        shot(a, "profiles"); page(a, "profiles_full")
        a.findViewById<EditText>(R.id.indoorObjectives).setText("Roll the knees\n\nHold the edge longer\n")
        a.findViewById<View>(R.id.btnIndoorSaveObjectives).performClick(); settle(a)
        assertEquals(listOf("Roll the knees", "Hold the edge longer"), IndoorStore.load(app).objectivesFor("carving"))
        a.findViewById<EditText>(R.id.indoorProfileFeedback).setText("Good edge, more patience")
        a.findViewById<View>(R.id.btnIndoorAddFeedback).performClick(); settle(a)
        assertEquals("Good edge, more patience", IndoorStore.load(app).settingsFor("carving").feedback.single().text)
        // Another profile still has the suggestions.
        assertTrue(IndoorStore.load(app).objectivesFor("parallel").isNotEmpty())
    }

    @Test fun prepSavesActivePlanAndGatesTheArPreview() {
        val f = IndoorStore.saveCourse(app, IndoorCourse.build(IndoorCourse.Spec(name = "Drill A")))
        val a = start(SessionPrepActivity::class.java, Intent(app, SessionPrepActivity::class.java).putExtra(TrainingProfilesActivity.EXTRA_PROFILE, "long_radius"))
        // Goals start from the profile's objectives.
        assertTrue(a.findViewById<EditText>(R.id.prepGoals).text.isNotBlank())
        a.findViewById<EditText>(R.id.prepGoals).setText("Patient turns\nStay tall")
        a.findViewById<EditText>(R.id.prepDiscussion).setText("Instructor: long turns first")
        (find(a.window.decorView) { it.tag == "check_0" } as android.widget.CheckBox).performClick()
        // AR without a course: nothing opens.
        a.findViewById<View>(R.id.btnPrepAr).performClick()
        assertNull(shadowOf(a).nextStartedActivity)
        // Pick the course through the dialog.
        a.findViewById<View>(R.id.btnPrepCourse).performClick(); settle(a)
        shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(1); settle(a)
        assertTrue(texts(a.window.decorView).contains("Drill A"))
        shot(a, "prep"); page(a, "prep_full")
        // AR asks first; cancelling opens nothing.
        a.findViewById<View>(R.id.btnPrepAr).performClick(); settle(a)
        var dlg = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        assertTrue(shadowOf(dlg).message.toString().contains("standing still"))
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); settle(a)
        assertNull(shadowOf(a).nextStartedActivity)
        a.findViewById<View>(R.id.btnPrepAr).performClick(); settle(a)
        dlg = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); settle(a)
        val i = shadowOf(a).nextStartedActivity
        assertEquals(ArPreviewActivity::class.java.name, i.component!!.className)
        assertEquals(f.name, i.getStringExtra(ArPreviewActivity.EXTRA_INDOOR_COURSE))
        a.findViewById<View>(R.id.btnPrepSave).performClick(); settle(a)
        val plan = IndoorStore.load(app).activePlan!!
        assertEquals("long_radius", plan.profileId)
        assertEquals(listOf("Patient turns", "Stay tall"), plan.goals)
        assertEquals(f.name, plan.courseFile)
        assertEquals("Instructor: long turns first", plan.instructorDiscussion)
        assertTrue(plan.checklist[0].checked)
    }

    @Test fun logStoresOnlyWhatWasEntered() {
        val now = System.currentTimeMillis()
        IndoorStore.save(app, TrainingLog().withPlan(TrainingPlan("p9", now, "carving", goals = listOf("Hold the edge"))))
        val a = start(SessionLogActivity::class.java)
        assertTrue(texts(a.window.decorView).contains(SessionLogActivity.ENTERED))
        assertTrue(texts(a.window.decorView).contains("Hold the edge"))
        shot(a, "log"); page(a, "log_full")
        a.findViewById<EditText>(R.id.logDuration).setText("abc")
        a.findViewById<View>(R.id.btnLogSave).performClick(); settle(a)
        assertTrue(IndoorStore.load(app).sessions.isEmpty())
        a.findViewById<EditText>(R.id.logDuration).setText("50")
        a.findViewById<EditText>(R.id.logWentWell).setText("Edges held")
        (find(a.window.decorView) { it.tag == "goal_0" } as android.view.ViewGroup).let { row ->
            (find(row) { it is android.widget.TextView && it.text == "Met" })!!.performClick()
        }
        a.findViewById<View>(R.id.btnLogSave).performClick(); settle(a)
        val log = IndoorStore.load(app)
        val s = log.sessions.single()
        assertEquals(50, s.durationMin)
        assertNull("repetitions left empty stay empty", s.repetitions)
        assertNull("feeling not chosen stays empty", s.feeling)
        assertEquals("carving", s.profileId)
        assertEquals(true, s.goals.single().achieved)
        assertEquals("p9", s.planId)
        assertNull("logging the planned session closes the plan", log.activePlan)
        assertTrue(a.isFinishing)
    }

    @Test fun historyTabsAndChartsUseEnteredValues() {
        exampleLog()
        for ((tab, name) in listOf(SessionHistoryActivity.TAB_SESSIONS to "sessions", SessionHistoryActivity.TAB_REVIEW to "review", SessionHistoryActivity.TAB_PROGRESS to "progress")) {
            val a = start(SessionHistoryActivity::class.java, Intent(app, SessionHistoryActivity::class.java).putExtra(SessionHistoryActivity.EXTRA_TAB, tab))
            shot(a, "history_$name"); page(a, "history_${name}_full")
            if (tab == SessionHistoryActivity.TAB_PROGRESS) {
                val all = texts(a.window.decorView)
                assertTrue(all.contains("does not measure speed, edge angle, turn radius"))
                assertTrue(all.contains("1 session left blank"))
                val minutes = find(a.findViewById(R.id.indoorChartMinutes)) { it is com.skigatehud.app.ui.ProgressChartView } as com.skigatehud.app.ui.ProgressChartView
                assertEquals(listOf(30.0, 45.0, 40.0), minutes.points.map { it.second })
            }
            if (tab == SessionHistoryActivity.TAB_REVIEW) assertTrue(texts(a.window.decorView).contains("3 of 5"))
        }
    }

    @Test fun courseDesignerSavesVirtualCoursesSeparately() {
        val a = start(IndoorCourseActivity::class.java)
        assertTrue(texts(a.window.decorView).contains("Visualisation only"))
        // Slider: 14 gates.
        a.findViewById<View>(R.id.indoorSliderGates).let { v ->
            val seek = find(v) { it is SeekBar } as SeekBar
            shadowOf(seek).onSeekBarChangeListener.onProgressChanged(seek, 12, true)
        }
        assertEquals(14, a.course.gates.size)
        a.findViewById<View>(R.id.btnIndoorViewStart).performClick(); settle(a)
        a.findViewById<EditText>(R.id.indoorCourseName).setText("GS feel")
        a.findViewById<View>(R.id.btnIndoorSave).performClick(); settle(a)
        val f = a.file!!
        assertTrue(f.isFile && f.parentFile == IndoorStore.coursesDir(app))
        assertTrue(Storage.listCourses(app).isEmpty())
        assertTrue(IndoorCourse.isVirtual(IndoorStore.loadCourse(f)))
        // The software 3D view draws gates in both colours.
        settle(a, 200)
        val scene = a.scene
        val bmp = Bitmap.createBitmap(scene.width, scene.height, Bitmap.Config.ARGB_8888)
        scene.draw(Canvas(bmp))
        var red = 0; var blue = 0
        for (y in 0 until bmp.height step 2) for (x in 0 until bmp.width step 2) {
            val p = bmp.getPixel(x, y); val r = (p shr 16) and 255; val g = (p shr 8) and 255; val b = p and 255
            if (r > 150 && g < 110 && b < 120) red++
            if (b > 150 && r < 110) blue++
        }
        assertTrue("red gates drawn ($red)", red > 20)
        assertTrue("blue gates drawn ($blue)", blue > 20)
        shot(a, "course_designer")
        // Opening the 3D editor and the AR preview pass the indoor file.
        a.findViewById<View>(R.id.btnIndoorEditor).performClick()
        val ed = shadowOf(a).nextStartedActivity
        assertEquals(CourseSetupActivity::class.java.name, ed.component!!.className)
        assertEquals(f.name, ed.getStringExtra(CourseSetupActivity.EXTRA_INDOOR_FILE))
        a.findViewById<View>(R.id.btnIndoorAr).performClick(); settle(a)
        assertNull("AR waits for the stationary confirmation", shadowOf(a).nextStartedActivity)
        (ShadowAlertDialog.getLatestAlertDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick(); settle(a)
        assertEquals(f.name, shadowOf(a).nextStartedActivity.getStringExtra(ArPreviewActivity.EXTRA_INDOOR_COURSE))
    }

    @Test fun gateEditorIndoorModeSkipsTerrainAndHillCourses() {
        val f = IndoorStore.saveCourse(app, IndoorCourse.build(IndoorCourse.Spec(name = "Editor drill", gateCount = 6, pitchDeg = 18.0)))
        val a = start(CourseSetupActivity::class.java, Intent(app, CourseSetupActivity::class.java).putExtra(CourseSetupActivity.EXTRA_INDOOR_FILE, f.name))
        assertTrue(a.indoor)
        assertEquals(6, a.course.gates.size)
        assertEquals(18.0, (a.hill as HillModel).slopeDeg, 0.5)
        assertFalse(a.terrain.loaded)
        a.deleteSelected(); a.select(0); a.deleteSelected()
        assertEquals(5, a.course.gates.size)
        a.save()
        assertEquals(5, IndoorStore.loadCourse(f)!!.gates.size)
        assertTrue("never written to the hill courses", Storage.listCourses(app).isEmpty())
        assertNull("never selected for Live Run", Storage.selectedCourse(app))
        shot(a, "gate_editor_indoor")
    }

    @Test fun arPreviewShowsIndoorCourseOnItsVirtualSlope() {
        val f = IndoorStore.saveCourse(app, IndoorCourse.build(IndoorCourse.Spec(name = "AR drill", gateCount = 8, pitchDeg = 12.0)))
        val a = Robolectric.buildActivity(ArPreviewActivity::class.java,
            Intent(app, ArPreviewActivity::class.java).putExtra(ArPreviewActivity.EXTRA_INDOOR_COURSE, f.name)).setup().get()
        settle(a)
        assertTrue(a.isIndoor)
        assertEquals("AR drill", a.course!!.name)
        assertNotNull(a.viewpoints.firstOrNull())
        assertTrue(texts(a.window.decorView).contains("VIRTUAL INDOOR"))
        assertNull("not selected as the hill course", Storage.selectedCourseFile(app))
        a.setFullScreen(false); settle(a, 200)
        shot(a, "ar_indoor")
    }
}
