package com.skigatehud.app.map

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.text.TextUtils
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.skigatehud.app.CourseGLView
import com.skigatehud.app.CourseViewActivity
import com.skigatehud.app.OrientationTracker
import com.skigatehud.app.R
import com.skigatehud.app.Ui
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.app.gps.Storage
import com.skigatehud.app.terrain.TerrainState
import com.skigatehud.app.ui.SectionActivity
import com.skigatehud.app.ui.Style
import com.skigatehud.app.ui.Expandable
import com.skigatehud.app.ui.LabeledSlider
import com.skigatehud.app.ui.iconButton
import com.skigatehud.core.CameraPose
import com.skigatehud.core.GateColor
import com.skigatehud.core.SceneFrame
import com.skigatehud.core.ScreenMath
import com.skigatehud.core.ScreenPt
import com.skigatehud.core.geo.BuckHillTrails
import com.skigatehud.core.geo.BuckHill
import com.skigatehud.core.geo.CourseGenerator
import com.skigatehud.core.geo.CourseInspection
import com.skigatehud.core.geo.Enu
import com.skigatehud.core.geo.GeoCameras
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.GateSource
import com.skigatehud.core.geo.GateStatus
import com.skigatehud.core.geo.GateSurvey
import com.skigatehud.core.geo.GateSurveyor
import com.skigatehud.core.geo.GeoOverlay
import com.skigatehud.core.geo.GeoPoint
import com.skigatehud.core.geo.GeoSceneBuilder
import com.skigatehud.core.geo.LocalProjection
import com.skigatehud.core.geo.MapLine
import com.skigatehud.core.geo.Polyline
import com.skigatehud.core.geo.RunDifficulty
import com.skigatehud.core.geo.SkiMap
import com.skigatehud.core.geo.SlopeRouter
import com.skigatehud.core.geo.fallLineDegAt
import com.skigatehud.core.geo.slopeDegAt
import com.skigatehud.core.gps.FixSource
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/**
 * Buck Hill map: the real hill in 3D (USGS 1 m lidar built into the app) with its runs and lifts
 * from OpenStreetMap, and the main place to plan a course:
 *  - one finger pans, two fingers pinch (zoom), twist (rotate) and move up/down together (tilt);
 *  - "Set start" / "Set finish", tap the hill, "Generate course": gates follow the slope;
 *  - drag a gate to move it, "Add gate", "Delete gate", save, open, delete.
 *
 * Planning only: positions are map positions, and GPS (± metres) is never treated as precise
 * enough to place or find a gate. Hidden while GPS shows you moving.
 */
open class HillMapActivity : SectionActivity(), Choreographer.FrameCallback {
    /** True for the 3D Mountain tab (look around, read spots, pick start/finish); false for Course Creator. */
    open val explore: Boolean get() = false
    override val section: Section get() = if (explore) Section.MOUNTAIN else Section.MAP

    enum class Mode { VIEW, PICK_START, PICK_FINISH, ADD_GATE }

    private class SceneInput(val course: GeoCourse, val camera: CameraPose, val overlay: GeoOverlay,
                             val ground: com.skigatehud.core.geo.Ground, val mesh: com.skigatehud.core.geo.TerrainMesh?, val hidden: Boolean, val fog: Float)

    val proj = LocalProjection(BuckHill.CENTER)
    val terrain = TerrainState(this, maxCells = 420) { onTerrainChanged() }
    var skiMap: SkiMap = SkiMap.EMPTY; private set
    private var skiLocal: List<Pair<SkiMapItem, List<Enu>>> = emptyList()

    // ---- trail map (v6.1): official names and ratings over the OpenStreetMap lines
    var trails: List<DrawnTrail> = emptyList(); private set
    var lifts: List<DrawnLift> = emptyList(); private set
    /** The run tapped or picked from the list: highlighted, others dimmed. */
    var selectedTrail: DrawnTrail? = null; private set
    /** True after "Build course" on a run: the run stays highlighted but its card is closed. */
    private var runCardClosed = false
    var showNames = true; private set
    var showLifts = true; private set
    var shading = true; private set
    var showLegend = true; private set
    /** Top-down map: the camera looks straight down and tilting is off. */
    var view2D = false; private set
    /** Course Creator: the run the course line is kept on ("Build a course on this run"). */
    var routeTrail: DrawnTrail? = null; private set
    private var pendingTrailKey: String? = null
    private var labelHits: List<TrailLayer.LabelBox> = emptyList()
    /** The last label layout drawn (checked by the tests: every name placed, none overlapping). */
    var lastLabels: TrailLayer.LabelLayout? = null; private set
    private var lastScreenRuns: List<TrailLayer.ScreenTrail> = emptyList()

    // ---- map layout (v6.2): the map takes the screen; panels fold away
    /** Side panel (Course Creator tools, or the 3D Mountain run browser) shown beside the map. */
    var panelOpen = true; private set
    /** Full-screen map: no navigation bar, no panel. */
    var fullScreenMap = false; private set
    private lateinit var sceneRow: LinearLayout
    private lateinit var sceneFrame: FrameLayout
    private lateinit var panelColumn: View
    private lateinit var layersCard: LinearLayout
    private lateinit var panelChip: TextView
    private lateinit var fullScreenBtn: android.widget.ImageView
    private lateinit var toolRow: LinearLayout
    private var spotCard: LinearLayout? = null
    private var spotText: TextView? = null
    private var gpsDetail = ""
    private var hintUntil = 0L
    /** Fit the whole mountain once the map has its size (not when a course or spot was opened). */
    private var fitPending = true
    private val layerChips = ArrayList<Pair<TextView, () -> Pair<String, Boolean>>>()
    private lateinit var runCard: LinearLayout
    private lateinit var runCardTitle: TextView
    private lateinit var runCardRating: TextView
    private lateinit var runCardBody: TextView
    private lateinit var runCardNotes: TextView
    private lateinit var runLocator: RunLocatorView
    private lateinit var runCardWhere: TextView
    private lateinit var view2DChip: TextView
    private var trailListBox: LinearLayout? = null
    private var trailFilter = ""

    // ---- course state
    var course = GeoCourse("New course", emptyList(), hill = BuckHill.NAME); private set
    var start: Enu? = null; private set
    var finish: Enu? = null; private set
    var route: List<Enu> = emptyList(); private set
    var routeNote: String? = null; private set
    var settings = CourseGenerator.Settings(gateCount = 12, courseWidthM = 8.0); private set
    var bySpacing = false; private set
    var spacingSetting = 25.0; private set
    var followRuns = true; private set
    var mode = Mode.VIEW; private set
    var selected = -1; private set
    var dirty = false; private set
    var warnings: List<String> = emptyList(); private set
    private var savedFile: File? = null
    private var local: List<Enu> = emptyList()

    // ---- camera
    var camYaw = 0.0; private set
    var camPitch = 0.0; private set
    var camDist = 0.0; private set
    var camCenter = Enu(0.0, 0.0); private set
    var camera = CameraPose(0f, 300f, 300f, 0f, 0f, 0f); private set
    @Volatile private var input: SceneInput? = null
    private var locked = false

    private lateinit var glView: CourseGLView
    private lateinit var overlayView: MapOverlay
    private lateinit var lockOverlay: TextView
    private lateinit var hintText: TextView
    private lateinit var gpsText: TextView
    private lateinit var dataText: TextView
    private lateinit var offlineText: TextView
    /** Result of the last "Check for updates" in words; null until the user checks (nothing is assumed). */
    private var updateCheck: String? = null
    private lateinit var nameText: TextView
    private lateinit var statsText: TextView
    private lateinit var gateList: LinearLayout
    private lateinit var warnText: TextView
    private lateinit var btnStart: Button
    private lateinit var btnFinish: Button
    private lateinit var btnGenerate: Button
    private lateinit var btnAddGate: Button
    private lateinit var btnDelete: Button
    private lateinit var countLabel: TextView
    private lateinit var countValue: TextView
    private lateinit var countNote: TextView
    private lateinit var widthValue: TextView
    private lateinit var colorChip: TextView
    private lateinit var sideChip: TextView
    private lateinit var modeCount: TextView
    private lateinit var modeSpacing: TextView
    private lateinit var followChip: TextView
    private lateinit var directionText: TextView
    private lateinit var runsText: TextView
    private var orientation: OrientationTracker? = null

    // ---- real gates: on-site survey and provenance
    /** Gates added by tapping the map are real gates estimated on the map (true) or plans (false). */
    var tapAddsPhysical = true; private set
    var surveyor: GateSurveyor? = null; private set
    /** Gate being re-surveyed, or -1 to add the surveyed gate as a new one. */
    var surveyTarget = -1; private set
    private var surveyStartMs = 0L
    private var lastSurveyFix: com.skigatehud.core.gps.GpsFix? = null
    var surveyMessage: String = ""; private set
    private lateinit var surveyText: TextView
    private lateinit var btnSurvey: Button
    private lateinit var btnResurvey: Button
    private lateinit var btnGateKind: Button
    private lateinit var tapKindChip: TextView

    // ---- v5.3: presets, target length, ski-terrain check, contours, explore probe, preview
    var difficulty: CourseGenerator.Difficulty? = null; private set
    /** Use only this much of the course line (null = whole line). */
    var lengthTarget: Double? = null; private set
    var terrainCheck = CourseGenerator.TerrainCheck(false); private set
    var showContours = false; private set
    var showSkiMap = true; private set
    @Volatile private var contourLines: List<MapLine> = emptyList()
    private var contourFor: Any? = null
    /** 2D trail map base layer (relief, contours, base-area outlines), built for this terrain + map data. */
    private lateinit var baseMap: TrailBaseMap
    private var baseFor: Pair<Any?, Any?>? = null
    /** Lift loading (lower) and upper ends from the lidar, per lift key. */
    var liftEnds: Map<String, com.skigatehud.core.geo.TrailMapBase.LiftEnds> = emptyMap(); private set
    /** OSM lift pylons (local metres). */
    private var pylons: List<Enu> = emptyList()
    /** 3D Mountain: the spot last tapped. */
    var probe: Enu? = null; private set
    /** Course Creator: the preview shown before saving. */
    var previewing = false; private set
    var orbit = false; private set
    private var lastTouchMs = 0L
    private lateinit var panelScroll: ScrollView
    private lateinit var saveBar: LinearLayout
    private lateinit var sliderSpacing: LabeledSlider
    private lateinit var sliderCount: LabeledSlider
    private lateinit var sliderGateWidth: LabeledSlider
    private lateinit var sliderLength: LabeledSlider
    private lateinit var sliderCourseWidth: LabeledSlider
    private var editPanel: View? = null
    private lateinit var previewPanel: LinearLayout
    private lateinit var previewText: TextView
    private lateinit var previewTable: TextView
    private lateinit var orbitChip: TextView
    private lateinit var probeText: TextView
    private lateinit var elevCard: TextView
    private lateinit var slopeCard: TextView
    private val diffChips = HashMap<CourseGenerator.Difficulty?, TextView>()
    private lateinit var gateWidthValue: TextView
    private lateinit var lengthValue: TextView
    private lateinit var checkText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        orientation = OrientationTracker(this).takeIf { it.available }
        showContours = true
        hintUntil = android.os.SystemClock.uptimeMillis() + 8000
        main.postDelayed({ if (!isDestroyed) refresh() }, 8100)
        buildUi()
        resetCamera()
        terrain.request(BuckHill.CENTER, BuckHill.RADIUS_M)
        terrain.bind(proj, Enu(0.0, 0.0), BuckHill.RADIUS_M)
        SkiMapRepository.loadCached(this) { onSkiMap(it) }
        intent.getStringExtra(EXTRA_COURSE_FILE)?.let { n -> File(Storage.coursesDir(this), n).takeIf { it.isFile }?.let { open(it) } }
        applyEndpointExtras(intent)
        if (!explore && intent.getBooleanExtra(EXTRA_INSPECT, false) && course.gates.isNotEmpty()) { openPreview(); inspectView(CourseInspection.View.OVERVIEW) }
        refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyEndpointExtras(intent)
    }

    /** Start or finish handed over from the 3D Mountain tab. */
    private fun applyEndpointExtras(i: Intent) {
        if (explore) return
        i.getStringExtra(EXTRA_TRAIL)?.let { pendingTrailKey = it; i.removeExtra(EXTRA_TRAIL); tryPendingTrail(); return }
        fun pt(lat: String, lon: String) = if (i.hasExtra(lat)) GeoPoint(i.getDoubleExtra(lat, 0.0), i.getDoubleExtra(lon, 0.0)).takeIf { BuckHill.contains(it) } else null
        val s = pt(EXTRA_START_LAT, EXTRA_START_LON); val f = pt(EXTRA_FINISH_LAT, EXTRA_FINISH_LON)
        i.removeExtra(EXTRA_START_LAT); i.removeExtra(EXTRA_FINISH_LAT)
        if (s == null && f == null) return
        s?.let { start = proj.toLocal(it) }; f?.let { finish = proj.toLocal(it) }
        afterEndpointChange(if (s != null) "start (from 3D Mountain)" else "finish (from 3D Mountain)")
        (s ?: f)?.let { focusOn(proj.toLocal(it)) }
    }

    // ------------------------------------------------------------------ data

    private fun onTerrainChanged() {
        terrain.bind(proj, Enu(0.0, 0.0), BuckHill.RADIUS_M)
        updateContours()
        updateBaseMap()
        if (start != null && finish != null && route.size <= 2 && terrain.loaded && course.gates.isEmpty()) recomputeRoute()
        tryPendingTrail()
        updateRunCard()
        refresh()
    }

    private sealed class SkiMapItem {
        class Run(val run: com.skigatehud.core.geo.SkiRun) : SkiMapItem()
        class Lift(val lift: com.skigatehud.core.geo.SkiLift) : SkiMapItem()
    }

    private fun onSkiMap(s: SkiMapRepository.State) {
        skiMap = s.map
        skiLocal = s.map.runs.map { SkiMapItem.Run(it) to it.points.map(proj::toLocal) } +
            s.map.lifts.map { SkiMapItem.Lift(it) to it.points.map(proj::toLocal) }
        trails = TrailLayer.trails(s.map, proj)
        lifts = TrailLayer.lifts(s.map, proj)
        selectedTrail = selectedTrail?.let { old -> trails.firstOrNull { it.key == old.key } }
        routeTrail = routeTrail?.let { old -> trails.firstOrNull { it.key == old.key } }
        pylons = s.map.places.filter { it.kind == com.skigatehud.core.geo.PlaceKind.PYLON }.map { proj.toLocal(it.point) }
        fillTrailList()
        updateRunCard()
        tryPendingTrail()
        updateBaseMap()
        updateOfflineStatus()
        refresh()
    }

    /**
     * Builds the 2D trail map's base layer in the background: shaded relief and contours from the
     * lidar, OSM trees/buildings/parking/tubing hill/boundary, the base area (the Main Chalet) and
     * the lift loading points (lower end of each lift line, from the lidar).
     */
    private fun updateBaseMap() {
        val g = terrain.ground ?: return
        val map = skiMap
        val key = g to map
        if (baseFor?.first === g && baseFor?.second === map) return
        baseFor = key
        val ls = lifts
        val trailPts = trails.flatMap { it.lines.flatten() }
        routeExec.execute {
            val t0 = System.nanoTime()
            val relief = com.skigatehud.core.geo.TrailMapBase.relief(g, Enu(0.0, 0.0), BASE_MAP_HALF_M, resM = 1.25)
            val contours = com.skigatehud.core.geo.Contours.build(g, Enu(0.0, 0.0), BASE_MAP_HALF_M, cellM = 4.0, intervalM = 5.0).filter { it.points.size >= 4 }
            val features = map.features.map { TrailBaseMap.Feature(it.kind, it.name, it.points.map(proj::toLocal)) }
            val chalet = features.firstOrNull { it.kind == com.skigatehud.core.geo.FeatureKind.BUILDING && it.name == BASE_BUILDING }
            val ends = ls.flatMap { l -> l.lines.mapNotNull { line -> com.skigatehud.core.geo.TrailMapBase.liftEnds(line, g)?.let { l.key to it } } }.toMap()
            val data = TrailBaseMap.Data(relief, features, map.areas.map { a -> a.points.map(proj::toLocal) }, contours,
                chalet?.let { com.skigatehud.core.geo.TrailMapBase.centroid(it.points) }, chalet?.name,
                runsCenter = trailPts.takeIf { it.isNotEmpty() }?.let { com.skigatehud.core.geo.TrailMapBase.centroid(it) })
            Log.i(LocationHub.TAG, String.format(Locale.US, "2D base map: %dx%d relief (%.0f %% covered), %d contours, %d outlines in %.0f ms",
                relief.width, relief.height, relief.coverage * 100, contours.size, features.size, (System.nanoTime() - t0) / 1e6))
            main.post { if (!isDestroyed && baseFor === key) { baseMap.data = data; liftEnds = ends; lastKey = emptyList(); updateRunCard(); updateOfflineStatus(); refresh() } }
        }
    }

    /**
     * What the map needs and whether it is on the device. Only facts the app can see: the built-in
     * lidar and OpenStreetMap copy, a saved download and its date, saved courses. Whether a newer
     * OpenStreetMap edit exists is unknown until the user checks (needs internet).
     */
    fun offlineStatus(): String = buildString {
        val t = terrain.last
        append(when {
            t == null -> "… Terrain: loading"
            t.builtIn -> "✓ Terrain: built into the app (${t.source}) · works offline"
            t.complete -> "✓ Terrain: ${t.loaded} tiles saved on this device (${t.source}) · works offline"
            else -> "! Terrain: ${t.loaded} of ${t.wanted} tiles on this device" + (t.error?.let { " · $it" } ?: "") + " · the rest needs internet"
        })
        val st = SkiMapRepository.state
        val saved = SkiMapRepository.cacheFile(this@HillMapActivity).isFile
        append('\n').append(when {
            st.map.isEmpty -> "! Runs & lifts: not on this device yet · needs internet once"
            saved -> "✓ Runs & lifts: downloaded copy saved on this device · works offline"
            else -> "✓ Runs & lifts: built into the app (OpenStreetMap, ${SkiMapRepository.BUNDLED_DATE}) · works offline"
        })
        st.map.timestamp?.let { append("\n   OpenStreetMap data as of ").append(it.take(10)) }
        append("\n✓ Trail names and difficulties: built in (checked against the official trail map)")
        append('\n').append(if (baseMap.data != null) "✓ 2D map: drawn on the device from the data above" else "… 2D map: preparing")
        val courses = Storage.listCourses(this@HillMapActivity).size
        append("\n✓ Saved courses: $courses on this device · work offline")
        append('\n').append(when {
            st.loading -> "… Checking OpenStreetMap for changes"
            updateCheck != null -> updateCheck
            else -> "Updates: not checked yet (needs internet)"
        })
    }

    private fun updateOfflineStatus() { if (::offlineText.isInitialized) offlineText.text = offlineStatus() }

    /** Downloads the current OpenStreetMap data and says whether it differs from what the map had. */
    fun checkForUpdates() {
        val before = SkiMapRepository.state.map
        SkiMapRepository.download(this) { s ->
            updateCheck = when {
                s.error != null -> "! Update check failed: ${s.error}. The copy on this device is kept."
                s.map.runs == before.runs && s.map.lifts == before.lifts && s.map.areas == before.areas ->
                    "✓ Checked just now: runs and lifts are the same as on this device"
                else -> "✓ Checked just now: newer runs or lifts downloaded and saved (${s.map.runs.size} runs, ${s.map.lifts.size} lifts)"
            }
            onSkiMap(s); updateOfflineStatus()
        }
        updateOfflineStatus(); refresh()
    }

    fun downloadSkiMap() {
        SkiMapRepository.download(this) { s ->
            onSkiMap(s)
            toast(if (s.error != null) "Couldn't download runs and lifts: ${s.error}" else "Runs and lifts loaded from OpenStreetMap: ${s.map.runs.size} runs, ${s.map.lifts.size} lifts.")
        }
        refresh()
    }

    /** True when [e] lies on a mapped run (area outline, or within 15 m of a run line). */
    private fun onMappedRun(e: Enu, items: List<Pair<SkiMapItem, List<Enu>>>): Boolean = items.any { (item, pts) ->
        item is SkiMapItem.Run && (if (item.run.isArea) inside(e, pts) else Polyline.distanceTo(e, pts) <= 15.0)
    }

    private fun inside(p: Enu, poly: List<Enu>): Boolean {
        var c = false; var j = poly.size - 1
        for (i in poly.indices) {
            val a = poly[i]; val b = poly[j]
            if ((a.north > p.north) != (b.north > p.north) && p.east < (b.east - a.east) * (p.north - a.north) / (b.north - a.north) + a.east) c = !c
            j = i
        }
        return c
    }

    /** Elevation contours (5 m, every 25 m brighter) from the loaded terrain, built in the background. */
    private fun updateContours() {
        val g = terrain.ground ?: return
        if (!explore || !showContours || contourFor === g) return
        contourFor = g
        routeExec.execute {
            val t0 = System.nanoTime()
            val ls = com.skigatehud.core.geo.Contours.build(g, Enu(0.0, 0.0), BuckHill.RADIUS_M, cellM = 5.0, intervalM = 5.0)
                .filter { it.points.size >= 4 }
                .map { c -> val major = c.elevationM % 25.0 == 0.0
                    MapLine(c.points, if (major) floatArrayOf(1f, 0.93f, 0.8f) else floatArrayOf(0.85f, 0.88f, 0.9f), if (major) 1.1f else 0.6f, if (major) 0.55f else 0.3f) }
            Log.i(LocationHub.TAG, String.format(Locale.US, "contours: %d lines in %.0f ms", ls.size, (System.nanoTime() - t0) / 1e6))
            main.post { if (!isDestroyed && contourFor === g) { contourLines = ls; refresh() } }
        }
    }

    fun toggleContours() { showContours = !showContours; if (showContours) updateContours() else { contourLines = emptyList(); contourFor = null }; refresh() }
    fun toggleSkiMap() { showSkiMap = !showSkiMap; refresh() }

    /** What the 3D Mountain shows for a tapped spot: real coordinates, lidar elevation, slope, nearest mapped run. */
    fun probeDescription(e: Enu): String = buildString {
        val p = proj.toGeo(e)
        append(String.format(Locale.US, "%.6f, %.6f", p.lat, p.lon))
        val el = elevationAt(e)
        append(el?.let { String.format(Locale.US, "\nElevation %.1f m (NAVD88, lidar ground; snow not included)", it) } ?: "\nElevation: outside the terrain data")
        terrain.ground?.let { g ->
            g.slopeDegAt(e)?.let { append(String.format(Locale.US, "\nSlope %.0f°", it)) }
            g.fallLineDegAt(e)?.let { append(String.format(Locale.US, " · falls towards %.0f° %s", it, compass(it))) }
        }
        val near = trails.flatMap { t -> t.runs.zip(t.lines).map { (r, pts) -> t to if (r.isArea && inside(e, pts)) 0.0 else Polyline.distanceTo(e, pts) } }
            .minByOrNull { it.second }
        fun nm(t: DrawnTrail) = (t.name ?: "unnamed run") + " (" + t.rating.label.lowercase(Locale.US) + ")"
        append(when {
            skiMap.runs.isEmpty() -> "\nNearest run: no run data (download runs)"
            near == null -> ""
            near.second < 1 -> "\nOn run: ${nm(near.first)}"
            else -> String.format(Locale.US, "\nNearest run: %s, %.0f m away (mapped line)", nm(near.first), near.second)
        })
        append(if (onMappedRun(e, skiLocal)) "\n✓ On mapped ski terrain" else if (skiMap.runs.isNotEmpty()) "\n⚠ Not on a mapped run" else "")
    }

    /** Reads a spot (3D Mountain), as a tap on the hill does. */
    fun setProbe(e: Enu?) { probe = e?.takeIf { insideData(it) }; refreshCards(); refresh() }

    private fun useProbeAs(start: Boolean) {
        val e = probe ?: run { toast("Tap the hill first."); return }
        if (!insideData(e)) { toast("That spot is outside the Buck Hill terrain data."); return }
        val p = proj.toGeo(e)
        go(Section.MAP) {
            if (start) { putExtra(EXTRA_START_LAT, p.lat); putExtra(EXTRA_START_LON, p.lon) }
            else { putExtra(EXTRA_FINISH_LAT, p.lat); putExtra(EXTRA_FINISH_LON, p.lon) }
        }
    }

    // ------------------------------------------------------------------ course actions

    fun setStart(e: Enu) { start = e; routeTrail = null; afterEndpointChange("start") }
    fun setFinish(e: Enu) { finish = e; routeTrail = null; afterEndpointChange("finish") }

    private fun afterEndpointChange(what: String) {
        mode = when {
            start == null -> Mode.PICK_START
            finish == null -> Mode.PICK_FINISH
            else -> Mode.VIEW
        }
        recomputeRoute()
        Log.i(LocationHub.TAG, "map set $what")
        refresh()
    }

    /** True while the course line is being computed (off the main thread). */
    var routing = false; private set
    private var pendingGenerate = false
    private var routeGen = 0
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** Finds the course line in the background; [then] runs on the main thread once it's ready. */
    private fun recomputeRoute(then: (() -> Unit)? = null) {
        val s = start; val f = finish
        if (s == null || f == null) { route = emptyList(); routeNote = null; routing = false; return }
        val g = terrain.ground
        val runs = skiLocal.takeIf { skiMap.runs.isNotEmpty() && followRuns }
        val onTrail = routeTrail?.takeIf { followRuns }?.lines
        val gen = ++routeGen
        routing = true
        routeExec.execute {
            val t0 = System.nanoTime()
            // On a chosen run the line is kept within 15 m of that run's mapped line; otherwise on any mapped run.
            val inRun: ((Enu) -> Boolean)? = if (onTrail != null) { e: Enu -> onTrail.any { Polyline.distanceTo(e, it) <= 15.0 } }
                else runs?.let { items -> { e: Enu -> onMappedRun(e, items) } }
            val r = SlopeRouter.route(g, s, f, inRun)
            Log.i(LocationHub.TAG, String.format(Locale.US, "map route %.0f m in %.0f ms: %s", r.lengthM, (System.nanoTime() - t0) / 1e6, r.note))
            main.post {
                if (gen != routeGen || isDestroyed) return@post
                route = r.points; routeNote = r.note; routing = false
                then?.invoke()
                if (pendingGenerate) { pendingGenerate = false; generate() }
                refresh()
            }
        }
    }

    fun swapDirection() {
        val s = start; start = finish; finish = s
        val rebuild = course.gates.isNotEmpty()
        recomputeRoute { if (rebuild) generate() }
        refresh()
    }

    /** Builds gates along the slope-following line from start to finish. */
    fun generate() {
        val s = start; val f = finish
        if (s == null || f == null) { toast("Set a start and a finish on the hill first."); return }
        if (routing || route.size < 2) { if (!routing) recomputeRoute { generate() } else pendingGenerate = true; refresh(); return }
        val sett = (if (bySpacing) settings.copy(gateCount = null, spacingM = spacingSetting) else settings.copy(spacingM = null))
            .copy(lengthM = lengthTarget, difficulty = difficulty)
        val r = SlopeRouter.Route(route, Polyline.length(route), terrain.loaded, null, routeNote ?: "")
        // Gates are checked against mapped runs (and pulled towards the line to stay on them) when run data exists.
        val onRuns = skiLocal.takeIf { skiMap.runs.isNotEmpty() }?.let { items -> { e: Enu -> onMappedRun(e, items) } }
        val res = CourseGenerator.alongRoute(r, proj, sett, terrain.ground, course.name, onRuns)
        course = res.course.copy(hill = BuckHill.NAME)
        warnings = res.warnings
        terrainCheck = res.terrainCheck
        selected = -1; dirty = true; mode = Mode.VIEW
        updateLocal()
        Log.i(LocationHub.TAG, "map generated: " + CourseGenerator.describe(res) + " | " + (routeNote ?: ""))
        refresh()
    }

    private fun updateLocal() { local = course.gates.map { proj.toLocal(it.point) } }

    private fun elevationAt(e: Enu): Double? = terrain.ground?.elevationAt(e)

    fun moveGate(i: Int, e: Enu) {
        course = course.movedGate(i, proj.toGeo(e), elevationAt(e)); dirty = true; updateLocal(); refresh()
    }

    /** Inserts a gate at [e], in course order by its position along the course line. */
    fun addGateAt(e: Enu, source: GateSource = if (tapAddsPhysical) GateSource.MAP_ESTIMATE else GateSource.PLANNED, survey: GateSurvey? = null) {
        val line = route.takeIf { it.size >= 2 } ?: local.takeIf { it.size >= 2 }
        val idx = if (line == null || local.isEmpty()) local.size else {
            val s = along(line, e)
            local.count { along(line, it) < s }
        }
        val w = course.gates.firstOrNull()?.widthM ?: settings.gateWidthM
        course = course.withGateAt(idx, proj.toGeo(e).copy(altM = elevationAt(e)), w, source, survey)
        course = course.copy(gates = course.gates.mapIndexed { i, g -> if (i == idx) g.copy(point = g.point.copy(altM = elevationAt(e))) else g })
        selected = idx; dirty = true; updateLocal(); refresh()
    }

    /** Distance along [line] of the point nearest to [p]. */
    private fun along(line: List<Enu>, p: Enu): Double {
        var best = Double.MAX_VALUE; var bestS = 0.0; var acc = 0.0
        for ((a, b) in line.zipWithNext()) {
            val dx = b.east - a.east; val dy = b.north - a.north
            val l2 = dx * dx + dy * dy; val len = kotlin.math.sqrt(l2)
            val t = if (l2 < 1e-9) 0.0 else (((p.east - a.east) * dx + (p.north - a.north) * dy) / l2).coerceIn(0.0, 1.0)
            val d = hypot(p.east - (a.east + t * dx), p.north - (a.north + t * dy))
            if (d < best) { best = d; bestS = acc + t * len }
            acc += len
        }
        return bestS
    }

    // ---- on-site survey of a physical gate

    /** Start averaging GPS at a physical gate. [target] = gate to re-survey, or -1 for a new gate. */
    fun startSurvey(target: Int) {
        if (!LocationHub.hasPermission(this)) { Ui.requestLocation(this); return }
        surveyor = GateSurveyor(); surveyTarget = target; lastSurveyFix = null
        surveyStartMs = android.os.SystemClock.elapsedRealtime()
        surveyMessage = "Stand still at the gate pole, phone held at the pole. Averaging GPS…"
        Log.i(LocationHub.TAG, "survey start target=$target")
        refresh()
    }

    fun cancelSurvey(reason: String = "Survey cancelled.") { surveyor = null; surveyMessage = reason; refresh() }

    /** Called every frame while surveying: feeds new fixes, finishes or times out. */
    private fun stepSurvey() {
        val sv = surveyor ?: return
        val f = LocationHub.lastFix
        if (f != null && f !== lastSurveyFix) {
            lastSurveyFix = f
            sv.add(f, LocationHub.recorder.lastSpeed.mps)
        }
        val res = sv.result()
        val elapsed = (android.os.SystemClock.elapsedRealtime() - surveyStartMs) / 1000
        when {
            res != null -> finishSurvey(res.first, res.second)
            elapsed > SURVEY_TIMEOUT_S -> cancelSurvey("Survey failed after ${SURVEY_TIMEOUT_S} s: only ${sv.count}/${sv.target} usable fixes " +
                "(${sv.rejected} rejected: ${sv.lastOutcome?.let { outcomeText(it) } ?: "no GPS"}). Nothing was saved.")
            else -> {
                val msg = "Surveying ${if (surveyTarget >= 0) "gate ${surveyTarget + 1}" else "a new gate"}: ${sv.count}/${sv.target} fixes · ${elapsed}s" +
                    (sv.lastOutcome?.takeIf { it != GateSurveyor.Outcome.ACCEPTED }?.let { " · last fix " + outcomeText(it) } ?: "") +
                    "\nStand still at the pole. Tap Cancel to stop."
                if (msg != surveyMessage) { surveyMessage = msg; surveyText.text = msg }
            }
        }
    }

    private fun outcomeText(o: GateSurveyor.Outcome) = when (o) {
        GateSurveyor.Outcome.ACCEPTED -> "used"
        GateSurveyor.Outcome.DUPLICATE -> "repeated"
        GateSurveyor.Outcome.NOT_GPS -> "not from GPS (Wi-Fi/cell)"
        GateSurveyor.Outcome.NO_ACCURACY -> "had no accuracy"
        GateSurveyor.Outcome.TOO_INACCURATE -> "worse than ±15 m"
        GateSurveyor.Outcome.MOVING -> "taken while moving"
    }

    /** Stores a finished survey: re-surveys [surveyTarget] or adds a new gate in course order. */
    fun finishSurvey(point: GeoPoint, survey: GateSurvey) {
        surveyor = null
        if (!BuckHill.contains(point)) { surveyMessage = "You are outside the Buck Hill map: survey not added."; refresh(); return }
        val e = proj.toLocal(point)
        val withAlt = point.copy(altM = elevationAt(e)) // height from the lidar, not GPS altitude
        if (surveyTarget in course.gates.indices) {
            course = course.surveyedGate(surveyTarget, withAlt, survey); selected = surveyTarget
            dirty = true; updateLocal()
        } else addGateAt(e, GateSource.SURVEYED, survey)
        val g = course.gates[selected.coerceAtLeast(0)]
        surveyMessage = "Gate ${selected + 1}: ${g.describe()} (${survey.samples} fixes, scatter ${String.format(Locale.US, "%.1f", survey.spreadM)} m)." +
            if (!survey.verified) " Too uncertain to count as verified: survey again in a clearer spot or later." else ""
        Log.i(LocationHub.TAG, "survey done gate=${selected + 1} " + survey.describe())
        refresh()
    }

    /** Toggle the selected gate between a real gate (map estimate) and a plan. */
    fun toggleSelectedKind() {
        val g = course.gates.getOrNull(selected) ?: return
        course = course.withSource(selected, if (g.physical) GateSource.PLANNED else GateSource.MAP_ESTIMATE); dirty = true; refresh()
    }

    fun deleteSelected() {
        if (selected !in course.gates.indices) return
        course = course.withoutGate(selected); selected = -1; dirty = true; updateLocal(); refresh()
    }

    fun select(i: Int) { selected = if (i in course.gates.indices) i else -1; refresh() }

    fun newCourse() = confirmDiscard {
        course = GeoCourse("New course", emptyList(), hill = BuckHill.NAME)
        start = null; finish = null; route = emptyList(); routeNote = null; warnings = emptyList()
        savedFile = null; selected = -1; dirty = false; updateLocal(); mode = Mode.PICK_START; refresh()
    }

    // ------------------------------------------------------------------ UI

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        val ctx = this
        glView = CourseGLView(this)
        glView.attachOnDemand { t: Double -> frame(t) }
        overlayView = MapOverlay(this)
        baseMap = TrailBaseMap(this) { screenMath() }.apply { id = R.id.mapBase2D; visibility = View.GONE; contentDescription = "2D trail map of Buck Hill" }
        lockOverlay = Style.text(this, getString(R.string.view_moving_lock), 24f, Style.YELLOW, Style.CONDENSED).apply {
            gravity = Gravity.CENTER; setBackgroundColor(Color.BLACK); visibility = View.GONE
        }
        fun glass(tv: TextView, alpha: Int = 205) = tv.apply {
            val p = Style.dp(ctx, 10); setPadding(p, p / 2, p, p / 2)
            background = Style.rounded(Color.argb(alpha, 10, 19, 34), 14f, ctx, Style.alpha(Style.STROKE, 200))
        }
        hintText = glass(Style.text(this, "", 13f, Style.TEXT, Style.MEDIUM)).apply { maxWidth = Style.dp(ctx, 420) }
        // GPS: one short line next to the compass; details on tap. Never over the trail names (labels avoid it).
        gpsText = glass(Style.text(this, "", 12.5f, Style.DIM, Style.MEDIUM), 190).apply {
            id = R.id.mapGpsChip; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = Style.dp(ctx, 250)
            setOnClickListener { showGpsDetails() }
        }
        dataText = glass(Style.text(this, "", 10.5f, Style.DIM), 150).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = Style.dp(ctx, 250); setOnClickListener { showSources() }
        }
        fun chip(label: String, onClick: () -> Unit) = glass(Style.text(ctx, label, 14f, Style.TEXT, Style.MEDIUM)).apply {
            isClickable = true; gravity = Gravity.CENTER; minHeight = Style.dp(ctx, 40); setOnClickListener { onClick() }
        }
        view2DChip = chip("") { animated { set2D(!view2D); resetCamera() } }.apply { id = R.id.btnMap2D; contentDescription = "Switch between the 2D top-down map and 3D" }
        panelChip = chip(if (explore) "☰  Runs" else "Panel") { setPanelOpen(!panelOpen) }.apply { id = R.id.btnMapPanel }
        val layersChip = chip("Layers") { layersCard.visibility = if (layersCard.visibility == View.VISIBLE) View.GONE else View.VISIBLE; refreshLayerChips(); updateOfflineStatus(); overlayView.invalidate() }
            .apply { id = R.id.btnMapLayers }
        fullScreenBtn = Style.iconButton(ctx, R.drawable.ic_fullscreen, "Full-screen map", 44) { setFullScreenMap(!fullScreenMap) }.apply { id = R.id.btnMapFullscreen }
        toolRow = Style.hbox(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            val items = ArrayList<View>()
            items += panelChip
            if (!explore) { items += chip("Fall line") { fallLineView() }; items += chip("Course") { courseView() } }
            items += view2DChip; items += layersChip; items += fullScreenBtn
            items.forEachIndexed { i, c -> addView(c, LinearLayout.LayoutParams(if (c === fullScreenBtn) Style.dp(ctx, 44) else -2, if (c === fullScreenBtn) Style.dp(ctx, 44) else -2).apply { if (i > 0) marginStart = Style.dp(ctx, 6) }) }
        }
        layersCard = Style.vbox(this).apply {
            id = R.id.mapLayersCard; visibility = View.GONE; isClickable = true
            val p = Style.dp(ctx, 10); setPadding(p, p, p, p)
            background = Style.rounded(Color.argb(240, 10, 19, 34), 16f, ctx, Style.alpha(Style.STROKE, 220))
            addView(Style.caption(ctx, "Map layers"))
            addView(layerGrid(withIds = true), lp(6))
            addView(Style.caption(ctx, "Offline map data"), lp(10))
            offlineText = Style.text(ctx, "", 12f, Style.TEXT).apply { id = R.id.mapOfflineStatus; setLineSpacing(Style.dp(ctx, 2).toFloat(), 1f) }
            addView(offlineText, lp(4))
            addView(Style.button(ctx, "Check for updates", null, Style.Kind.QUIET, 40) { checkForUpdates() }
                .apply { id = R.id.btnMapCheckUpdates; textSize = 13f }, lp(6))
        }
        // Zoom, rotate, reset: round buttons on the right (the same as pinch and twist).
        val controls = Style.vbox(this).apply {
            fun gap() = LinearLayout.LayoutParams(Style.dp(ctx, 44), Style.dp(ctx, 44)).apply { topMargin = Style.dp(ctx, 6) }
            addView(Style.iconButton(ctx, R.drawable.ic_zoom_in, "Zoom in", 44) { animated { zoomBy(0.75) } }.apply { id = R.id.btnMapZoomIn })
            addView(Style.iconButton(ctx, R.drawable.ic_zoom_out, "Zoom out", 44) { animated { zoomBy(1.33) } }.apply { id = R.id.btnMapZoomOut }, gap())
            addView(Style.iconButton(ctx, R.drawable.ic_rotate_left, "Rotate left", 44) { animated { rotateBy(-20.0) } }.apply { id = R.id.btnMapRotateLeft }, gap())
            addView(Style.iconButton(ctx, R.drawable.ic_rotate_right, "Rotate right", 44) { animated { rotateBy(20.0) } }.apply { id = R.id.btnMapRotateRight }, gap())
            addView(Style.iconButton(ctx, R.drawable.ic_recenter, "Reset view: whole mountain", 44) { animated { backToFullMap() } }.apply { id = R.id.btnMapReset }, gap())
        }
        val scene = FrameLayout(this).apply {
            addView(glView, FrameLayout.LayoutParams(-1, -1))
            addView(baseMap, FrameLayout.LayoutParams(-1, -1))
            addView(overlayView, FrameLayout.LayoutParams(-1, -1))
            addView(toolRow, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, Style.dp(ctx, 8), Style.dp(ctx, 8), 0) })
            addView(gpsText, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(Style.dp(ctx, 72), Style.dp(ctx, 14), Style.dp(ctx, 10), 0) })
            addView(hintText, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { setMargins(Style.dp(ctx, 10), 0, Style.dp(ctx, 10), Style.dp(ctx, 36)) })
            addView(dataText, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, Style.dp(ctx, 6), Style.dp(ctx, 6)) })
            addView(controls, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.BOTTOM).apply { setMargins(0, 0, Style.dp(ctx, 8), Style.dp(ctx, 36)) })
            // Scrolls when the layers and offline-data card is taller than a landscape screen.
            addView(android.widget.ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(layersCard) },
                FrameLayout.LayoutParams(Style.dp(ctx, 270), -2, Gravity.TOP or Gravity.END).apply { setMargins(0, Style.dp(ctx, 58), Style.dp(ctx, 60), Style.dp(ctx, 8)) })
            addView(buildRunCard(), FrameLayout.LayoutParams(Style.dp(ctx, 280), -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(Style.dp(ctx, 10), 0, 0, Style.dp(ctx, 10)) })
            if (explore) addView(buildSpotCard(), FrameLayout.LayoutParams(Style.dp(ctx, 280), -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(Style.dp(ctx, 10), 0, 0, Style.dp(ctx, 10)) })
            addView(lockOverlay, FrameLayout.LayoutParams(-1, -1))
        }
        sceneFrame = scene

        fun small(label: String, kind: Style.Kind = Style.Kind.SECONDARY, onClick: () -> Unit) =
            Style.button(this, label, null, kind, 48) { onClick() }.apply { textSize = 15f; setPadding(Style.dp(ctx, 6), 0, Style.dp(ctx, 6), 0) }
        fun pair(a: View, b: View) = Style.hbox(this).apply {
            addView(a, LinearLayout.LayoutParams(0, -2, 1f)); addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 6) })
        }
        fun toggle(label: String, onClick: () -> Unit) = Style.text(ctx, label, 14f, Style.TEXT, Style.MEDIUM).apply {
            gravity = Gravity.CENTER; val p = Style.dp(ctx, 8); setPadding(p, p, p, p); isClickable = true; setOnClickListener { onClick() }
        }
        fun stepper(minus: () -> Unit, value: TextView, plus: () -> Unit) = Style.hbox(this).apply {
            addView(small("−") { minus() }.apply { textSize = 22f }, LinearLayout.LayoutParams(Style.dp(ctx, 52), -2))
            addView(value.apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(small("+") { plus() }.apply { textSize = 22f }, LinearLayout.LayoutParams(Style.dp(ctx, 52), -2))
        }

        nameText = Style.text(this, "", 22f, Style.TEXT, Style.CONDENSED).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setOnClickListener { renameDialog(false) } }
        btnStart = Style.button(this, "Set start", null, Style.Kind.SECONDARY, 50) { setMode(if (mode == Mode.PICK_START) Mode.VIEW else Mode.PICK_START) }.apply { id = R.id.btnMapStart }
        btnFinish = Style.button(this, "Set finish", null, Style.Kind.SECONDARY, 50) { setMode(if (mode == Mode.PICK_FINISH) Mode.VIEW else Mode.PICK_FINISH) }.apply { id = R.id.btnMapFinish }
        directionText = Style.text(this, "", 13f, Style.DIM)
        modeCount = toggle("Gate count") { bySpacing = false; refresh() }
        modeSpacing = toggle("Spacing") { bySpacing = true; refresh() }
        countLabel = Style.caption(ctx, "Gates")
        countValue = Style.text(this, "", 20f, Style.TEXT, Style.CONDENSED)
        countNote = Style.text(this, "", 12f, Style.DIM).apply { gravity = Gravity.CENTER }
        widthValue = Style.text(this, "", 20f, Style.TEXT, Style.CONDENSED)
        gateWidthValue = Style.text(this, "", 20f, Style.TEXT, Style.CONDENSED)
        lengthValue = Style.text(this, "", 20f, Style.TEXT, Style.CONDENSED)
        checkText = Style.text(this, "", 13f, Style.DIM).apply { id = R.id.terrainCheckText }
        colorChip = toggle("") { settings = settings.copy(firstBlue = !settings.firstBlue); regenerateIfBuilt() }
        sideChip = toggle("") { settings = settings.copy(firstRight = !settings.firstRight); regenerateIfBuilt() }
        followChip = toggle("") { followRuns = !followRuns; val rebuild = course.gates.isNotEmpty(); recomputeRoute { if (rebuild) generate() }; refresh() }
        btnGenerate = Style.button(this, "Generate course", null, Style.Kind.PRIMARY, 56) { generate() }.apply { id = R.id.btnMapGenerate }
        statsText = Style.text(this, "", 14f, Style.TEXT).apply { setLineSpacing(Style.dp(ctx, 2).toFloat(), 1f) }
        warnText = Style.text(this, "", 13f, Style.YELLOW)
        gateList = Style.vbox(this)
        btnAddGate = small("Add gate") { setMode(if (mode == Mode.ADD_GATE) Mode.VIEW else Mode.ADD_GATE) }
        btnDelete = small("Delete gate", Style.Kind.QUIET) { deleteSelected() }
        runsText = Style.text(this, "", 13f, Style.DIM)
        surveyText = Style.text(this, "", 13f, Style.TEXT)
        btnSurvey = small("Survey gate where I stand") { if (surveyor != null) cancelSurvey() else startSurvey(-1) }.apply { id = R.id.btnSurveyGate }
        btnResurvey = small("Re-survey gate", Style.Kind.QUIET) { if (selected >= 0) startSurvey(selected) }
        btnGateKind = small("Real gate / plan", Style.Kind.QUIET) { toggleSelectedKind() }.apply { id = R.id.btnGateKind }
        tapKindChip = toggle("") { tapAddsPhysical = !tapAddsPhysical; refresh() }

        // Sliders: the same settings as the steppers (which stay for the tests and keyboard use).
        sliderSpacing = LabeledSlider(this, "Gate spacing", CourseGenerator.MIN_SPACING_M, CourseGenerator.MAX_SPACING_M, 1.0,
            { String.format(Locale.US, "%.0f m", it) }) { setSpacing(it) }.apply { view.id = R.id.sliderSpacing }
        sliderCount = LabeledSlider(this, "Number of gates", CourseGenerator.MIN_GATES.toDouble(), GeoCourse.MAX_GATES.toDouble(), 1.0,
            { "${it.toInt()}" }) { setGateCount(it.toInt()) }
        sliderGateWidth = LabeledSlider(this, "Gate width (between poles)", 2.0, 8.0, 0.5,
            { String.format(Locale.US, "%.1f m", it) }) { setGateWidth(it) }.apply { view.id = R.id.sliderGateWidth }
        sliderLength = LabeledSlider(this, "Course length", MIN_LENGTH_M, MAX_SLIDER_LENGTH_M, LENGTH_STEP_M,
            { String.format(Locale.US, "%.0f m", it) }) { setLength(it) }.apply { view.id = R.id.sliderLength }
        sliderCourseWidth = LabeledSlider(this, "Course width (gate offset)", 0.0, 30.0, 1.0,
            { String.format(Locale.US, "%.0f m", it) }) { setCourseWidth(it) }.apply { view.id = R.id.sliderCourseWidth }
        fun group(title: String, vararg views: View) = Style.card(ctx, 14).apply {
            addView(Style.text(ctx, title, 17f, Style.TEXT, Style.CONDENSED))
            views.forEach { addView(it, lp(10)) }
        }
        val advanced = Expandable(ctx, "Advanced Options", "Course width · gate colour and side · runs · real gates · map data", headerId = R.id.mapAdvanced)
        advanced.body.apply {
            addView(sliderCourseWidth.view, lp(2))
            addView(pair(colorChip, sideChip), lp(10))
            addView(followChip, lp(8))
            addView(tapKindChip, lp(8))
            addView(Style.caption(ctx, "Real gates on the slope"), lp(16))
            addView(Style.text(ctx, getString(R.string.survey_explain, GateSurveyor.MIN_SAMPLES), 13f, Style.DIM), lp(4))
            addView(btnSurvey, lp(8))
            addView(pair(btnResurvey, btnGateKind), lp(6))
            addView(surveyText, lp(6))
            addView(Style.caption(ctx, "Map data"), lp(16))
            addView(runsText, lp(4))
            addView(pair(small("Download runs", Style.Kind.QUIET) { downloadSkiMap() }.apply { id = R.id.btnMapDownload }, small("Sources", Style.Kind.QUIET) { showSources() }), lp(8))
            addView(Style.caption(ctx, "Other views"), lp(16))
            addView(small("Camera preview (approximate)", Style.Kind.QUIET) { openCameraPreview() }, lp(6))
            addView(small("Open in Gate Editor", Style.Kind.QUIET) { openInEditor() }, lp(6))
        }

        val panel = Style.vbox(this).apply {
            val p = Style.dp(ctx, 14); setPadding(p, p, p, p)
            addView(Style.caption(ctx, "${BuckHill.NAME} · ${BuckHill.PLACE}", Style.ACCENT))
            addView(nameText, lp(4))
            addView(group("Start and finish",
                pair(btnStart, btnFinish), directionText,
                pair(small("Swap direction ⇅", Style.Kind.QUIET) { swapDirection() },
                    small("Use a run…", Style.Kind.QUIET) { runPicker() }.apply { id = R.id.btnUseRun })), lp(14))
            addView(Expandable(ctx, "Trail map", "Find a run · names · lifts · contours · shading · legend").apply {
                body.addView(trailSearch(), lp(2))
                body.addView(Style.caption(ctx, "Map layers"), lp(14))
                body.addView(layerGrid(withIds = false), lp(6))
            }.view, lp(12))
            addView(group("Course",
                Style.caption(ctx, "Difficulty preset"),
                Style.hbox(ctx).apply {
                    background = Style.rounded(Style.SURFACE2, 14f, ctx)
                    val p3 = Style.dp(ctx, 3); setPadding(p3, p3, p3, p3)
                    id = R.id.btnDifficulty
                    (CourseGenerator.Difficulty.values().toList<CourseGenerator.Difficulty?>() + null).forEach { d ->
                        val chip = toggle(when (d) { null -> "Custom"; CourseGenerator.Difficulty.GIANT_SLALOM -> "GS"; else -> d.label }) { applyDifficulty(d) }
                            .apply {
                                textSize = 13.5f; maxLines = 1; setPadding(Style.dp(ctx, 1), Style.dp(ctx, 9), Style.dp(ctx, 1), Style.dp(ctx, 9))
                                setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                            }
                        diffChips[d] = chip
                        addView(chip, LinearLayout.LayoutParams(0, -2, 1f))
                    }
                },
                Style.hbox(ctx).apply {
                    background = Style.rounded(Style.SURFACE2, 14f, ctx)
                    val p3 = Style.dp(ctx, 3); setPadding(p3, p3, p3, p3)
                    addView(modeCount, LinearLayout.LayoutParams(0, -2, 1f)); addView(modeSpacing, LinearLayout.LayoutParams(0, -2, 1f))
                },
                sliderSpacing.view, sliderCount.view, sliderGateWidth.view, sliderLength.view,
                btnGenerate), lp(12))
            addView(advanced.view, lp(12))
            addView(group("Course summary",
                statsText, checkText, warnText,
                pair(btnAddGate, btnDelete),
                Style.text(ctx, "✓ verified on site · ≈ surveyed, low accuracy · ~ estimated on map · ○ planned", 12.5f, Style.DIM),
                gateList).apply { id = R.id.courseSummaryCard }, lp(12))
            addView(group("Saved courses and preview",
                pair(small("Saved courses") { savedDialog() }, small("New") { newCourse() }),
                small("AR preview for the glasses") { openArPreview() }), lp(12))
            addView(Style.text(ctx, getString(R.string.map_disclaimer), 12.5f, Style.YELLOW), lp(12))
        }
        saveBar = Style.vbox(this).apply {
            val p = Style.dp(ctx, 10); setPadding(Style.dp(ctx, 14), p, Style.dp(ctx, 14), p)
            background = Style.gradient(Style.SURFACE, Style.SURFACE2, 0f, ctx)
            addView(Style.button(ctx, "Save Course", null, Style.Kind.PRIMARY, 54) { openPreview() }.apply { id = R.id.btnMapSave })
        }
        previewText = Style.text(this, "", 14f, Style.TEXT).apply { setLineSpacing(Style.dp(ctx, 2).toFloat(), 1f) }
        previewTable = Style.text(this, "", 12f, Style.TEXT, android.graphics.Typeface.MONOSPACE).apply { id = R.id.previewTable; setLineSpacing(Style.dp(ctx, 3).toFloat(), 1f) }
        orbitChip = toggle("") { orbit = !orbit; refresh() }
        inspectText = Style.text(this, "", 13f, Style.TEXT).apply { id = R.id.inspectText }
        previewPanel = Style.vbox(this).apply {
            val p = Style.dp(ctx, 14); setPadding(p, p, p, p)
            addView(Style.caption(ctx, "Course preview · not saved yet", Style.YELLOW))
            addView(Style.text(ctx, "", 22f, Style.TEXT, Style.CONDENSED).also { previewTitle = it }, lp(4))
            addView(Style.card(ctx, 10).apply { addView(previewText) }, lp(8))
            addView(orbitChip, lp(8))
            addView(Style.caption(ctx, "Inspect in 3D"), lp(12))
            addView(Style.text(ctx, getString(R.string.inspect_explain), 12f, Style.DIM), lp(4))
            addView(pair(small("Overview") { inspectView(CourseInspection.View.OVERVIEW) }, small("Side view") { inspectView(CourseInspection.View.SIDE) }), lp(6))
            addView(pair(small("From start") { inspectView(CourseInspection.View.FROM_START) }, small("From finish") { inspectView(CourseInspection.View.FROM_FINISH) }), lp(6))
            addView(pair(small("◀ Gate") { stepInspectGate(-1) }.apply { id = R.id.btnInspectPrev }, small("Gate ▶") { stepInspectGate(1) }.apply { id = R.id.btnInspectNext }), lp(6))
            addView(inspectText, lp(6))
            addView(Style.caption(ctx, "Gates · lat, lon · elevation · from previous · height change"), lp(12))
            addView(previewTable, lp(4))
            addView(Style.button(ctx, "Save course", null, Style.Kind.PRIMARY, 56) { closePreview(); save() }.apply { id = R.id.btnConfirmSave }, lp(12))
            addView(small("Back to editing") { closePreview() }, lp(6))
            addView(Style.text(ctx, getString(R.string.map_disclaimer), 12f, Style.YELLOW), lp(12))
        }
        val chosen = if (explore) explorePanel() else panel
        editPanel = chosen
        panelScroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(chosen) }
        if (explore) saveBar.visibility = View.GONE
        panelColumn = Style.vbox(ctx).apply {
            background = Style.gradient(Style.blend(Style.BG, Style.SURFACE, 0.6f), Style.BG, 0f, ctx)
            addView(panelScroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(saveBar, LinearLayout.LayoutParams(-1, -2))
        }
        sceneRow = LinearLayout(this).apply {
            addView(scene); addView(panelColumn)
        }
        setSectionContent(sceneRow)
        // The 3D Mountain opens on the whole map; the run browser opens beside it on demand.
        // The Course Creator keeps its tools open (they can be folded away).
        panelOpen = !explore
        applyLayout()
    }

    // ------------------------------------------------------------------ layout: map size, panel, full screen

    private val portrait get() = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT

    /**
     * Gives the map the screen: in landscape the panel sits on the right (fixed width), in
     * portrait below the map (about 42 % of the height); folded away or in full screen the map
     * fills everything.
     */
    private fun applyLayout() {
        if (!::sceneRow.isInitialized) return
        val show = panelOpen && !fullScreenMap
        sceneRow.orientation = if (portrait) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        sceneFrame.layoutParams = if (portrait) LinearLayout.LayoutParams(-1, 0, 0.58f) else LinearLayout.LayoutParams(0, -1, 1f)
        if (!show) sceneFrame.layoutParams = LinearLayout.LayoutParams(-1, -1)
        panelColumn.layoutParams = if (portrait) LinearLayout.LayoutParams(-1, 0, 0.42f) else LinearLayout.LayoutParams(Style.dp(this, if (explore) 310 else 320), -1)
        panelColumn.visibility = if (show) View.VISIBLE else View.GONE
        setChromeVisible(!fullScreenMap)
        // Narrow map (portrait, or the creator's panel open): the top chips need the whole top row,
        // so the GPS chip moves to a second row and the hint clears the scale bar.
        val sceneDp = resources.configuration.screenWidthDp - (if (show && !portrait) (if (explore) 310 else 320) else 0)
        val narrow = sceneDp < 760
        (gpsText.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            lp.topMargin = Style.dp(this, if (narrow) 66 else 14); gpsText.layoutParams = lp
        }
        (hintText.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            lp.bottomMargin = Style.dp(this, if (portrait) 64 else 36); hintText.layoutParams = lp
        }
        panelChip.text = when { explore && show -> "✕  Runs"; explore -> "☰  Runs"; show -> "Hide panel ›"; else -> "‹ Panel" }
        panelChip.visibility = if (fullScreenMap) View.GONE else View.VISIBLE
        fullScreenBtn.setImageResource(if (fullScreenMap) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen)
        fullScreenBtn.contentDescription = if (fullScreenMap) "Exit full screen" else "Full-screen map"
        sceneRow.requestLayout()
        refreshCards()
    }

    fun setPanelOpen(open: Boolean) { panelOpen = open; if (open && fullScreenMap) fullScreenMap = false; applyLayout(); refresh() }

    fun setFullScreenMap(on: Boolean) { fullScreenMap = on; applyLayout(); refresh() }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        applyLayout()
    }

    /** Back closes the map's own layers first: full screen, the layers card, the selected run; then leaves. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            fullScreenMap -> setFullScreenMap(false)
            ::layersCard.isInitialized && layersCard.visibility == View.VISIBLE -> { layersCard.visibility = View.GONE; overlayView.invalidate() }
            selectedTrail != null -> backToFullMap()
            else -> leaveBack()
        }
    }

    /** Shows the floating cards that fit the moment: run card, spot card (3D Mountain, panel closed). */
    private fun refreshCards() {
        val sp = spotCard ?: return
        val show = explore && probe != null && selectedTrail == null && !(panelOpen && !fullScreenMap) && !locked
        sp.visibility = if (show) View.VISIBLE else View.GONE
        if (show) probe?.let { e ->
            val el = elevationAt(e); val sl = terrain.ground?.slopeDegAt(e)
            val near = probeDescription(e).lines().firstOrNull { it.startsWith("On run") || it.startsWith("Nearest run") }
            spotText?.text = listOfNotNull(
                listOfNotNull(el?.let { String.format(Locale.US, "Elevation %.1f m", it) }, sl?.let { String.format(Locale.US, "slope %.0f°", it) }).joinToString(" · ").ifEmpty { null },
                near, "Lidar ground, snow not included").joinToString("\n")
        }
    }

    private fun buildSpotCard(): LinearLayout {
        val ctx = this
        fun btn(label: String, kind: Style.Kind, onClick: () -> Unit) =
            Style.button(ctx, label, null, kind, 44) { onClick() }.apply { textSize = 14f; setPadding(Style.dp(ctx, 4), 0, Style.dp(ctx, 4), 0) }
        val t = Style.text(ctx, "", 13f, Style.TEXT).apply { id = R.id.spotCardText; setLineSpacing(Style.dp(ctx, 2).toFloat(), 1f) }
        spotText = t
        return Style.vbox(ctx).apply {
            id = R.id.spotCard; visibility = View.GONE; isClickable = true
            val p = Style.dp(ctx, 12); setPadding(p, p, p, p)
            background = Style.rounded(Color.argb(238, 10, 19, 34), 16f, ctx, Style.alpha(Style.STROKE, 220))
            addView(Style.hbox(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(Style.caption(ctx, "Selected spot", Style.ACCENT), LinearLayout.LayoutParams(0, -2, 1f))
                addView(Style.text(ctx, "✕", 18f, Style.DIM).apply { val q = Style.dp(ctx, 6); setPadding(q, 0, q, 0); isClickable = true; contentDescription = "Close"; setOnClickListener { setProbe(null) } })
            })
            addView(t, lp(4))
            addView(Style.hbox(ctx).apply {
                addView(btn("Use as start", Style.Kind.PRIMARY) { useProbeAs(true) }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(btn("Use as finish", Style.Kind.SECONDARY) { useProbeAs(false) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 6) })
            }, lp(8))
        }.also { spotCard = it }
    }

    private lateinit var previewTitle: TextView

    /** 3D Mountain side panel: read a spot, hand it to the Course Creator, layers, runs. */
    private fun explorePanel(): View {
        val ctx = this
        fun small(label: String, kind: Style.Kind = Style.Kind.SECONDARY, onClick: () -> Unit) =
            Style.button(this, label, null, kind, 48) { onClick() }.apply { textSize = 15f; setPadding(Style.dp(ctx, 6), 0, Style.dp(ctx, 6), 0) }
        fun chip(onClick: () -> Unit) = Style.text(ctx, "", 14f, Style.TEXT, Style.MEDIUM).apply {
            gravity = Gravity.CENTER; val p = Style.dp(ctx, 8); setPadding(p, p, p, p); isClickable = true; setOnClickListener { onClick() }
            background = Style.rounded(Style.SURFACE2, 12f, ctx, Style.STROKE)
        }
        probeText = Style.text(this, "Tap anywhere on the hill to read its real coordinates, elevation and slope.", 14f, Style.TEXT).apply {
            id = R.id.probeText; setLineSpacing(Style.dp(ctx, 2).toFloat(), 1f)
        }
        elevCard = Style.text(this, "--", 24f, Style.FAINT, Style.CONDENSED).apply { id = R.id.mountainElevation; setPadding(0, Style.dp(ctx, 6), 0, 0) }
        slopeCard = Style.text(this, "--", 24f, Style.FAINT, Style.CONDENSED).apply { id = R.id.mountainSlope; setPadding(0, Style.dp(ctx, 6), 0, 0) }
        return Style.vbox(this).apply {
            val p = Style.dp(ctx, 14); setPadding(p, p, p, p)
            addView(Style.caption(ctx, "${BuckHill.NAME} · ${BuckHill.PLACE}", Style.ACCENT))
            addView(Style.text(ctx, "Runs", 26f, Style.TEXT, Style.CONDENSED), lp(4))
            addView(Style.text(ctx, "Search or tap a run: the map zooms to it and highlights its whole line.", 13f, Style.DIM), lp(4))
            addView(trailSearch(), lp(8))
            addView(Style.hbox(ctx).apply {
                addView(Style.card(ctx, 12).apply { addView(Style.caption(ctx, "Elevation")); addView(elevCard) }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(Style.card(ctx, 12).apply { addView(Style.caption(ctx, "Slope")); addView(slopeCard) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 8) })
            }, lp(14))
            addView(Style.caption(ctx, "Selected spot"), lp(14))
            addView(Style.card(ctx, 12).apply { addView(probeText) }, lp(6))
            addView(Style.hbox(ctx).apply {
                addView(small("Use as start", Style.Kind.PRIMARY) { useProbeAs(true) }.apply { id = R.id.btnUseAsStart }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(small("Use as finish") { useProbeAs(false) }.apply { id = R.id.btnUseAsFinish }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 6) })
            }, lp(6))
            addView(Style.text(ctx, "Opens the Course Creator with this spot set.", 12f, Style.DIM), lp(4))

            addView(Style.caption(ctx, "Map data"), lp(14))
            (runsText.parent as? android.view.ViewGroup)?.removeView(runsText) // shared with the (unused) creator panel
            addView(runsText, lp(4))
            addView(Style.hbox(ctx).apply {
                addView(small("Download runs", Style.Kind.QUIET) { downloadSkiMap() }.apply { id = R.id.btnMapDownload }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(small("Sources", Style.Kind.QUIET) { showSources() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 6) })
            }, lp(6))
            addView(Style.text(ctx, getString(R.string.map_disclaimer), 12f, Style.YELLOW), lp(12))
        }
    }

    // ---- trail map: layers, run list, selected run

    private fun layerChip(id: Int, state: () -> Pair<String, Boolean>, onClick: () -> Unit) =
        Style.text(this, "", 14f, Style.TEXT, Style.MEDIUM).apply {
            if (id != 0) this.id = id; gravity = Gravity.CENTER; maxLines = 1
            val p = Style.dp(this@HillMapActivity, 8); setPadding(p, Style.dp(this@HillMapActivity, 11), p, Style.dp(this@HillMapActivity, 11))
            isClickable = true; setOnClickListener { onClick(); refresh() }
        }.also { layerChips += it to state }

    /** Toggle chips, two per row, big enough to hit on the Beam Pro. */
    private fun layerGrid(withIds: Boolean): View {
        val ctx = this
        fun i(id: Int) = if (withIds) id else 0
        val chips = listOf(
            layerChip(i(R.id.toggleTrails), { "Runs & lifts" to showSkiMap }) { toggleSkiMap() },
            layerChip(i(R.id.toggleNames), { "Trail names" to showNames }) { showNames = !showNames },
            layerChip(i(R.id.toggleLifts), { "Lifts" to showLifts }) { showLifts = !showLifts },
            layerChip(i(R.id.toggleContours), { "Contours" to showContours }) { toggleContours() },
            layerChip(i(R.id.toggleShading), { "Hill shading" to shading }) { shading = !shading },
            layerChip(i(R.id.toggleLegend), { "Legend" to showLegend }) { showLegend = !showLegend },
        )
        return Style.vbox(ctx).apply {
            chips.chunked(2).forEachIndexed { i, row ->
                addView(Style.hbox(ctx).apply {
                    row.forEachIndexed { j, c -> addView(c, LinearLayout.LayoutParams(0, -2, 1f).apply { if (j > 0) marginStart = Style.dp(ctx, 6) }) }
                }, LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = Style.dp(ctx, 6) })
            }
            addView(Style.text(ctx, "Contours every 5 m (bold every 25 m) from the lidar ground, snow not included. Shading off shows flat snow.", 12f, Style.DIM), lp(6))
        }
    }

    private fun refreshLayerChips() {
        for ((v, st) in layerChips) {
            val (label, on) = st()
            v.text = (if (on) "✓ " else "") + label
            v.setTextColor(if (on) Color.WHITE else Style.DIM)
            v.background = if (on) Style.rounded(Style.alpha(Style.BLUE, 110), 12f, this, Style.BLUE) else Style.rounded(Style.SURFACE2, 12f, this, Style.STROKE)
            v.contentDescription = "$label: " + if (on) "shown" else "hidden"
        }
        if (::view2DChip.isInitialized) view2DChip.text = if (view2D) "3D" else "2D"
        if (::view2DChip.isInitialized) view2DChip.contentDescription = if (view2D) "Switch to the 3D view" else "Switch to the 2D top-down map"
    }

    /** Search box plus the list of runs (official names first; unmapped runs listed but disabled). */
    private fun trailSearch(): View {
        val ctx = this
        val box = Style.vbox(ctx).apply { id = R.id.trailList }
        trailListBox = box
        val search = EditText(ctx).apply {
            id = R.id.trailSearch
            hint = "Search runs"; setSingleLine(); textSize = 15f
            setTextColor(Style.TEXT); setHintTextColor(Style.FAINT)
            val p = Style.dp(ctx, 12); setPadding(p, Style.dp(ctx, 10), p, Style.dp(ctx, 10))
            background = Style.rounded(Style.SURFACE2, 12f, ctx, Style.STROKE)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) { trailFilter = e?.toString().orEmpty(); fillTrailList() }
            })
        }
        fillTrailList()
        return Style.vbox(ctx).apply { addView(search); addView(box, lp(6)) }
    }

    /** One row per run in the list: drawn runs from the map, plus official runs whose line isn't mapped. */
    private class TrailRow(val title: String, val rating: BuckHillTrails.Rating, val detail: String, val drawn: DrawnTrail?, val order: Int)

    private fun trailRows(): List<TrailRow> {
        val rows = ArrayList<TrailRow>()
        for (t in trails) {
            val n = t.trail?.number2526
            val detail = buildString {
                n?.let { append("No. $it · ") }
                append(t.rating.label)
                append(String.format(Locale.US, " · ≈%.0f m", t.lengthM))
                if (t.trail == null) append(" · OpenStreetMap only")
                else if (t.trail.status == BuckHillTrails.Status.NOT_ON_CURRENT_MAP) append(" · not on the 2025–26 map")
            }
            rows += TrailRow(t.label, t.rating, detail, t, n ?: if (t.name != null) 100 else 200)
        }
        for (park in BuckHillTrails.PARKS_2526.filter { pk -> trails.none { it.name == pk } }) {
            rows += TrailRow(park, BuckHillTrails.Rating.PARK, "Terrain park on the 2025–26 map · no separate line mapped: not drawn", null, 300)
        }
        for (c in BuckHillTrails.TRAILS.filter { !it.drawn }) {
            rows += TrailRow(c.name, c.rating, (c.number2526?.let { "No. $it · " } ?: "") + c.rating.label + " · line not mapped: not drawn", null, c.number2526 ?: 150)
        }
        return rows.sortedWith(compareBy({ it.order }, { it.title }))
    }

    private fun fillTrailList() {
        val box = trailListBox ?: return
        box.removeAllViews()
        val q = trailFilter.trim().lowercase(Locale.US)
        val rows = trailRows().filter { q.isEmpty() || it.title.lowercase(Locale.US).contains(q) || it.detail.lowercase(Locale.US).contains(q) }
        if (trails.isEmpty()) { box.addView(Style.text(this, "No run data yet.", 13f, Style.DIM)); return }
        if (rows.isEmpty()) { box.addView(Style.text(this, "No run matches “${trailFilter.trim()}”.", 13f, Style.DIM)); return }
        for (r in rows) {
            val sel = r.drawn != null && r.drawn.key == selectedTrail?.key
            val col = TrailLayer.color(r.rating).let { if (r.rating == BuckHillTrails.Rating.BLACK) Color.WHITE else it }
            val title = android.text.SpannableString("${r.rating.symbol}  ${r.title}").apply {
                setSpan(android.text.style.ForegroundColorSpan(col), 0, r.rating.symbol.length, 0)
            }
            box.addView(Style.vbox(this).apply {
                val p = Style.dp(this@HillMapActivity, 8); setPadding(p, p, p, p)
                addView(Style.text(this@HillMapActivity, "", 15f, if (r.drawn != null) Style.TEXT else Style.FAINT, Style.MEDIUM).apply { text = title })
                addView(Style.text(this@HillMapActivity, r.detail, 12f, if (r.drawn != null) Style.DIM else Style.FAINT))
                if (sel) background = Style.rounded(Style.alpha(Style.BLUE, 70), 10f, this@HillMapActivity, Style.BLUE)
                isClickable = true
                contentDescription = r.title + ", " + r.detail
                setOnClickListener {
                    val d = r.drawn
                    if (d == null) toast("${r.title}: on the official trail map, but its line isn't in OpenStreetMap, so it isn't drawn (no position is guessed).")
                    else animated { selectTrail(d, zoom = true) }
                }
            })
        }
    }

    /** Highlights a run (others dimmed) and shows its card; null goes back to all runs. */
    fun selectTrail(t: DrawnTrail?, zoom: Boolean = false) {
        selectedTrail = t; runCardClosed = false
        if (t != null && !showSkiMap) showSkiMap = true
        if (t != null && zoom) zoomToTrail(t)
        updateRunCard(); fillTrailList(); refreshCards(); refresh()
    }

    fun selectTrailByName(name: String, zoom: Boolean = true): Boolean =
        trails.firstOrNull { it.name.equals(name, ignoreCase = true) }?.also { selectTrail(it, zoom) } != null

    fun zoomToTrail(t: DrawnTrail) {
        // The run card covers the bottom-left of the map in landscape: fit the run into the space beside it.
        val cardRight = if (portrait) 0 else Style.dp(this, 14 + 280 + 16)
        fitPoints(t.lines.flatten(), minDist = 90.0, leftPx = cardRight.toDouble(), pad = 50.0, edgeM = 25.0)
    }

    /** "Full map": clears the highlight and shows the whole ski area again. */
    fun backToFullMap() { selectTrail(null); resetCamera(); refresh() }

    private fun buildRunCard(): LinearLayout {
        val ctx = this
        fun btn(label: String, kind: Style.Kind, id: Int, onClick: () -> Unit) =
            Style.button(ctx, label, null, kind, 44) { onClick() }.apply { this.id = id; textSize = 14f; setPadding(Style.dp(ctx, 4), 0, Style.dp(ctx, 4), 0) }
        runCardTitle = Style.text(ctx, "", 21f, Style.TEXT, Style.CONDENSED).apply { id = R.id.runCardTitle; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        runCardRating = Style.text(ctx, "", 12.5f, Color.WHITE, Style.MEDIUM).apply { val p = Style.dp(ctx, 8); setPadding(p, Style.dp(ctx, 3), p, Style.dp(ctx, 3)) }
        runCardBody = Style.text(ctx, "", 13f, Style.TEXT).apply { id = R.id.runCardBody; setLineSpacing(Style.dp(ctx, 2).toFloat(), 1f) }
        runCardNotes = Style.text(ctx, "", 12f, Style.ACCENT, Style.MEDIUM).apply { id = R.id.runCardDetails; maxLines = 1; setOnClickListener { trailDetails() }
            val p = Style.dp(ctx, 2); setPadding(0, p, 0, p) }
        runCard = Style.vbox(ctx).apply {
            id = R.id.runCard; visibility = View.GONE; isClickable = true
            val p = Style.dp(ctx, 12); setPadding(p, p, p, p)
            background = Style.rounded(Color.argb(238, 10, 19, 34), 16f, ctx, Style.alpha(Style.STROKE, 220))
            addView(Style.hbox(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(runCardRating, LinearLayout.LayoutParams(-2, -2))
                addView(runCardTitle, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 8) })
            })
            addView(runCardBody, lp(6))
            runLocator = RunLocatorView(ctx).apply { id = R.id.runCardLocator; contentDescription = "Where the run is on the mountain" }
            runCardWhere = Style.text(ctx, "", 12.5f, Style.DIM).apply { id = R.id.runCardWhere; setLineSpacing(Style.dp(ctx, 1).toFloat(), 1f) }
            addView(Style.hbox(ctx).apply {
                gravity = Gravity.TOP
                addView(runLocator, LinearLayout.LayoutParams(Style.dp(ctx, 76), Style.dp(ctx, 76)))
                addView(runCardWhere, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 10) })
            }, lp(8))
            addView(runCardNotes, lp(4))
            addView(Style.hbox(ctx).apply {
                addView(btn("Zoom", Style.Kind.SECONDARY, R.id.btnRunZoom) { selectedTrail?.let { animated { zoomToTrail(it) }; refresh() } }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(btn("Full map", Style.Kind.SECONDARY, R.id.btnRunFullMap) { animated { backToFullMap() } }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 6) })
                addView(btn("Build course", Style.Kind.PRIMARY, R.id.btnRunBuild) { selectedTrail?.let { buildOnTrail(it) } }, LinearLayout.LayoutParams(0, -2, 1.25f).apply { marginStart = Style.dp(ctx, 6) })
            }, lp(8))
        }
        return runCard
    }

    /** Facts for the selected run. Length is along the mapped line; the drop only from lidar terrain. */
    fun trailFacts(t: DrawnTrail): String = buildString {
        t.trail?.number2526?.let { append("No. $it on the official 2025–26 trail map\n") }
        append(String.format(Locale.US, "Length ≈ %.0f m along the mapped line (OpenStreetMap)", t.lengthM))
        val g = terrain.ground
        val lidar = terrain.last?.builtIn == true
        when {
            g == null -> append("\nVertical drop: terrain still loading")
            !lidar -> append("\nVertical drop: not shown (the loaded terrain is too coarse to measure it reliably)")
            else -> BuckHillTrails.measure(t.lines) { elevationAt(it) }.let { m ->
                append(m.dropM?.let { String.format(Locale.US, "\nVertical drop ≈ %.0f m (lidar ground along the line, snow not included)", it) }
                    ?: "\nVertical drop: the line is outside the terrain data")
            }
        }
        append("\n").append(t.statusText)
    }

    /**
     * Where the run is: top and bottom ground elevation (lidar, NAVD88, no snow), the side of the
     * ski area, and the lift whose loading point (lower end of its line, from the lidar) is
     * nearest the run's foot. Only what the data supports; nothing is shown while terrain loads.
     */
    fun trailWhere(t: DrawnTrail): String = buildString {
        val g = terrain.ground
        val all = trails.flatMap { it.lines.flatten() }
        val (c, _) = t.bounds()
        if (all.isNotEmpty()) append(com.skigatehud.core.geo.TrailMapBase.sideOfHill(c, com.skigatehud.core.geo.TrailMapBase.centroid(all)).replaceFirstChar { it.uppercase() })
        if (g == null || terrain.last?.builtIn != true) return@buildString
        val m = BuckHillTrails.measure(t.lines) { elevationAt(it) }
        if (m.topM != null && m.bottomM != null) append(String.format(Locale.US, "\nTop %.0f m · bottom %.0f m above sea level (lidar ground)", m.topM, m.bottomM))
        val foot = com.skigatehud.core.geo.TrailMapBase.lowestPoint(t.lines) { elevationAt(it) } ?: return@buildString
        val byKey = lifts.associateBy { it.key }
        liftEnds.entries.minByOrNull { (_, e) -> hypot(e.bottom.east - foot.east, e.bottom.north - foot.north) }?.let { (k, e) ->
            val dist = hypot(e.bottom.east - foot.east, e.bottom.north - foot.north)
            byKey[k]?.let { l -> append(String.format(Locale.US, "\nNearest lift loading: %s (≈%.0f m from the run's foot)", l.name, dist)) }
        }
    }

    /** Short card text; [trailFacts] has the full wording (details dialog). */
    fun trailSummary(t: DrawnTrail): String = buildString {
        append(String.format(Locale.US, "Length ≈ %.0f m", t.lengthM))
        val g = terrain.ground
        val drop = if (g != null && terrain.last?.builtIn == true) BuckHillTrails.measure(t.lines) { elevationAt(it) }.dropM else null
        append(drop?.let { String.format(Locale.US, " · drop ≈ %.0f m", it) } ?: if (g == null) " · drop: terrain loading" else " · drop: not measured")
        append("\n")
        append(when {
            t.trail == null -> "OpenStreetMap only: not checked against the official map"
            t.trail.status == BuckHillTrails.Status.VERIFIED -> "✓ No. ${t.trail.number2526} on the official 2025–26 map"
            t.trail.status == BuckHillTrails.Status.NOT_ON_CURRENT_MAP -> "⚠ Not on the 2025–26 map (on the 2022 map)"
            t.trail.status == BuckHillTrails.Status.UNNAMED -> "Unnamed in OpenStreetMap: no name guessed"
            else -> t.statusText
        })
        append("\nLine: OpenStreetMap (approximate)" + if (drop != null) " · drop: lidar, no snow" else "")
    }

    private fun updateRunCard() {
        if (!::runCard.isInitialized) return
        val t = selectedTrail
        runCard.visibility = if (t != null && !locked && !runCardClosed) View.VISIBLE else View.GONE
        if (t == null) return
        runCardTitle.text = t.label
        runCardRating.text = "${t.rating.symbol} ${t.rating.label}"
        runCardRating.background = Style.rounded(TrailLayer.color(t.rating), 10f, this, if (t.rating == BuckHillTrails.Rating.BLACK) Color.WHITE else null)
        runCardRating.setTextColor(if (t.rating == BuckHillTrails.Rating.PARK) Color.rgb(30, 20, 5) else Color.WHITE)
        runCardBody.text = trailSummary(t)
        runCardWhere.text = trailWhere(t)
        runLocator.set(trails.flatMap { it.lines }, t.lines, TrailLayer.color(t.rating), baseMap.data?.baseArea)
        runCardNotes.text = "Sources, disagreements and details ›"
    }

    private fun trailDetails() {
        val t = selectedTrail ?: return
        val body = Style.text(this, trailFacts(t) + (t.trail?.notes?.let { "\n\nSources and disagreements:\n$it" } ?: "") +
            "\n\nLines are map positions: not precise enough to navigate or avoid obstacles.", 14f, Style.TEXT).apply {
            val p = Style.dp(this@HillMapActivity, 18); setPadding(p, p, p, p)
        }
        AlertDialog.Builder(this).setTitle(t.label).setView(ScrollView(this).apply { addView(body) }).setPositiveButton("Close", null).show()
    }

    /** Course Creator: choose a run from a list and build the course on it. */
    private fun runPicker() {
        val named = trails.filter { it.name != null }.sortedWith(compareBy({ it.trail?.number2526 ?: 99 }, { it.label }))
        if (named.isEmpty()) { toast("No run data yet."); return }
        val labels = named.map { "${it.rating.symbol}  ${it.label} · ${it.rating.label}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Build a course on a run")
            .setItems(labels) { _, i -> selectTrail(named[i], zoom = true); buildOnTrail(named[i]) }
            .setNegativeButton("Cancel", null).show()
    }

    /**
     * Sets the start at the top and the finish at the bottom of a run (by lidar elevation at its
     * line's ends) and keeps the course line on that run's mapped line. From the 3D Mountain this
     * opens the Course Creator with the run.
     */
    fun buildOnTrail(t: DrawnTrail) {
        if (explore) { go(Section.MAP) { putExtra(EXTRA_TRAIL, t.key) }; return }
        if (terrain.ground == null) { pendingTrailKey = t.key; toast("Waiting for the terrain to load…"); return }
        val ends = t.lines.filter { it.size >= 2 }.flatMap { listOf(it.first(), it.last()) }.mapNotNull { e -> elevationAt(e)?.let { e to it } }
        if (ends.size < 2) { toast("${t.label} is outside the terrain data."); return }
        val top = ends.maxByOrNull { it.second }!!.first
        val bottom = ends.minByOrNull { it.second }!!.first
        val auto = course.gates.isEmpty()
        start = top; finish = bottom; routeTrail = t; followRuns = true; selectedTrail = t
        // The run stays highlighted under the course; its card closes so the course has the map.
        runCardClosed = true
        if (auto) pendingGenerate = true
        afterEndpointChange("start and finish on ${t.label}")
        courseView()
        updateRunCard(); fillTrailList()
        toast("Course on ${t.label}: start at the top, finish at the bottom of the mapped line. " +
            (if (auto) "Gates are being placed." else "Tap “Generate course” to replace the gates.") + " Check the spots on site.")
    }

    private fun tryPendingTrail() {
        val k = pendingTrailKey ?: return
        val t = trails.firstOrNull { it.key == k } ?: return
        if (terrain.ground == null) return
        pendingTrailKey = null
        buildOnTrail(t)
    }

    // ---- preview before saving

    fun openPreview() {
        if (course.gates.isEmpty()) { toast("Generate or add gates before saving."); return }
        previewing = true; orbit = true
        courseView()
        panelScroll.removeAllViews(); panelScroll.addView(previewPanel); panelScroll.scrollTo(0, 0)
        saveBar.visibility = View.GONE
        refresh()
    }

    /** Gate shown by the gate close-up (inspection). */
    var inspectGate = 0; private set
    var inspectMode: CourseInspection.View? = null; private set
    private lateinit var inspectText: TextView

    /** Points the 3D camera at the course from a preset viewpoint (desk inspection; not the AR view). */
    fun inspectView(v: CourseInspection.View, gate: Int = inspectGate) {
        val o = CourseInspection.camera(v, local, start, finish, gate) ?: run { toast("No course yet."); return }
        inspectMode = v; orbit = false; fitPending = false
        if (v == CourseInspection.View.GATE) { inspectGate = gate.coerceIn(0, local.size - 1); selected = inspectGate }
        camCenter = o.center; camDist = o.distanceM; camYaw = o.yawDeg; camPitch = o.pitchDeg
        refresh()
    }

    fun stepInspectGate(d: Int) {
        if (local.isEmpty()) return
        val next = if (inspectMode == CourseInspection.View.GATE) (inspectGate + d + local.size) % local.size else if (d > 0) 0 else local.size - 1
        inspectView(CourseInspection.View.GATE, next)
    }

    /** Gates outside the mapped ski runs, or null when no run data is loaded (check not possible). */
    fun offRunGates(): Set<Int>? = if (skiMap.runs.isEmpty()) null else CourseInspection.offRun(local) { onMappedRun(it, skiLocal) }.toSet()

    private fun inspectSummary(): String {
        val off = offRunGates()
        val mode = inspectMode
        val head = when {
            mode == null -> "Choose a view."
            mode == CourseInspection.View.GATE && inspectGate < course.gates.size -> {
                val c = previewCourse()
                val line = CourseInspection.lines(c, local, off)[inspectGate]
                "Gate ${inspectGate + 1} of ${local.size} · " + (if (line.isRed) "red" else "blue") +
                    (line.elevationM?.let { String.format(Locale.US, " · %.1f m elevation", it) } ?: " · elevation unknown") +
                    (line.fromPrevM?.let { String.format(Locale.US, " · %.0f m from gate %d", it, inspectGate) } ?: "") +
                    (line.dropFromPrevM?.let { String.format(Locale.US, " (%.1f m lower)", it) } ?: "") +
                    when (line.offRun) { true -> "\n⚠ Not on a mapped run"; false -> "\nOn a mapped run"; null -> "" }
            }
            else -> mode.label
        }
        return head + "\n" + when {
            off == null -> "Run check: no run data (download runs to check)."
            off.isEmpty() -> "All ${local.size} gates are on mapped runs."
            else -> "⚠ Outside mapped runs: gate " + off.sorted().joinToString(", ") { "${it + 1}" } + " (amber ring on the 3D view)."
        }
    }

    fun closePreview() {
        if (!previewing) return
        previewing = false; orbit = false
        panelScroll.removeAllViews(); editPanel?.let { panelScroll.addView(it) }
        if (!explore) saveBar.visibility = View.VISIBLE
        refresh()
    }

    private fun previewCourse(): GeoCourse = course.copy(start = start?.let { proj.toGeo(it).copy(altM = elevationAt(it)) },
        finish = finish?.let { proj.toGeo(it).copy(altM = elevationAt(it)) })

    private fun fillPreview() {
        val c = previewCourse()
        val sm = com.skigatehud.core.geo.CoursePreview.of(c)
        previewTitle.text = c.name
        previewText.text = buildString {
            append("${c.gates.size} gates (red/blue alternating) · ${Ui.distance(sm.lengthM)} start to finish (map distance)")
            sm.spacingAvgM?.let { append(String.format(Locale.US, "\nSpacing %.0f m avg (%.0f–%.0f m)", it, sm.spacingMinM, sm.spacingMaxM)) }
            append("\nGate width ${String.format(Locale.US, "%.1f", c.gates.first().widthM)} m between poles")
            c.start?.let { append(String.format(Locale.US, "\nStart %.6f, %.6f · %s", it.lat, it.lon, it.altM?.let { a -> "%.1f m".format(Locale.US, a) } ?: "elevation unknown")) }
            c.finish?.let { append(String.format(Locale.US, "\nFinish %.6f, %.6f · %s", it.lat, it.lon, it.altM?.let { a -> "%.1f m".format(Locale.US, a) } ?: "elevation unknown")) }
            sm.dropM?.let { append(String.format(Locale.US, "\nVertical drop %.1f m", it)) }
            sm.steepestDeg?.let { append(String.format(Locale.US, " · steepest section %.0f°", it)) }
            if (sm.dropM == null) append("\nElevation: unknown (terrain not loaded)")
            append("\n").append(liveTerrainCheck())
            append("\nElevations: ${terrain.last?.source ?: "terrain data"} (bare ground, no snow).")
        }
        previewTable.text = buildString {
            c.start?.let { append(String.format(Locale.US, " S  start %.6f, %.6f  %s\n", it.lat, it.lon, it.altM?.let { a -> "%.1f m".format(Locale.US, a) } ?: "")) }
            val off = offRunGates()
            sm.rows.forEach { append(sm.formatRow(it)).append("  ").append(it.gate.status.short); if (off != null && it.index in off) append("  ⚠ OFF RUN"); append('\n') }
            c.finish?.let { append(String.format(Locale.US, " F  finish %.6f, %.6f  %s", it.lat, it.lon, it.altM?.let { a -> "%.1f m".format(Locale.US, a) } ?: "")) }
        }
        inspectText.text = inspectSummary()
        orbitChip.text = if (orbit) "Rotating the 3D view ⟳ (tap to stop)" else "Rotate the 3D view ⟳"
        orbitChip.background = Style.rounded(if (orbit) Style.SURFACE2 else Style.SURFACE, 12f, this, Style.STROKE)
    }

    /** Ski-terrain check of the gates as they are now (after any hand edits). */
    fun liveTerrainCheck(): String {
        if (skiMap.runs.isEmpty()) return "Ski-terrain check: not done (no run data; download runs first)"
        val off = local.indices.filter { !onMappedRun(local[it], skiLocal) }
        return if (off.isEmpty()) "Ski-terrain check: all ${local.size} gates on mapped runs" +
            (if (terrainCheck.pulledIn.isNotEmpty()) " (${terrainCheck.pulledIn.size} pulled towards the line)" else "")
        else "⚠ Ski-terrain check: gate ${off.joinToString(", ") { "${it + 1}" }} not on a mapped run"
    }

    fun applyDifficulty(d: CourseGenerator.Difficulty?) {
        difficulty = d
        if (d != null) { bySpacing = true; spacingSetting = d.spacingM; settings = settings.copy(courseWidthM = d.courseWidthM) }
        regenerateIfBuilt()
    }

    /** Slider setters: the same rules as the +/− steps. */
    fun setSpacing(m: Double) {
        difficulty = null
        spacingSetting = m.coerceIn(CourseGenerator.MIN_SPACING_M, CourseGenerator.MAX_SPACING_M)
        regenerateIfBuilt()
    }

    fun setGateCount(n: Int) {
        settings = settings.copy(gateCount = n.coerceIn(CourseGenerator.MIN_GATES, GeoCourse.MAX_GATES))
        regenerateIfBuilt()
    }

    fun setGateWidth(w: Double) = stepGateWidth(w - settings.gateWidthM)

    fun setCourseWidth(w: Double) { difficulty = null; settings = settings.copy(courseWidthM = w.coerceIn(0.0, 30.0)); regenerateIfBuilt() }

    /** A length at or past the full start-to-finish line means "use the full line". */
    fun setLength(m: Double) {
        val full = route.takeIf { it.size >= 2 }?.let { Polyline.length(it) }
        lengthTarget = if ((full != null && m >= full) || m >= MAX_SLIDER_LENGTH_M) null else m.coerceAtLeast(MIN_LENGTH_M)
        regenerateIfBuilt()
    }

    fun stepGateWidth(d: Double) {
        settings = settings.copy(gateWidthM = (settings.gateWidthM + d).coerceIn(2.0, 8.0))
        if (course.gates.isNotEmpty()) { course = course.copy(gates = course.gates.map { it.copy(widthM = settings.gateWidthM) }); dirty = true }
        refresh()
    }

    fun stepLength(d: Int) {
        val full = route.takeIf { it.size >= 2 }?.let { Polyline.length(it) }
        val cur = lengthTarget ?: full?.let { kotlin.math.floor(it / LENGTH_STEP_M) * LENGTH_STEP_M + if (d < 0) LENGTH_STEP_M else 0.0 } ?: 300.0
        val next = cur + d * LENGTH_STEP_M
        lengthTarget = when {
            next < MIN_LENGTH_M -> MIN_LENGTH_M
            full != null && next >= full -> null
            full == null && next > 1500 -> null
            else -> next
        }
        regenerateIfBuilt()
    }

    private fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(this@HillMapActivity, top) }

    private fun setMode(m: Mode) { mode = m; refresh() }

    private fun stepCount(d: Int) {
        if (bySpacing) difficulty = null
        if (bySpacing) spacingSetting = (spacingSetting + d * 2).coerceIn(CourseGenerator.MIN_SPACING_M, CourseGenerator.MAX_SPACING_M)
        else settings = settings.copy(gateCount = ((settings.gateCount ?: 12) + d).coerceIn(CourseGenerator.MIN_GATES, GeoCourse.MAX_GATES))
        regenerateIfBuilt()
    }

    private fun stepWidth(d: Double) { difficulty = null; settings = settings.copy(courseWidthM = (settings.courseWidthM + d).coerceIn(0.0, 30.0)); regenerateIfBuilt() }

    /** Settings apply at once to a generated course; hand-edited gates are replaced only after asking. */
    private var handEdited = false
    private fun regenerateIfBuilt() {
        if (course.gates.isNotEmpty() && start != null && finish != null) generate() else refresh()
    }

    fun refresh() {
        if (!::nameText.isInitialized) return
        if (explore) refreshExplore()
        refreshLayerChips()
        refreshCards()
        for ((d, chip) in diffChips) segment(chip, d == difficulty)
        gateWidthValue.text = String.format(Locale.US, "%.1f m", settings.gateWidthM)
        val fullLen = route.takeIf { it.size >= 2 }?.let { Polyline.length(it) }
        lengthValue.text = lengthTarget?.let { String.format(Locale.US, "%.0f m", it) } ?: (fullLen?.let { String.format(Locale.US, "Full line · %.0f m", it) } ?: "Full line")
        checkText.text = if (course.gates.isEmpty()) "" else liveTerrainCheck()
        checkText.setTextColor(if (checkText.text.startsWith("⚠")) Style.YELLOW else if (skiMap.runs.isEmpty()) Style.DIM else Style.GREEN)
        checkText.visibility = if (course.gates.isEmpty()) View.GONE else View.VISIBLE
        if (previewing) fillPreview()
        nameText.text = course.name + if (dirty) "  •" else ""
        val tg = terrain.ground
        val s = start; val f = finish
        fun elevText(e: Enu?) = e?.let { elevationAt(it) }?.let { String.format(Locale.US, "%.1f m", it) } ?: "—"
        btnStart.text = if (mode == Mode.PICK_START) "Tap the hill…" else if (s == null) "Set start" else "Start ✓"
        btnFinish.text = if (mode == Mode.PICK_FINISH) "Tap the hill…" else if (f == null) "Set finish" else "Finish ✓"
        highlight(btnStart, mode == Mode.PICK_START); highlight(btnFinish, mode == Mode.PICK_FINISH)
        directionText.text = when {
            s == null || f == null -> "Tap “Set start”, then tap the hill where the course begins."
            else -> {
                val es = elevationAt(s); val ef = elevationAt(f)
                val dir = Math.toDegrees(atan2(f.east - s.east, f.north - s.north)).let { (it + 360) % 360 }
                String.format(Locale.US, "Start %s → finish %s · heading %.0f° %s", elevText(s), elevText(f), dir, compass(dir)) +
                    (routeTrail?.let { "\nOn ${it.label} (kept on its mapped line)" } ?: "") +
                    if (es != null && ef != null && ef > es) "\n⚠ Goes uphill: swap the direction." else ""
            }
        }
        directionText.setTextColor(if (s != null && f != null && (elevationAt(f) ?: 0.0) > (elevationAt(s) ?: 0.0)) Style.YELLOW else Style.DIM)
        segment(modeCount, !bySpacing); segment(modeSpacing, bySpacing)
        val len = route.takeIf { it.size >= 2 }?.let { Polyline.length(it) }
        if (bySpacing) {
            countLabel.text = "SPACING ALONG THE LINE"
            countValue.text = String.format(Locale.US, "%.0f m", spacingSetting)
            countNote.text = len?.let { "≈ ${CourseGenerator.countFor(it, spacingSetting)} gates" } ?: ""
        } else {
            countLabel.text = "GATES"
            countValue.text = "${settings.gateCount ?: 12}"
            countNote.text = len?.let { String.format(Locale.US, "≈ %.0f m apart", CourseGenerator.spacingFor(it, settings.gateCount ?: 12)) } ?: ""
        }
        widthValue.text = String.format(Locale.US, "%.0f m", settings.courseWidthM)
        if (::sliderSpacing.isInitialized) {
            sliderSpacing.view.visibility = if (bySpacing) View.VISIBLE else View.GONE
            sliderCount.view.visibility = if (bySpacing) View.GONE else View.VISIBLE
            sliderSpacing.set(spacingSetting); sliderSpacing.setNote(if (bySpacing) countNote.text.toString() else null)
            sliderCount.set((settings.gateCount ?: 12).toDouble()); sliderCount.setNote(if (!bySpacing) countNote.text.toString() else null)
            sliderGateWidth.set(settings.gateWidthM)
            sliderCourseWidth.set(settings.courseWidthM)
            sliderLength.set(lengthTarget ?: (fullLen ?: MAX_SLIDER_LENGTH_M), lengthValue.text.toString())
            sliderLength.setEnabled(route.size >= 2)
            sliderLength.setNote(if (route.size < 2) "Set start and finish first." else null)
        }
        colorChip.text = if (settings.firstBlue) "Gate 1: blue ●" else "Gate 1: red ●"
        colorChip.setTextColor(if (settings.firstBlue) Style.GATE_BLUE else Style.GATE_RED)
        colorChip.background = Style.rounded(Style.SURFACE2, 12f, this, Style.STROKE)
        sideChip.text = if (settings.firstRight) "Gate 1: right" else "Gate 1: left"
        sideChip.background = Style.rounded(Style.SURFACE2, 12f, this, Style.STROKE)
        val canFollow = skiMap.runs.isNotEmpty()
        followChip.text = when { !canFollow -> "Follow mapped runs: no run data"; followRuns -> "Follow mapped runs: on"; else -> "Follow mapped runs: off" }
        followChip.isEnabled = canFollow
        followChip.setTextColor(if (canFollow) Style.TEXT else Style.FAINT)
        followChip.background = Style.rounded(Style.SURFACE2, 12f, this, Style.STROKE)
        btnGenerate.isEnabled = s != null && f != null
        btnGenerate.text = if (routing) "Finding the line…" else if (course.gates.isEmpty()) "Generate course" else "Regenerate"
        if (!explore && ::saveBar.isInitialized) saveBar.getChildAt(0).isEnabled = course.gates.isNotEmpty()

        val n = course.gates.size
        statsText.text = if (n == 0 && route.isEmpty()) "No course yet." else buildString {
            if (n > 0) append("$n gates · ").append(if (n >= 2) String.format(Locale.US, "%.0f m apart (avg)", course.lengthM / (n - 1)) else "")
            len?.let { append(String.format(Locale.US, "\nCourse line: %s (map distance)", Ui.distance(it))) }
            if (n >= 2) append(String.format(Locale.US, "\nGate 1 → %d: %s", n, Ui.distance(course.lengthM)))
            val es = s?.let { elevationAt(it) }; val ef = f?.let { elevationAt(it) }
            if (es != null && ef != null) {
                append(String.format(Locale.US, "\nElevation change: %.1f m (%s)", es - ef, if (es >= ef) "drop" else "climb"))
                if (len != null && len > 1) append(String.format(Locale.US, "\nAverage %.0f°", Math.toDegrees(atan(abs(es - ef) / len))))
                tg?.let { g -> SlopeRouter.maxSlopeDeg(g, route)?.let { append(String.format(Locale.US, " · steepest %.0f°", it)) } }
            } else if (s != null && f != null) append("\nElevation: terrain not loaded")
            routeNote?.let { append("\n").append(it) }
            if (n > 0) {
                val c = course.statusCounts()
                append("\nGates: ").append(GateStatus.entries.filter { (c[it] ?: 0) > 0 }.joinToString(" · ") { "${c[it]} ${it.short} ${it.label.lowercase(Locale.US)}" })
            }
        }
        warnText.text = warnings.joinToString("\n") { "⚠ $it" }
        warnText.visibility = if (warnings.isEmpty()) View.GONE else View.VISIBLE
        btnAddGate.text = if (mode == Mode.ADD_GATE) "Tap the hill…" else "Add gate"
        highlight(btnAddGate, mode == Mode.ADD_GATE)
        tapKindChip.text = if (tapAddsPhysical) "Tapped gates are: real gates (map estimate)" else "Tapped gates are: planned"
        tapKindChip.background = Style.rounded(Style.SURFACE2, 12f, this, Style.STROKE)
        btnSurvey.text = if (surveyor != null) "Cancel survey" else "Survey gate where I stand"
        highlight(btnSurvey, surveyor != null)
        btnResurvey.isEnabled = selected >= 0 && surveyor == null
        btnResurvey.text = if (selected >= 0) "Re-survey gate ${selected + 1}" else "Re-survey gate"
        btnGateKind.isEnabled = selected >= 0
        btnGateKind.text = course.gates.getOrNull(selected)?.let { if (it.physical) "Gate ${selected + 1}: make planned" else "Gate ${selected + 1}: real gate" } ?: "Real gate / plan"
        surveyText.text = surveyMessage
        surveyText.visibility = if (surveyMessage.isEmpty()) View.GONE else View.VISIBLE
        btnDelete.isEnabled = selected >= 0
        btnDelete.text = if (selected >= 0) "Delete gate ${selected + 1}" else "Delete gate"
        fillGateList()
        hintText.text = when {
            mode == Mode.PICK_START -> "Tap the hill where the course STARTS"
            mode == Mode.PICK_FINISH -> "Tap the hill where the course FINISHES"
            mode == Mode.ADD_GATE -> "Tap the hill to add a gate"
            surveyor != null -> "Surveying: stand still at the physical gate"
            selected >= 0 -> String.format(Locale.US, "Gate %d · %s · %s · drag to move%s", selected + 1, course.gates[selected].describe(),
                course.gates[selected].point.altM?.let { "%.1f m".format(Locale.US, it) } ?: "elevation unknown",
                if (course.gates[selected].source == GateSource.SURVEYED) " (turns it into a map estimate)" else "")
            android.os.SystemClock.uptimeMillis() < hintUntil -> if (view2D) "Drag · pinch to zoom · twist to rotate · tap a run" else "Drag · pinch · twist · 2 fingers up/down to tilt · tap a run"
            else -> ""
        }
        hintText.visibility = if (hintText.text.isEmpty()) View.GONE else View.VISIBLE
        val ms = SkiMapRepository.state
        runsText.text = when {
            ms.loading -> "Downloading runs and lifts from OpenStreetMap…"
            skiMap.isEmpty && ms.error != null -> "Runs and lifts: not loaded (${ms.error}). Needs internet once."
            skiMap.isEmpty -> "Runs and lifts: not downloaded yet. Tap “Download runs” (needs internet once)."
            else -> "${skiMap.runs.size} runs, ${skiMap.lifts.size} lifts · ${ms.source}" + (ms.error?.let { "\nLast update failed: $it" } ?: "")
        }
        dataText.text = (if (skiMap.isEmpty) "Runs/lifts not loaded" else "Runs & lifts © OpenStreetMap contributors") + " · " + terrain.status + " · ⓘ"
        dataText.setTextColor(terrain.level.color)
    }

    private fun refreshExplore() {
        if (!::probeText.isInitialized) return
        probe?.let { probeText.text = probeDescription(it) }
        val el = probe?.let { elevationAt(it) }
        val sl = probe?.let { e -> terrain.ground?.slopeDegAt(e) }
        elevCard.text = el?.let { String.format(Locale.US, "%.1f m", it) } ?: "--"
        elevCard.setTextColor(if (el == null) Style.FAINT else Style.TEXT)
        slopeCard.text = sl?.let { String.format(Locale.US, "%.0f°", it) } ?: "--"
        slopeCard.setTextColor(if (sl == null) Style.FAINT else Style.TEXT)
    }

    private fun highlight(b: Button, on: Boolean) {
        b.background = Style.rounded(if (on) Style.BLUE else Style.SURFACE2, 16f, this, if (on) null else Style.alpha(Style.STROKE, 200))
        b.setTextColor(if (on) Color.WHITE else Style.TEXT)
    }

    private fun segment(t: TextView, on: Boolean) {
        t.background = if (on) Style.rounded(Style.BLUE, 11f, this) else null
        t.setTextColor(if (on) Color.WHITE else Style.DIM)
    }

    private fun fillGateList() {
        gateList.removeAllViews()
        course.gates.forEachIndexed { i, g ->
            val row = Style.text(this, String.format(Locale.US, "%2d  ●  %s %s · %s", i + 1, g.status.short, g.describe(), g.point.altM?.let { "%.1f m".format(Locale.US, it) } ?: "elevation unknown"),
                14f, if (i == selected) Style.TEXT else Style.DIM, Style.MEDIUM).apply {
                val p = Style.dp(this@HillMapActivity, 6); setPadding(p, p, p, p)
                val col = if (g.color == GateColor.RED) Style.GATE_RED else Style.GATE_BLUE
                text = android.text.SpannableString(text).apply { setSpan(android.text.style.ForegroundColorSpan(col), 4, 5, 0) }
                if (i == selected) background = Style.rounded(Style.SURFACE2, 10f, this@HillMapActivity, Style.STROKE)
                isClickable = true; setOnClickListener { select(i); focusOn(local[i]) }
            }
            gateList.addView(row)
        }
    }

    private fun compass(b: Double) = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((b + 22.5) % 360) / 45).toInt()]

    // ------------------------------------------------------------------ camera

    /** Whole ski area from the east-north-east, looking up the main slope. */
    /**
     * Whole mountain: the ski area (every run and lift) fitted to the view, whatever its shape
     * (landscape, portrait, panel open or folded). The camera stays over the lidar terrain, so
     * the view is filled with ground instead of looking at the data from outside it.
     */
    fun resetCamera() {
        camYaw = if (view2D) MAP_2D_YAW else 245.0
        // A tall portrait map has room for a steeper view, which shows the hill larger.
        camPitch = if (portrait) 56.0 else 42.0
        fitSkiArea()
    }

    private fun skiAreaPoints(): List<Enu> = (trails.flatMap { it.lines.flatten() } + lifts.flatMap { it.lines.flatten() })
        .ifEmpty { listOf(Enu(-260.0, -230.0), Enu(180.0, 230.0)) }

    fun fitSkiArea() = fitPoints(skiAreaPoints(), minDist = 150.0, leftPx = 0.0, pad = 60.0, edgeM = 0.0)

    /**
     * Moves the camera (keeping yaw and pitch) so that [pts] fill the free part of the view: right of
     * [leftPx], left of the right-hand buttons, under the top bar and above the scale bar.
     */
    private fun fitPoints(pts: List<Enu>, minDist: Double, leftPx: Double, pad: Double, edgeM: Double) {
        if (pts.isEmpty()) return
        val yaw = Math.toRadians(camYaw)
        // Camera frame on the ground: right = (cos yaw, -sin yaw), forward = (sin yaw, cos yaw).
        val rx = cos(yaw); val ry = -sin(yaw); val fx = sin(yaw); val fy = cos(yaw)
        val xs = pts.map { it.east * rx + it.north * ry }; val ys = pts.map { it.east * fx + it.north * fy }
        val cx = (xs.min() + xs.max()) / 2; val cy = (ys.min() + ys.max()) / 2
        val wM = (xs.max() - xs.min()) + pad; val dM = (ys.max() - ys.min()) + pad
        camCenter = Enu(cx * rx + cy * fx, cx * ry + cy * fy)
        val vw = overlayView.width.takeIf { it > 0 } ?: Style.dp(this, 600)
        val vh = overlayView.height.takeIf { it > 0 } ?: Style.dp(this, 340)
        val tanV = tan(Math.toRadians(FOV / 2.0)); val tanH = tanV * vw / vh
        val pitch = Math.toRadians(viewPitch)
        val left = maxOf(Style.dp(this, 14f).toDouble(), leftPx.coerceAtMost(vw * 0.5))
        val right = vw - Style.dp(this, 112f).toDouble()
        val top = Style.dp(this, 62f).toDouble(); val bottom = vh - Style.dp(this, 48f).toDouble()
        val usableW = (right - left).coerceAtLeast(vw / 3.0) / vw
        val usableH = (bottom - top).coerceAtLeast(vh / 2.0) / vh
        camDist = maxOf(wM / 2 / (tanH * usableW), dM * kotlin.math.sin(pitch) / 2 / (tanV * usableH)).coerceIn(minDist, MAX_DIST)
        // Refine on the real projection (perspective makes the near side larger).
        val g = terrain.ground
        val sample = if (pts.size > 120) pts.filterIndexed { i, _ -> i % 3 == 0 } else pts
        for (iter in 0 until 16) {
            val sm = ScreenMath(currentCamera(), FOV, vw.toFloat(), vh.toFloat(), ortho = view2D)
            val pr = sample.map { e -> sm.project(e.east.toFloat(), (g?.heightAt(e) ?: 0.0).toFloat(), -e.north.toFloat()) }
            if (pr.any { it == null }) { camDist = (camDist * 1.12).coerceAtMost(MAX_DIST); continue }
            val mPerPx = 2 * camDist * tanV / vh
            val m = edgeM / mPerPx
            val px = pr.map { it!!.x.toDouble() }; val py = pr.map { it!!.y.toDouble() }
            val bw = px.max() - px.min() + 2 * m; val bh = py.max() - py.min() + 2 * m
            val scale = maxOf(bw / (right - left), bh / (bottom - top))
            val dx = (px.max() + px.min()) / 2 - (left + right) / 2
            val dy = (py.max() + py.min()) / 2 - (top + bottom) / 2
            val fwd = -dy * mPerPx / kotlin.math.sin(Math.toRadians(viewPitch.coerceIn(15.0, 90.0)))
            camCenter = clampCenter(Enu(camCenter.east + dx * mPerPx * rx + fwd * fx, camCenter.north + dx * mPerPx * ry + fwd * fy))
            if (scale in 0.9..1.0 && kotlin.math.abs(dx) < 8 && kotlin.math.abs(dy) < 8) break
            camDist = (camDist * scale.coerceIn(0.8, 1.25) * 1.02).coerceIn(minDist, MAX_DIST)
        }
    }

    /** 2D: a north-up map seen straight down (tilt locked); 3D: the usual tilted view. */
    fun set2D(on: Boolean) {
        view2D = on
        if (on) camYaw = MAP_2D_YAW else if (camPitch > 80) camPitch = 38.0
        // 2D is drawn on the CPU (base map + overlay); the GL terrain is hidden, not just covered.
        baseMap.visibility = if (on) View.VISIBLE else View.GONE
        glView.visibility = if (on) View.INVISIBLE else View.VISIBLE
        lastKey = emptyList()
        refresh()
    }

    /** The pitch actually used: straight down in 2D. */
    private val viewPitch get() = if (view2D) 89.0 else camPitch

    private fun fallLineView() {
        val g = terrain.ground ?: return
        val at = start ?: camCenter
        g.fallLineDegAt(at, 25.0)?.let { camYaw = it; camPitch = 30.0; camCenter = at; camDist = camDist.coerceAtMost(450.0) }
    }

    private fun courseView() {
        val pts = route.ifEmpty { local }.ifEmpty { listOfNotNull(start, finish) }
        if (pts.isEmpty()) { toast("No course yet."); return }
        camCenter = GeoCameras.center(pts)
        camDist = (GeoCameras.fitDistance(pts, camCenter) * 1.1).coerceIn(80.0, 1400.0)
        val s = pts.first(); val f = pts.last()
        val b = Math.toDegrees(atan2(f.east - s.east, f.north - s.north))
        camYaw = b + 90; camPitch = 34.0
    }

    private fun focusOn(e: Enu) { fitPending = false; camCenter = e; camDist = camDist.coerceAtMost(220.0) }

    private fun currentCamera(): CameraPose {
        val p = GeoCameras.orbit(camCenter, camDist, camYaw, viewPitch)
        val g = terrain.ground
        val ht = (g?.heightAt(camCenter) ?: 0.0).toFloat()
        val eye = Enu(p.eyeX.toDouble(), -p.eyeZ.toDouble())
        val he = (g?.heightAt(eye) ?: ht.toDouble()).toFloat()
        return p.copy(eyeY = maxOf(p.eyeY + ht, he + 6f), targetY = p.targetY + ht)
    }

    /** Map scale shown on screen: gates are enlarged when zoomed out (true size when close). */
    private val gateScale get() = (camDist / 70.0).coerceIn(1.0, 14.0).toFloat()

    override fun onResume() {
        super.onResume()
        // Terrain source changed in Settings: reload the built-in tiles.
        terrain.last?.takeIf { it.builtIn && it.source != com.skigatehud.app.terrain.TerrainRepository.buckHillLidar.sourceShort }?.let {
            contourFor = null; terrain.request(BuckHill.CENTER, BuckHill.RADIUS_M, force = true)
        }
        glView.onResume()
        orientation?.start()
        if (LocationHub.hasPermission(this)) LocationHub.acquire(this, this)
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onPause() {
        Choreographer.getInstance().removeFrameCallback(this)
        LocationHub.release(this)
        orientation?.stop()
        glView.onPause()
        super.onPause()
    }

    override fun doFrame(frameTimeNanos: Long) {
        val q = LocationHub.quality()
        val kmh = LocationHub.recorder.lastSpeed.kmh
        val lock = q.usable && kmh != null && kmh >= CourseViewActivity.LOCK_KMH
        if (lock != locked) { locked = lock; lockOverlay.visibility = if (lock) View.VISIBLE else View.GONE }
        if (fitPending && overlayView.width > 0 && trails.isNotEmpty()) { fitPending = false; resetCamera() }
        stepCamAnim()
        camera = currentCamera()
        updateGps()
        stepSurvey()
        val g = terrain.ground ?: com.skigatehud.core.geo.HillModel.FLAT
        val lines = ArrayList<MapLine>()
        val w = (camDist / 260.0).coerceIn(0.6, 5.0).toFloat()
        if (orbit && android.os.SystemClock.uptimeMillis() - lastTouchMs > 1500) camYaw += 0.25
        if (showContours && explore) lines += contourLines
        // Runs: a constant on-screen width (≈5 dp, the selected run ≈9 dp) so they read at any zoom;
        // lifts are drawn on the overlay (line styles and icons).
        val mPerDp = 2 * camDist * tan(Math.toRadians(FOV / 2.0)) / overlayView.height.coerceAtLeast(1) * resources.displayMetrics.density
        val sel = selectedTrail
        // Runs are drawn crisply on the overlay (with a casing, hidden behind ridges), not as GL strips
        // that sink into cross-slopes. Run areas (polygons) stay a faint GL wash.
        if (showSkiMap) for (t in trails) t.runs.zip(t.lines).forEach { (r, pts) ->
            if (r.isArea) lines += MapLine(pts, TrailLayer.glColor(t.rating), (mPerDp * 2.5).toFloat().coerceIn(0.4f, 45f), if (sel != null && t.key != sel.key) 0.3f else 0.55f)
        }
        if (route.size >= 2) lines += MapLine(route, floatArrayOf(0.97f, 0.97f, 0.97f), w * 0.8f, 0.95f)
        probe?.let { c ->
            val r = (camDist / 60.0).coerceIn(3.0, 25.0)
            lines += MapLine((0..24).map { k -> val a = 2 * Math.PI * k / 24; Enu(c.east + r * Math.sin(a), c.north + r * Math.cos(a)) }, floatArrayOf(1f, 0.55f, 0.1f), w * 0.5f, 1f)
            lines += MapLine(listOf(Enu(c.east - r, c.north), Enu(c.east + r, c.north)), floatArrayOf(1f, 0.55f, 0.1f), w * 0.3f, 1f)
            lines += MapLine(listOf(Enu(c.east, c.north - r), Enu(c.east, c.north + r)), floatArrayOf(1f, 0.55f, 0.1f), w * 0.3f, 1f)
        }
        // Position uncertainty on the ground: survey ± for surveyed gates, an assumed 5 m (dim) for map estimates.
        course.gates.forEachIndexed { i, gt ->
            val r = gt.uncertaintyM ?: if (gt.source == GateSource.MAP_ESTIMATE) com.skigatehud.core.cam.GeoArPreview.ESTIMATE_ASSUMED_M else return@forEachIndexed
            val c = local.getOrNull(i) ?: return@forEachIndexed
            val ring = (0..32).map { k -> val a = 2 * Math.PI * k / 32; Enu(c.east + r * Math.sin(a), c.north + r * Math.cos(a)) }
            lines += MapLine(ring, if (gt.source == GateSource.SURVEYED) floatArrayOf(0.21f, 0.88f, 0.63f) else floatArrayOf(1f, 0.82f, 0.2f),
                (w * 0.25f).coerceAtLeast(0.15f), if (gt.source == GateSource.SURVEYED) 0.9f else 0.5f)
        }
        val dirAt = { pts: List<Enu>, end: Boolean ->
            if (pts.size < 2) 0.0 else { val a = if (end) pts[pts.size - 2] else pts[0]; val b = if (end) pts.last() else pts[1]; Math.toDegrees(atan2(b.east - a.east, b.north - a.north)) }
        }
        val line = route.ifEmpty { listOfNotNull(start, finish) }
        val overlay = GeoOverlay(highlightGate = selected, viewer = viewer?.first, viewerAccuracyM = viewer?.second, lines = lines,
            start = start, finish = finish, startHeadingDeg = dirAt(line, false), finishHeadingDeg = dirAt(line, true),
            gateScale = gateScale, realisticGates = true)
        // Redraw only when something visible changed (or a selected gate pulses): the lidar mesh is
        // large, and a static map needs no 60 fps.
        val key = listOf(camera, course, selected, viewer, terrain.mesh, route, skiLocal, start, finish, locked, contourLines, showContours, showSkiMap, probe,
            trails, selectedTrail, showNames, showLifts, shading, showLegend, view2D, overlayView.height, overlayView.width, panelOpen, fullScreenMap)
        val changed = key.size != lastKey.size || key.indices.any { key[it] !== lastKey[it] && key[it] != lastKey[it] }
        if (changed || selected >= 0) {
            lastKey = key
            input = SceneInput(course, camera, overlay, g, terrain.mesh, locked, (camDist * 2.6).toFloat().coerceAtLeast(900f))
            glView.renderer?.let { it.terrainContours = showContours; it.terrainShading = shading; it.sky = MAP_SKY }
            if (::runCard.isInitialized && runCard.visibility == View.VISIBLE == locked) updateRunCard()
            if (view2D) { baseMap.showContours = showContours; baseMap.showNames = showNames; baseMap.invalidate() } else glView.requestRender()
            overlayView.invalidate()
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    private var lastKey: List<Any?> = emptyList()

    private fun frame(t: Double): SceneFrame {
        val i = input ?: return SceneFrame(CameraPose(0f, 2f, 0f, 0f, 0f, -10f), emptyList())
        if (i.hidden) return SceneFrame(i.camera, emptyList())
        return GeoSceneBuilder.build(i.course, proj, i.camera, i.overlay, t, fogEnd = i.fog, fovYDeg = FOV, hill = i.ground, terrain = i.mesh)
    }

    // ------------------------------------------------------------------ GPS

    private var viewer: Pair<Enu, Double?>? = null
    private var gpsLine: String = ""

    private fun updateGps() {
        val f = LocationHub.displayFix()
        val q = LocationHub.quality()
        val e = f?.let { proj.toLocal(it.point) }
        val inArea = f != null && BuckHill.contains(f.point)
        viewer = if (e != null && inArea) e to f.accuracyM else null
        val text = when {
            !LocationHub.hasPermission(this) -> "GPS: no location permission · tap for help"
            f == null -> "GPS: no position yet · tap for details"
            !inArea -> String.format(Locale.US, "GPS: you are %s from Buck Hill (outside the map)", Ui.distance(com.skigatehud.core.geo.Geo.distanceM(f.point, BuckHill.CENTER)))
            else -> buildString {
                val acc = f.accuracyM
                append(when (f.source) { FixSource.NETWORK -> "Approximate position (Wi-Fi/cell)"; FixSource.SIMULATED -> "SIMULATED position (not a real GPS fix)"; else -> "GPS" })
                append(acc?.let { String.format(Locale.US, " ±%.0f m", it) } ?: " (accuracy unknown)")
                val kmh = f.speedMps?.let { it * 3.6 }
                val heading = if (kmh != null && kmh >= 5 && f.bearingDeg != null) String.format(Locale.US, "heading %.0f° (GPS)", f.bearingDeg)
                    else orientation?.takeIf { it.ready }?.let { String.format(Locale.US, "facing %.0f° (compass, ±10° or worse)", it.headingDeg()) }
                heading?.let { append(" · ").append(it) }
                e?.let { elevationAt(it) }?.let { append(String.format(Locale.US, " · ground ≈ %.0f m (terrain at your GPS position)", it)) }
                f.altitudeM?.let { append(String.format(Locale.US, " · GPS altitude %.0f m%s", it, f.verticalAccuracyM?.let { v -> " ±%.0f".format(Locale.US, v) } ?: "")) }
                append(if (acc == null || acc > 5.0) "\n⚠ Too inaccurate to survey a gate well (aim for ±5 m or better)" else "\nGood fix (still ± metres). A survey averages ${GateSurveyor.MIN_SAMPLES} fixes at the gate")
            }
        }
        gpsDetail = text
        // Short status: what kind of position it is, never a long sentence over the map.
        val (chip, col) = when {
            !LocationHub.hasPermission(this) -> "○ GPS off · no permission" to Style.DIM
            f == null -> "○ No GPS position · map works without it" to Style.DIM
            f.source == FixSource.SIMULATED -> String.format(Locale.US, "◆ SIMULATED position%s", f.accuracyM?.let { " ±%.0f m".format(Locale.US, it) } ?: "") to Color.rgb(190, 150, 255)
            !inArea -> "○ GPS: " + Ui.distance(com.skigatehud.core.geo.Geo.distanceM(f.point, BuckHill.CENTER)) + " from Buck Hill · not shown" to Style.DIM
            f.source == FixSource.NETWORK -> String.format(Locale.US, "◐ Approximate (Wi-Fi/cell)%s", f.accuracyM?.let { " ±%.0f m".format(Locale.US, it) } ?: "") to Style.YELLOW
            else -> String.format(Locale.US, "● GPS%s", f.accuracyM?.let { " ±%.0f m".format(Locale.US, it) } ?: " · accuracy unknown") to
                (if ((f.accuracyM ?: 99.0) > 5.0 || !q.usable) Style.YELLOW else Style.GREEN)
        }
        if (chip != gpsLine) {
            gpsLine = chip; gpsText.text = chip
            gpsText.setTextColor(col)
            gpsText.contentDescription = "$chip. Tap for details."
        }
    }

    // ------------------------------------------------------------------ picking

    fun screenMath(): ScreenMath? =
        if (overlayView.width == 0 || overlayView.height == 0) null else ScreenMath(camera, FOV, overlayView.width.toFloat(), overlayView.height.toFloat(), ortho = view2D)

    /** Terrain point under a screen position, or null (sky, or no terrain). */
    fun groundAt(sx: Float, sy: Float): Enu? {
        val sm = screenMath() ?: return null
        val g = terrain.ground
        val (x, z) = (if (g != null) sm.hitGround(sx, sy, 6000.0) { x, z -> g.heightAt(Enu(x, -z)) } else sm.hitPlane(sx, sy, 0.0, 0.0, 6000.0)) ?: return null
        return Enu(x, -z)
    }

    private fun gateAt(sx: Float, sy: Float): Int {
        val sm = screenMath() ?: return -1
        var best = -1; var bestD = Style.dp(this, 30).toDouble()
        local.forEachIndexed { i, e ->
            val y = (terrain.ground?.heightAt(e) ?: 0.0).toFloat()
            val p = sm.project(e.east.toFloat(), y + GeoSceneBuilder.POLE_M * minOf(gateScale, 4f) * 0.6f, -e.north.toFloat()) ?: return@forEachIndexed
            val d = hypot((p.x - sx).toDouble(), (p.y - sy).toDouble())
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }

    private fun onTap(x: Float, y: Float) {
        val e = groundAt(x, y)
        when (mode) {
            Mode.PICK_START, Mode.PICK_FINISH, Mode.ADD_GATE -> {
                if (e == null) { toast("Tap on the hill, not the sky."); return }
                if (!insideData(e)) { toast("That point is outside the Buck Hill terrain data."); return }
                when (mode) {
                    Mode.PICK_START -> setStart(e)
                    Mode.PICK_FINISH -> setFinish(e)
                    else -> addGateAt(e)
                }
            }
            Mode.VIEW -> {
                val g = if (explore) -1 else gateAt(x, y)
                if (g < 0) trailAt(x, y)?.let { t -> selectTrail(if (t.key == selectedTrail?.key) null else t); if (!explore) select(-1); return }
                if (selectedTrail != null) selectTrail(null)
                if (explore) { setProbe(e); if (e != null && probe == null) toast("That spot is outside the Buck Hill terrain data."); return }
                select(g)
            }
        }
    }

    /** The run under a tap: its name label, or within about 22 dp of its line on screen. */
    fun trailAt(sx: Float, sy: Float): DrawnTrail? {
        if (!showSkiMap) return null
        labelHits.lastOrNull { !it.lift && it.contains(sx, sy) }?.let { b -> trails.firstOrNull { it.key == b.key }?.let { return it } }
        var best: DrawnTrail? = null; var bestD = Style.dp(this, 22).toDouble()
        val runs = lastScreenRuns.ifEmpty {
            val sm = screenMath() ?: return null
            val g = terrain.ground
            TrailLayer.project(trails, { e -> sm.project(e.east.toFloat(), (g?.heightAt(e) ?: 0.0).toFloat() + 0.3f, -e.north.toFloat()) }, { true },
                overlayView.width.coerceAtLeast(1), overlayView.height.coerceAtLeast(1))
        }
        for (r in runs) for (part in r.parts) for ((a, b) in part.zipWithNext()) {
            val d = segDist(sx, sy, a, b)
            if (d < bestD) { bestD = d; best = r.trail }
        }
        return best
    }

    private fun segDist(x: Float, y: Float, a: ScreenPt, b: ScreenPt): Double {
        val dx = (b.x - a.x).toDouble(); val dy = (b.y - a.y).toDouble()
        val l2 = dx * dx + dy * dy
        val t = if (l2 == 0.0) 0.0 else (((x - a.x) * dx + (y - a.y) * dy) / l2).coerceIn(0.0, 1.0)
        return hypot(x - (a.x + t * dx), y - (a.y + t * dy))
    }

    private fun insideData(e: Enu) = BuckHill.contains(proj.toGeo(e)) && elevationAt(e) != null

    // ------------------------------------------------------------------ touch: pan / zoom / rotate / tilt

    private var lastX = 0f; private var lastY = 0f; private var downX = 0f; private var downY = 0f
    private var moved = false; private var multi = false; private var dragGate = -1
    private var lastSpan = 0.0; private var lastAngle = 0.0; private var lastMidY = 0.0

    fun onSceneTouch(e: MotionEvent): Boolean {
        if (locked) return true
        camAnim = null
        lastTouchMs = android.os.SystemClock.uptimeMillis()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x; lastY = e.y; moved = false; multi = false
                dragGate = if (mode == Mode.VIEW) gateAt(e.x, e.y) else -1
                if (dragGate >= 0) select(dragGate)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multi = true; dragGate = -1
                if (e.pointerCount >= 2) twoFinger(e, reset = true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (hypot(e.x - downX, e.y - downY) > Style.dp(this, 8)) moved = true
                if (e.pointerCount >= 2) twoFinger(e, reset = false)
                else if (moved && !multi) {
                    if (dragGate >= 0) groundAt(e.x, e.y)?.takeIf { insideData(it) }?.let { moveGate(dragGate, it) }
                    else pan(e.x - lastX, e.y - lastY)
                }
                lastX = e.x; lastY = e.y
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // Continue with the remaining finger without a jump.
                val keep = if (e.actionIndex == 0) 1 else 0
                lastX = e.getX(keep); lastY = e.getY(keep)
            }
            MotionEvent.ACTION_UP -> {
                if (!moved && !multi) onTap(e.x, e.y)
                dragGate = -1
            }
            MotionEvent.ACTION_CANCEL -> dragGate = -1
        }
        return true
    }

    /** One finger: move the map under the finger (in the view's own directions). */
    fun pan(dx: Float, dy: Float) {
        val h = overlayView.height.coerceAtLeast(1)
        val mPerPx = 2 * camDist * tan(Math.toRadians(FOV / 2.0)) / h
        val yaw = camYaw * PI / 180
        // Screen right = (cos yaw, -sin yaw); screen up (into the view) = (sin yaw, cos yaw), in (east, north).
        val pitchStretch = 1.0 / kotlin.math.sin(Math.toRadians(viewPitch.coerceIn(15.0, 90.0)))
        val right = -dx * mPerPx; val fwd = dy * mPerPx * pitchStretch
        camCenter = clampCenter(Enu(camCenter.east + right * cos(yaw) + fwd * sin(yaw), camCenter.north - right * sin(yaw) + fwd * cos(yaw)))
    }

    private fun clampCenter(e: Enu) = Enu(e.east.coerceIn(-480.0, 480.0), e.north.coerceIn(-480.0, 480.0))

    private fun twoFinger(e: MotionEvent, reset: Boolean) {
        val x0 = e.getX(0); val y0 = e.getY(0); val x1 = e.getX(1); val y1 = e.getY(1)
        val span = hypot((x1 - x0).toDouble(), (y1 - y0).toDouble()).coerceAtLeast(1.0)
        val angle = Math.toDegrees(atan2((y1 - y0).toDouble(), (x1 - x0).toDouble()))
        val midY = (y0 + y1) / 2.0
        if (!reset) {
            zoomBy(lastSpan / span)
            var da = angle - lastAngle
            if (da > 180) da -= 360; if (da < -180) da += 360
            camYaw -= da
            val h = overlayView.height.coerceAtLeast(1)
            if (!view2D) camPitch = (camPitch + (midY - lastMidY) / h * 90.0).coerceIn(12.0, 89.0)
        }
        lastSpan = span; lastAngle = angle; lastMidY = midY
    }

    fun zoomBy(f: Double) { camDist = (camDist * f).coerceIn(25.0, MAX_DIST) }
    fun rotateBy(deg: Double) { camYaw += deg }

    /** A camera move in progress (eased), started by a button or a run picked from the list. */
    private class CamAnim(val t0: Long, val dur: Long, val c0: Enu, val d0: Double, val y0: Double, val p0: Double,
                          val c1: Enu, val d1: Double, val y1: Double, val p1: Double)
    private var camAnim: CamAnim? = null

    /**
     * Runs [move] (which sets the camera instantly), then glides there from the current view in
     * about 0.45 s. Gestures stop a glide at once. The public functions themselves stay instant.
     */
    fun animated(move: () -> Unit) {
        val c0 = camCenter; val d0 = camDist; val y0 = camYaw; val p0 = camPitch
        move()
        val c1 = camCenter; val d1 = camDist; val y1 = camYaw; val p1 = camPitch
        if (c0 == c1 && d0 == d1 && y0 == y1 && p0 == p1) return
        // Turn the short way round.
        var dy = (y1 - y0) % 360; if (dy > 180) dy -= 360; if (dy < -180) dy += 360
        camAnim = CamAnim(android.os.SystemClock.uptimeMillis(), 450, c0, d0, y0, p0, c1, d1, y0 + dy, p1)
        camCenter = c0; camDist = d0; camYaw = y0; camPitch = p0
    }

    private fun stepCamAnim() {
        val a = camAnim ?: return
        val t = ((android.os.SystemClock.uptimeMillis() - a.t0).toDouble() / a.dur).coerceIn(0.0, 1.0)
        val k = t * t * (3 - 2 * t)
        camCenter = Enu(a.c0.east + (a.c1.east - a.c0.east) * k, a.c0.north + (a.c1.north - a.c0.north) * k)
        camDist = kotlin.math.exp(kotlin.math.ln(a.d0) + (kotlin.math.ln(a.d1) - kotlin.math.ln(a.d0)) * k)
        camYaw = a.y0 + (a.y1 - a.y0) * k; camPitch = a.p0 + (a.p1 - a.p0) * k
        if (t >= 1.0) camAnim = null
    }
    fun tiltBy(deg: Double) { if (!view2D) camPitch = (camPitch + deg).coerceIn(12.0, 89.0) }

    // ------------------------------------------------------------------ files

    fun save(name: String? = null) {
        if (course.gates.isEmpty()) { toast("Generate or add gates before saving."); return }
        if (name == null && (course.name.isBlank() || course.name == "New course")) { renameDialog(true); return }
        if (name != null) course = course.copy(name = name)
        val toSave = course.copy(start = start?.let { proj.toGeo(it).copy(altM = elevationAt(it)) },
            finish = finish?.let { proj.toGeo(it).copy(altM = elevationAt(it)) },
            route = route.map { proj.toGeo(it).copy(altM = elevationAt(it)) }, hill = BuckHill.NAME, firstBlue = settings.firstBlue)
        val old = savedFile
        val f = Storage.saveCourse(this, toSave)
        if (old != null && old.name != f.name && old.isFile) old.delete() // renamed: replace the old file
        Storage.selectCourse(this, f)
        savedFile = f; course = toSave; dirty = false
        refresh()
        toast("Saved “${course.name}”.")
        Log.i(LocationHub.TAG, "map saved ${f.name} gates=${course.gates.size}")
    }

    /** Opens a saved course: gates, start, finish and course line. */
    fun open(f: File) {
        val c = Storage.loadCourse(f) ?: run { toast("Couldn't read ${f.name}."); return }
        course = c; savedFile = f; dirty = false; selected = -1; warnings = emptyList()
        settings = settings.copy(firstBlue = c.firstBlue)
        start = c.start?.let(proj::toLocal); finish = c.finish?.let(proj::toLocal)
        route = c.route.map(proj::toLocal); routeNote = if (route.size >= 2) "Saved course line" else null
        updateLocal(); mode = Mode.VIEW
        if (local.isNotEmpty() || route.isNotEmpty()) courseView()
        if (local.any { !BuckHill.contains(proj.toGeo(it)) }) toast("Some gates of this course are not on Buck Hill.")
        refresh()
    }

    private fun savedDialog() {
        val files = Storage.listCourses(this)
        val items = files.mapNotNull { f -> Storage.loadCourse(f)?.let { f to it } }
        if (items.isEmpty()) { toast("No saved courses yet."); return }
        AlertDialog.Builder(this).setTitle("Saved courses")
            .setItems(items.map { (_, c) -> "${c.name} · ${c.gates.size} gates${c.hill?.let { " · $it" } ?: ""}" }.toTypedArray()) { _, i ->
                val (f, c) = items[i]
                AlertDialog.Builder(this).setTitle(c.name)
                    .setPositiveButton("Open") { _, _ -> confirmDiscard { open(f) } }
                    .setNeutralButton("Delete") { _, _ -> confirmDelete(f, c) }
                    .setNegativeButton("Cancel", null).show()
            }
            .setNegativeButton("Close", null).show()
    }

    private fun confirmDelete(f: File, c: GeoCourse) {
        AlertDialog.Builder(this).setTitle("Delete “${c.name}”?").setMessage("This removes the saved course from this device.")
            .setPositiveButton("Delete") { _, _ ->
                Storage.deleteCourse(this, f)
                if (savedFile?.name == f.name) { savedFile = null; dirty = course.gates.isNotEmpty() }
                toast("Deleted “${c.name}”."); refresh()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun renameDialog(saveAfter: Boolean) {
        val ctx = this
        val name = EditText(this).apply { setText(course.name.takeIf { it != "New course" } ?: ""); hint = "Course name"; setSingleLine() }
        AlertDialog.Builder(this).setTitle(if (saveAfter) "Name this course" else "Course name")
            .setView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; val p = Style.dp(ctx, 20); setPadding(p, Style.dp(ctx, 8), p, 0); addView(name) })
            .setPositiveButton(if (saveAfter) "Save" else "OK") { _, _ ->
                val n = name.text.toString().trim().ifEmpty { "Buck Hill " + java.text.SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(java.util.Date()) }
                course = course.copy(name = n); dirty = true
                if (saveAfter) save(n) else refresh()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun confirmDiscard(then: () -> Unit) {
        if (!dirty) { then(); return }
        AlertDialog.Builder(this).setTitle("Unsaved changes").setMessage("“${course.name}” has changes that are not saved.")
            .setPositiveButton("Discard") { _, _ -> then() }.setNegativeButton("Cancel", null).show()
    }

    override fun beforeLeave(proceed: () -> Unit) {
        if (!dirty) { proceed(); return }
        AlertDialog.Builder(this).setTitle("Save changes to “${course.name}”?").setMessage("Your course is not saved yet.")
            .setPositiveButton("Save") { _, _ -> save(); if (!dirty) proceed() }
            .setNeutralButton("Discard") { _, _ -> dirty = false; proceed() }
            .setNegativeButton("Stay", null).show()
    }

    private fun leaveBack() = beforeLeave { @Suppress("DEPRECATION") super.onBackPressed() }

    private fun openArPreview() {
        if (course.gates.isEmpty()) { toast("Generate a course first."); return }
        if (dirty || savedFile == null) { toast("Save the course first, so the AR preview can open it."); return }
        go(Section.AR) { putExtra(EXTRA_COURSE_FILE, savedFile!!.name) }
    }

    private fun openCameraPreview() {
        if (course.gates.isEmpty()) { toast("Generate a course first."); return }
        if (dirty || savedFile == null) { toast("Save the course first, so the preview can open it."); return }
        startActivity(Intent(this, GeoPreviewActivity::class.java).putExtra(EXTRA_COURSE_FILE, savedFile!!.name))
    }

    private fun openInEditor() {
        if (course.gates.isEmpty()) { go(Section.COURSE); return }
        if (dirty || savedFile == null) { toast("Save the course first."); return }
        Storage.selectCourse(this, savedFile)
        go(Section.COURSE)
    }

    private fun showSources() {
        val body = TextView(this).apply {
            val p = Style.dp(context, 20); setPadding(p, Style.dp(context, 8), p, p); textSize = 13f
            val lidar = com.skigatehud.app.terrain.TerrainRepository.buckHillLidar
            text = "In use now: ${lidar.label} (change in Settings).\n\n" + BuckHill.ATTRIBUTION + "\n\n" + BuckHill.DNR_ATTRIBUTION + "\n\n" +
                SkiMap.ATTRIBUTION + ". Downloaded through the Overpass API (overpass-api.de, or the kumi.systems / private.coffee mirrors when it fails); " +
                "only tags as mapped are shown: unnamed runs stay unnamed.\n\nTerrain outside Buck Hill (other screens): " + com.skigatehud.app.terrain.TerrainRepository.ATTRIBUTION_SHORT
        }
        AlertDialog.Builder(this).setTitle("Map data sources").setView(ScrollView(this).apply { addView(body) }).setPositiveButton("Close", null).show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    /** The full GPS line (source, accuracy, heading, altitude) behind the short status chip. */
    private fun showGpsDetails() {
        AlertDialog.Builder(this).setTitle("Your position")
            .setMessage(gpsDetail + "\n\nThe mountain map, runs and course tools work without GPS. Positions are ± metres: " +
                "never precise enough to navigate or avoid obstacles.")
            .setPositiveButton("Close", null)
            .setNeutralButton("GPS help") { _, _ -> com.skigatehud.app.gps.GpsUi.showDialog(this) }
            .show()
    }

    // ------------------------------------------------------------------ overlay: labels, compass, scale

    @SuppressLint("ViewConstructor")
    private inner class MapOverlay(ctx: Context) : View(ctx) {
        private val d = resources.displayMetrics.density
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 12 * d; typeface = Style.MEDIUM; textAlign = Paint.Align.CENTER }
        private val halo = Paint(label).apply { color = Color.argb(200, 0, 0, 0); style = Paint.Style.STROKE; strokeWidth = 3 * d }
        private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 12 * d; typeface = Style.CONDENSED; textAlign = Paint.Align.CENTER }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * d; color = Color.WHITE }
        private val panel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(205, 11, 14, 17) }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * d; color = Color.WHITE }
        private val tp = TrailLayer.Paints(d)

        init { contentDescription = "3D map of Buck Hill" }

        private fun ground(e: Enu) = (terrain.ground?.heightAt(e) ?: 0.0).toFloat()

        private fun text(c: Canvas, s: String, x: Float, y: Float, p: Paint = label) { c.drawText(s, x, y, halo.apply { textSize = p.textSize; typeface = p.typeface }); c.drawText(s, x, y, p) }

        override fun onDraw(canvas: Canvas) {
            if (locked) return
            val sm = screenMath() ?: return
            // Trail map: runs (casing + colour, hidden behind ridges), lifts, then names that never overlap.
            val at = { e: Enu, h: Float -> sm.project(e.east.toFloat(), ground(e) + h, -e.north.toFloat()) }
            val sel = selectedTrail
            val vis = visibility()
            lastScreenRuns = if (showSkiMap) TrailLayer.project(trails, { e -> at(e, 0.3f) }, vis, width, height) else emptyList()
            val runWidth = (4.5f + 2.5f * ((700.0 - camDist) / 500.0).coerceIn(0.0, 1.0).toFloat())
            TrailLayer.drawRuns(canvas, tp, lastScreenRuns, sel?.key, runWidth)
            if (showSkiMap && showLifts) for (l in lifts) TrailLayer.drawLift(canvas, tp, l, at, dim = sel != null)
            if (showSkiMap && showLifts) drawLiftDetails(canvas, at, sel != null)
            // Legend top-left under the compass: in 3D that is sky or the top of the hill, not the runs.
            var legend = if (showLegend && showSkiMap && sel == null) TrailLayer.legendRect(tp, 10 * d, 78 * d + 50 * d).takeIf { it.bottom < height - 120 * d && it.right < width - 120 * d } else null
            val reserved = ArrayList<RectF>()
            reserved += RectF(6 * d, 8 * d, 72 * d, 72 * d) // compass
            reserved += RectF(6 * d, height - 46 * d, 150 * d, height.toFloat()) // scale bar
            if (view2D) baseMap.baseLabel?.let { reserved += RectF(it) }
            // Run names keep clear of the course: gate numbers and the start / finish pins.
            for (g in course.gates) {
                val e = proj.toLocal(g.point)
                val top = sm.project(e.east.toFloat(), ground(e) + GeoSceneBuilder.POLE_M * minOf(gateScale, 4f) + 0.6f, -e.north.toFloat()) ?: continue
                reserved += RectF(top.x - 12 * d, top.y - 22 * d, top.x + 12 * d, top.y + 2 * d)
            }
            for (e in listOfNotNull(start, finish)) at(e, 0f)?.let { reserved += RectF(it.x - 40 * d, it.y - 44 * d, it.x + 40 * d, it.y + 4 * d) }
            // Optional furniture (legend, the timed gesture hint) gives way when a run name would not fit.
            val optional = ArrayList<RectF>()
            legend?.let { optional += it }
            val gestureHint = hintText.visibility == View.VISIBLE && mode == Mode.VIEW && selected < 0 && surveyor == null
            (parent as? android.view.ViewGroup)?.let { pg ->
                for (i in 0 until pg.childCount) {
                    val v = pg.getChildAt(i)
                    if (v === this || v === glView || v === baseMap || v === lockOverlay || v.visibility != View.VISIBLE || v.width == 0 || v.height == 0) continue
                    if (v is TextView && v.text.isNullOrEmpty()) continue
                    val r = RectF(v.left.toFloat(), v.top.toFloat(), v.right.toFloat(), v.bottom.toFloat())
                    if (v === hintText && gestureHint) optional += r else reserved += r
                }
            }
            var layout = if (showSkiMap) TrailLayer.layoutLabels(tp, width, height, reserved + optional, lastScreenRuns, lifts, sel?.key, showNames, showLifts, at) else TrailLayer.LabelLayout(emptyList(), emptyList())
            if (layout.missing.isNotEmpty() && optional.isNotEmpty()) {
                val bare = TrailLayer.layoutLabels(tp, width, height, reserved, lastScreenRuns, lifts, sel?.key, showNames, showLifts, at)
                if (bare.missing.size < layout.missing.size) {
                    layout = bare
                    legend = null
                    if (gestureHint) post { hintUntil = 0L; refresh() }
                }
            }
            TrailLayer.drawLabels(canvas, tp, layout, trails.associateBy { it.key }, lifts.associateBy { it.key }, sel?.key)
            labelHits = layout.placed; lastLabels = layout
            label.color = Color.WHITE
            // Start / finish labels.
            // Start / finish: a pin from the exact ground spot up to a big label, so the picks are obvious.
            for ((e, s, col) in listOfNotNull(start?.let { Triple(it, "START", Style.GREEN) }, finish?.let { Triple(it, "FINISH", Color.WHITE) })) {
                val p = sm.project(e.east.toFloat(), ground(e) + 3.4f * gateScale.coerceAtMost(6f), -e.north.toFloat()) ?: continue
                sm.project(e.east.toFloat(), ground(e), -e.north.toFloat())?.let { g0 ->
                    canvas.drawLine(g0.x, g0.y, p.x, p.y - 4 * d, stroke.apply { color = col; strokeWidth = 2.5f * d })
                    fill.color = Color.argb(90, Color.red(col), Color.green(col), Color.blue(col)); canvas.drawCircle(g0.x, g0.y, 11 * d, fill)
                    fill.color = col; canvas.drawCircle(g0.x, g0.y, 5 * d, fill)
                    stroke.color = Color.WHITE; stroke.strokeWidth = 2 * d
                }
                fill.color = col
                val w = label.measureText(s) / 2 + 8 * d
                canvas.drawRoundRect(p.x - w, p.y - 22 * d, p.x + w, p.y - 4 * d, 9 * d, 9 * d, fill)
                canvas.drawText(s, p.x, p.y - 9 * d, num.apply { color = Color.parseColor("#06140E") })
                num.color = Color.WHITE
            }
            // Gate numbers. Gates outside mapped runs: orange ring and ⚠.
            val off = offRunGates()
            local.forEachIndexed { i, e ->
                val top = sm.project(e.east.toFloat(), ground(e) + GeoSceneBuilder.POLE_M * minOf(gateScale, 4f) + 0.6f, -e.north.toFloat()) ?: return@forEachIndexed
                val r = 10 * d
                val gt = course.gates[i]
                val col = if (gt.color == GateColor.RED) Style.GATE_RED else Style.GATE_BLUE
                // Surveyed: solid · map estimate: outline only · planned: faded.
                when (gt.source) {
                    GateSource.SURVEYED -> { fill.color = col; canvas.drawCircle(top.x, top.y - r, r, fill) }
                    GateSource.MAP_ESTIMATE -> { fill.color = Color.argb(200, 11, 14, 17); canvas.drawCircle(top.x, top.y - r, r, fill)
                        canvas.drawCircle(top.x, top.y - r, r - 1.5f * d, stroke.apply { color = col; strokeWidth = 3 * d }); stroke.strokeWidth = 2 * d }
                    GateSource.PLANNED -> { fill.color = Color.argb(110, Color.red(col), Color.green(col), Color.blue(col)); canvas.drawCircle(top.x, top.y - r, r, fill) }
                }
                if (i == selected) canvas.drawCircle(top.x, top.y - r, r + 3 * d, ring)
                if (off != null && i in off) {
                    canvas.drawCircle(top.x, top.y - r, r + 6 * d, stroke.apply { color = Style.YELLOW; strokeWidth = 3.5f * d }); stroke.strokeWidth = 2 * d; stroke.color = Color.WHITE
                    text(canvas, "⚠ off run", top.x, top.y - 2 * r - 10 * d, label.apply { color = Style.YELLOW }); label.color = Color.WHITE
                }
                canvas.drawText((i + 1).toString(), top.x, top.y - r + 4 * d, num)
                if (gt.source != GateSource.PLANNED) text(canvas, gt.status.short + (gt.uncertaintyM?.let { String.format(Locale.US, " ±%.0f m", it) } ?: ""), top.x, top.y - 2 * r - 4 * d, label)
            }
            // You.
            viewer?.let { (v, _) ->
                sm.project(v.east.toFloat(), ground(v) + 1f, -v.north.toFloat())?.let { p ->
                    fill.color = Style.GREEN
                    canvas.drawCircle(p.x, p.y, 6 * d, fill); canvas.drawCircle(p.x, p.y, 9 * d, ring)
                    text(canvas, "You (±)", p.x, p.y - 14 * d)
                }
            }
            drawCompass(canvas)
            drawScale(canvas, sm)
            legend?.let { TrailLayer.drawLegend(canvas, tp, it) }
        }

        /**
         * OSM lift pylons (small dots) and loading points: the lower end of each lift line, found
         * from the lidar (so "derived", not a mapped station). Close-up only for the pylons.
         */
        private fun drawLiftDetails(c: Canvas, at: (Enu, Float) -> ScreenPt?, dim: Boolean) {
            val a = if (dim) 120 else 255
            if (camDist < 600) for (p in pylons) at(p, 0.5f)?.let { s ->
                fill.color = Color.argb(a, 20, 28, 40); c.drawCircle(s.x, s.y, 3.2f * d, fill)
                fill.color = Color.argb(a, 255, 255, 255); c.drawCircle(s.x, s.y, 1.8f * d, fill)
            }
            for (e in liftEnds.values) {
                val s = at(e.bottom, 0.5f) ?: continue
                fill.color = Color.argb(a, 10, 19, 34)
                c.drawRoundRect(s.x - 5 * d, s.y - 5 * d, s.x + 5 * d, s.y + 5 * d, 2.5f * d, 2.5f * d, fill)
                stroke.color = Color.argb(a, 255, 255, 255); stroke.strokeWidth = 1.8f * d
                c.drawRoundRect(s.x - 5 * d, s.y - 5 * d, s.x + 5 * d, s.y + 5 * d, 2.5f * d, 2.5f * d, stroke)
                fill.color = Color.argb(a, 255, 255, 255)
                c.drawPath(Path().apply { moveTo(s.x, s.y - 2.8f * d); lineTo(s.x + 2.8f * d, s.y + 2f * d); lineTo(s.x - 2.8f * d, s.y + 2f * d); close() }, fill)
                stroke.strokeWidth = 2 * d
                if (camDist < 260 && !dim) text(c, "Load", s.x, s.y + 18 * d, label.apply { textSize = 11 * d })
                label.textSize = 12 * d
            }
        }

        /**
         * Whether terrain hides a ground spot from the camera: samples the sight line from the eye
         * (skipped in near top-down views, where nothing on Buck Hill is hidden).
         */
        private fun visibility(): (Enu) -> Boolean {
            val g = terrain.ground ?: return { true }
            if (viewPitch >= 60) return { true }
            val cam = camera
            return { e ->
                val py = ground(e) + 0.3f
                var ok = true
                for (k in 1..18) {
                    val t = k / 19f
                    val x = cam.eyeX + (e.east.toFloat() - cam.eyeX) * t
                    val z = cam.eyeZ + (-e.north.toFloat() - cam.eyeZ) * t
                    val y = cam.eyeY + (py - cam.eyeY) * t
                    val gh = g.heightAt(Enu(x.toDouble(), -z.toDouble())) ?: continue
                    if (gh > y + 1.0) { ok = false; break }
                }
                ok
            }
        }

        /** North arrow: turns with the view (top-left). Tap target is the reset button. */
        private fun drawCompass(c: Canvas) {
            val cx = 38 * d; val cy = 40 * d; val r = 26 * d
            c.drawCircle(cx, cy, r, panel); c.drawCircle(cx, cy, r, stroke.apply { color = Style.STROKE })
            // Screen angle of north: the view looks toward camYaw, so north is rotated by -camYaw.
            val a = Math.toRadians(-camYaw)
            val pitchFactor = 1f
            val nx = (sin(a) * r * 0.72).toFloat(); val ny = (-cos(a) * r * 0.72 * pitchFactor).toFloat()
            val path = Path().apply {
                moveTo(cx + nx, cy + ny)
                lineTo(cx - ny * 0.28f, cy + nx * 0.28f); lineTo(cx + ny * 0.28f, cy - nx * 0.28f); close()
            }
            fill.color = Style.RED; c.drawPath(path, fill)
            val south = Path().apply {
                moveTo(cx - nx, cy - ny); lineTo(cx - ny * 0.28f, cy + nx * 0.28f); lineTo(cx + ny * 0.28f, cy - nx * 0.28f); close()
            }
            fill.color = Color.parseColor("#C8D0D8"); c.drawPath(south, fill)
            text(c, "N", cx + nx * 1.45f, cy + ny * 1.45f + 4 * d, num)
        }

        /** Scale bar for the middle of the view (perspective: other distances differ). */
        private fun drawScale(c: Canvas, sm: ScreenMath) {
            val y = height - 22 * d; val x0 = 16 * d
            val a = groundAt(width / 2f, height / 2f) ?: return
            val b = groundAt(width / 2f + 100 * d, height / 2f) ?: return
            val mPer = hypot(b.east - a.east, b.north - a.north) / (100 * d)
            if (mPer <= 0 || mPer.isNaN()) return
            val target = mPer * 110 * d
            val pow = 10.0.pow(kotlin.math.floor(log10(target)))
            val nice = listOf(1.0, 2.0, 5.0).map { it * pow }.last { it <= target }.let { if (it <= 0) pow else it }
            val px = (nice / mPer).toFloat()
            c.drawRoundRect(x0 - 8 * d, y - 22 * d, x0 + px + 8 * d, y + 10 * d, 8 * d, 8 * d, panel)
            stroke.color = Color.WHITE
            c.drawLine(x0, y, x0 + px, y, stroke); c.drawLine(x0, y - 5 * d, x0, y + 4 * d, stroke); c.drawLine(x0 + px, y - 5 * d, x0 + px, y + 4 * d, stroke)
            c.drawText(if (nice >= 1000) "${(nice / 1000).roundToInt()} km" else "${nice.roundToInt()} m", x0 + px / 2, y - 8 * d, label.apply { color = Color.WHITE })
        }

        @SuppressLint("ClickableViewAccessibility") // every action is also on the side panel buttons
        override fun onTouchEvent(event: MotionEvent): Boolean = onSceneTouch(event)
    }

    companion object {
        const val SURVEY_TIMEOUT_S = 120
        /** OSM name of the building the base-area marker sits on. */
        const val BASE_BUILDING = "Main Chalet"
        /**
         * 2D trail map heading: looking west, so the base area (east, at the foot of the runs) is at
         * the bottom and the summit at the top, and the long east-west runs fill a landscape screen.
         */
        const val MAP_2D_YAW = 270.0
        /** Half-size of the 2D map's relief and contours: the whole built-in lidar square (about 1.2 km), not only the ski area. */
        const val BASE_MAP_HALF_M = 600.0
        private val routeExec = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "route").apply { isDaemon = true } }
        const val FOV = 45f
        /** Farthest zoom: beyond this the view would mostly show the edge of the terrain data. */
        const val MAX_DIST = 1100.0
        /** Hazy winter sky behind the terrain (the map only; the AR view keeps black = see-through). */
        val MAP_SKY = floatArrayOf(0.53f, 0.62f, 0.74f)
        const val EXTRA_COURSE_FILE = "course_file"
        /** With [EXTRA_COURSE_FILE]: open straight into the 3D inspection (from the AR Preview). */
        const val EXTRA_INSPECT = "inspect"
        const val EXTRA_START_LAT = "start_lat"; const val EXTRA_START_LON = "start_lon"
        const val EXTRA_FINISH_LAT = "finish_lat"; const val EXTRA_FINISH_LON = "finish_lon"
        /** Course Creator: build a course on this run (a [DrawnTrail.key]), from the 3D Mountain. */
        const val EXTRA_TRAIL = "trail_key"
        const val LENGTH_STEP_M = 20.0
        const val MIN_LENGTH_M = 60.0
        /** Top of the length slider; at the top the course uses the full line. */
        const val MAX_SLIDER_LENGTH_M = 1500.0
    }
}
