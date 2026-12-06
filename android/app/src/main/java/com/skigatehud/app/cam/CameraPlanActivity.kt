package com.skigatehud.app.cam

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.skigatehud.app.OrientationTracker
import com.skigatehud.app.R
import com.skigatehud.app.Ui
import com.skigatehud.app.gps.LocationHub
import com.skigatehud.core.GateColor
import com.skigatehud.core.cam.CameraCourse
import com.skigatehud.core.cam.CameraCourseFormat
import com.skigatehud.core.cam.CameraPose
import com.skigatehud.core.cam.GroundModel
import com.skigatehud.core.cam.PlanGate
import com.skigatehud.core.cam.V3
import com.skigatehud.core.cam.ViewIntrinsics
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Camera course planner (prototype): the Beam Pro's back camera through standard CameraX, with
 * virtual red/blue gates drawn over it. Gates are 3D points around the standing spot, placed on a
 * user-set ground model and re-projected each frame with the device rotation sensor. That keeps
 * them in place while the camera ROTATES; it is not world tracking (see docs/CAMERA_AR_FEASIBILITY.md).
 * For use while standing still only.
 */
class CameraPlanActivity : Activity(), LifecycleOwner, PlanOverlayView.Host, LocationHub.Listener {

    private val registry = LifecycleRegistry(this)
    override fun getLifecycle(): Lifecycle = registry

    private lateinit var previewView: PreviewView
    private lateinit var planOverlay: PlanOverlayView
    private lateinit var panel: ScrollView
    private lateinit var exitGlasses: Button
    private lateinit var gateList: LinearLayout
    private lateinit var info: TextView
    private lateinit var groundText: TextView
    private lateinit var tracker: OrientationTracker

    var course = CameraCourse("Camera course")
        private set
    var selectedIndex: Int? = null
        private set
    var glasses = false
        private set
    private var downhillSet = false
    private var fovH = ViewIntrinsics.DEFAULT_HFOV
    private var fovV = ViewIntrinsics.DEFAULT_VFOV
    private var lensFov: Pair<Double, Double>? = null
    private var fovTrim = 1.0
    private var yawTrim = 0.0
    var cameraState = "starting"
        private set
    private var cameraLine = ""
    private var camera: Camera? = null
    private val main = Handler(Looper.getMainLooper())

    private val availability = object : CameraManager.AvailabilityCallback() {
        override fun onCameraAvailable(id: String) { Log.i(LocationHub.TAG, "cam availability id=$id AVAILABLE") }
        override fun onCameraUnavailable(id: String) { Log.i(LocationHub.TAG, "cam availability id=$id UNAVAILABLE (open by us or another client)") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tracker = OrientationTracker(this)
        val d = { v: Int -> Ui.dp(this, v) }

        previewView = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE // TextureView: planOverlay and screenshots compose normally
            scaleType = PreviewView.ScaleType.FILL_CENTER
            setBackgroundColor(Color.BLACK)
        }
        planOverlay = PlanOverlayView(this).also { it.host = this }
        exitGlasses = Ui.button(this, getString(R.string.cam_exit_glasses)) { setGlasses(false) }.apply {
            layoutParams = FrameLayout.LayoutParams(d(150), d(40), Gravity.TOP or Gravity.END).apply { setMargins(d(8), d(8), d(8), d(8)) }
            alpha = 0.55f; visibility = View.GONE
        }
        val cameraBox = FrameLayout(this).apply {
            addView(previewView, FrameLayout.LayoutParams(-1, -1))
            addView(planOverlay, FrameLayout.LayoutParams(-1, -1))
            addView(exitGlasses)
        }

        gateList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info = Ui.text(this, "", 11f, R.color.hud_dim, mono = true)
        groundText = Ui.text(this, "", 13f, R.color.hud_text, mono = true)
        fun small(b: Button) = b.apply { layoutParams = (layoutParams as LinearLayout.LayoutParams).apply { height = d(42) }; textSize = 11f }
        fun b(s: String, f: () -> Unit) = small(Ui.button(this, s) { f() })
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(d(8), d(8), d(8), d(8))
            addView(Ui.label(this@CameraPlanActivity, getString(R.string.cam_title)))
            addView(Ui.text(this@CameraPlanActivity, getString(R.string.cam_hint), 12f, R.color.hud_dim))
            addView(groundText)
            addView(Ui.row(this@CameraPlanActivity, b("HEIGHT −") { setGround(dh = -0.1) }, b("HEIGHT +") { setGround(dh = 0.1) }))
            addView(Ui.row(this@CameraPlanActivity, b("SLOPE −") { setGround(ds = -2.0) }, b("SLOPE +") { setGround(ds = 2.0) }))
            addView(Ui.row(this@CameraPlanActivity, b(getString(R.string.cam_downhill)) { setDownhillHere() }))
            addView(Ui.row(this@CameraPlanActivity, b("FOV −") { trimFov(-0.02) }, b("FOV +") { trimFov(0.02) },
                b("ALIGN ◀") { trimYaw(-1.0) }, b("ALIGN ▶") { trimYaw(1.0) }))
            addView(Ui.label(this@CameraPlanActivity, getString(R.string.cam_gates)).apply { setPadding(0, d(8), 0, d(2)) })
            addView(gateList)
            addView(Ui.row(this@CameraPlanActivity, b("COLOUR") { editSelected { course.recolor(it) } },
                b("▲ EARLIER") { reorder(-1) }, b("▼ LATER") { reorder(1) }, b("DELETE") { deleteSelected() }))
            addView(Ui.row(this@CameraPlanActivity, b("SAVE") { saveDialog() }, b("LOAD") { loadDialog() }, b("NEW") { newCourse() }))
            addView(Ui.row(this@CameraPlanActivity, b(getString(R.string.cam_glasses)) { setGlasses(true) }, b("BACK") { finish() }))
            addView(info.apply { setPadding(0, d(8), 0, 0) })
        }
        panel = ScrollView(this).apply { addView(col); setBackgroundColor(getColor(R.color.card)) }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setBackgroundColor(Color.BLACK)
            addView(cameraBox, LinearLayout.LayoutParams(0, -1, 1f))
            addView(panel, LinearLayout.LayoutParams(d(330), -1))
        })
        registry.currentState = Lifecycle.State.CREATED
        refreshPanel()
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else { cameraState = "waiting for camera permission"; requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAMERA) }
    }

    override fun onStart() { super.onStart(); registry.currentState = Lifecycle.State.STARTED }

    override fun onResume() {
        super.onResume()
        registry.currentState = Lifecycle.State.RESUMED
        Ui.hideSystemBars(this)
        tracker.displayRotation = Ui.displayRotation(this)
        tracker.start()
        LocationHub.addListener(this)
        if (LocationHub.hasPermission(this)) LocationHub.acquire(this, this)
        getSystemService(CameraManager::class.java)?.registerAvailabilityCallback(availability, main)
        ticker.run()
    }

    override fun onPause() {
        main.removeCallbacks(ticker)
        getSystemService(CameraManager::class.java)?.unregisterAvailabilityCallback(availability)
        tracker.stop()
        LocationHub.removeListener(this)
        LocationHub.release(this)
        registry.currentState = Lifecycle.State.STARTED
        super.onPause()
    }

    override fun onStop() { registry.currentState = Lifecycle.State.CREATED; super.onStop() }
    override fun onDestroy() { registry.currentState = Lifecycle.State.DESTROYED; super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (glasses) setGlasses(false) else @Suppress("DEPRECATION") super.onBackPressed() }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_CAMERA) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startCamera()
        else { cameraState = "camera permission DENIED (gates still editable on black)"; log("permission denied") }
    }

    override fun onLocationUpdate() = Unit

    // ---- camera ----

    private fun startCamera() {
        if (CameraDiagnostics.cameraDisabledByPolicy(this)) {
            cameraState = "camera DISABLED by device policy"; log("blocked by device policy"); return
        }
        cameraState = "opening back camera"
        val future = try { ProcessCameraProvider.getInstance(this) } catch (e: Exception) { fail("provider", e); return }
        future.addListener({
            try {
                val provider = future.get()
                if (!provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                    cameraState = "NO back camera exposed to apps"; log("no back camera"); return@addListener
                }
                val preview = Preview.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build())
                    .build()
                preview.setSurfaceProvider(previewView.surfaceProvider)
                provider.unbindAll()
                val cam = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview)
                camera = cam
                readLens(cam)
                cameraState = "LIVE CAMERA"
                main.postDelayed({
                    val res = preview.resolutionInfo?.resolution
                    cameraLine = "$cameraLine · stream ${res?.width ?: "?"}×${res?.height ?: "?"}"
                    log("bound $cameraLine")
                }, 1500)
            } catch (e: Exception) { fail("bind", e) }
        }, mainExecutor)
    }

    @OptIn(markerClass = [ExperimentalCamera2Interop::class])
    private fun readLens(cam: Camera) {
        val info = Camera2CameraInfo.from(cam.cameraInfo)
        val focal = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()?.toDouble()
        val size = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        lensFov = if (focal != null && focal > 0 && size != null && size.width > 0)
            ViewIntrinsics.fovFromLens(focal, size.width.toDouble(), size.height.toDouble()) else null
        applyFov()
        refreshPanel()
        cameraLine = String.format(Locale.US, "camera id %s · f=%s mm · sensor %s", info.cameraId,
            focal?.let { String.format(Locale.US, "%.2f", it) } ?: "?",
            size?.let { String.format(Locale.US, "%.2f×%.2f mm", it.width, it.height) } ?: "?")
    }

    private fun fail(stage: String, e: Exception) {
        cameraState = "camera FAILED ($stage): ${e.javaClass.simpleName}: ${e.message}"
        Log.e(LocationHub.TAG, "cam failed at $stage", e)
    }

    private fun applyFov() {
        val (h, v) = lensFov ?: (ViewIntrinsics.DEFAULT_HFOV to ViewIntrinsics.DEFAULT_VFOV)
        fovH = h * fovTrim; fovV = v * fovTrim
    }

    // ---- PlanOverlayView.Host ----

    override fun course() = course
    override fun pose(): CameraPose = currentPose()
    override fun fov() = fovH to fovV
    override fun selected() = selectedIndex
    override fun glassesView() = glasses

    /** Same rule as the 3D course view: nothing to look at while moving (> 5 km/h live GPS speed). */
    override fun locked(): Boolean {
        if (!LocationHub.hasPermission(this)) return false
        val kmh = LocationHub.recorder.lastSpeed.kmh ?: return false
        return LocationHub.quality().usable && kmh >= LOCK_KMH
    }

    fun currentPose(): CameraPose {
        val base = if (tracker.ready) CameraPose.of(tracker.forwardEnu(), tracker.upEnu()) else CameraPose.look(0.0, -12.0)
        return base.yawed(yawTrim)
    }

    override fun onTapGround(p: V3?) {
        if (p == null) { toast(getString(R.string.cam_tap_snow)); return }
        if (course.gates.isEmpty() && !downhillSet) {
            // First gate: assume the camera looks roughly downhill unless the user set it.
            course = course.copy(ground = course.ground.copy(downhillDeg = currentPose().headingDeg))
        }
        val g = PlanGate(course.nextColor(), p.x, p.y)
        course = course.add(g)
        selectedIndex = course.gates.lastIndex
        log(String.format(Locale.US, "add gate %d %s at %.1f m bearing %.0f", course.gates.size, g.color, g.distanceM, g.bearingDeg))
        refreshPanel()
    }

    override fun onSelect(i: Int) { selectedIndex = i; refreshPanel() }
    override fun onDrag(i: Int, p: V3) { course = course.moveTo(i, p.x, p.y) }
    override fun onDragEnd(i: Int) {
        val g = course.gates[i]
        log(String.format(Locale.US, "move gate %d to %.1f m bearing %.0f", i + 1, g.distanceM, g.bearingDeg)); refreshPanel()
    }

    // ---- editing ----

    fun addGateAtScreen(sx: Double, sy: Double) {
        val k = planOverlay.intrinsics() ?: return
        onTapGround(course.ground.intersect(k.ray(currentPose(), sx, sy)))
    }

    private fun editSelected(f: (Int) -> CameraCourse) { selectedIndex?.let { course = f(it); refreshPanel() } }

    fun reorder(dir: Int) {
        val i = selectedIndex ?: return
        val j = i + dir
        if (j !in course.gates.indices) return
        course = if (dir < 0) course.moveEarlier(i) else course.moveLater(i)
        selectedIndex = j
        log("reorder gate ${i + 1} -> ${j + 1}"); refreshPanel()
    }

    fun deleteSelected() {
        val i = selectedIndex ?: return
        course = course.delete(i); selectedIndex = null
        log("delete gate ${i + 1}"); refreshPanel()
    }

    private fun newCourse() {
        course = CameraCourse("Camera course", ground = course.ground); selectedIndex = null; refreshPanel(); log("new course")
    }

    private fun setGround(dh: Double = 0.0, ds: Double = 0.0) {
        val g = course.ground
        course = course.copy(ground = g.copy(cameraHeightM = (g.cameraHeightM + dh).coerceIn(0.5, 5.0), slopeDeg = (g.slopeDeg + ds).coerceIn(0.0, 40.0)))
        refreshPanel()
    }

    private fun setDownhillHere() {
        downhillSet = true
        course = course.copy(ground = course.ground.copy(downhillDeg = currentPose().headingDeg))
        log(String.format(Locale.US, "downhill set to %.0f deg", course.ground.downhillDeg)); refreshPanel()
    }

    private fun trimFov(d: Double) { fovTrim = (fovTrim + d).coerceIn(0.6, 1.4); applyFov(); refreshPanel() }
    private fun trimYaw(d: Double) { yawTrim += d; refreshPanel() }

    fun setGlasses(on: Boolean) {
        glasses = on
        panel.visibility = if (on) View.GONE else View.VISIBLE
        exitGlasses.visibility = if (on) View.VISIBLE else View.GONE
        log("glasses view $on")
    }

    // ---- save / load ----

    private fun dir(ctx: Context) = File(ctx.filesDir, "camcourses").apply { mkdirs() }

    fun save(name: String): File {
        val f = LocationHub.lastFix?.takeIf { LocationHub.quality().usable }
        course = course.copy(name = name, createdMs = if (course.createdMs == 0L) System.currentTimeMillis() else course.createdMs,
            anchorLat = f?.lat ?: course.anchorLat, anchorLon = f?.lon ?: course.anchorLon, anchorAccuracyM = f?.accuracyM ?: course.anchorAccuracyM)
        val safe = name.replace(Regex("[^A-Za-z0-9 _.-]"), "_").trim().ifEmpty { "course" }
        val file = File(dir(this), "$safe.camcourse")
        file.writeText(CameraCourseFormat.write(course))
        log("saved ${file.name} gates=${course.gates.size}"); refreshPanel()
        return file
    }

    fun load(file: File) {
        course = CameraCourseFormat.read(file.readText(), file.nameWithoutExtension)
        downhillSet = true; selectedIndex = null
        log("loaded ${file.name} gates=${course.gates.size}"); refreshPanel()
    }

    fun savedFiles(): List<File> = dir(this).listFiles { f -> f.extension == "camcourse" }?.sortedByDescending { it.lastModified() } ?: emptyList()

    private fun saveDialog() {
        val input = EditText(this).apply {
            setText(if (course.name == "Camera course") "Plan " + SimpleDateFormat("yyyy-MM-dd HH-mm", Locale.US).format(Date()) else course.name)
        }
        AlertDialog.Builder(this).setTitle("Save layout").setView(input)
            .setPositiveButton("SAVE") { _, _ -> toast("Saved ${save(input.text.toString()).name}") }
            .setNegativeButton("CANCEL", null).show()
    }

    private fun loadDialog() {
        val files = savedFiles()
        if (files.isEmpty()) { toast("No saved layouts yet"); return }
        AlertDialog.Builder(this).setTitle("Load layout")
            .setItems(files.map { it.nameWithoutExtension }.toTypedArray()) { _, i ->
                try { load(files[i]) } catch (e: Exception) { toast("Cannot read: ${e.message}") }
            }.setNegativeButton("CANCEL", null).show()
    }

    // ---- UI ----

    private fun refreshPanel() {
        val g = course.ground
        groundText.text = String.format(Locale.US, "Camera height %.1f m · slope %.0f°%s\nDownhill %.0f°%s · FOV %.0f°×%.0f°%s",
            g.cameraHeightM, g.slopeDeg, if (g.slopeDeg == 0.0) " (flat)" else "", g.downhillDeg, if (downhillSet || course.gates.isNotEmpty()) "" else " (not set)",
            fovH, fovV, if (yawTrim != 0.0) String.format(Locale.US, " · align %+.0f°", yawTrim) else "")
        gateList.removeAllViews()
        if (course.gates.isEmpty()) gateList.addView(Ui.text(this, getString(R.string.cam_no_gates), 12f, R.color.hud_dim))
        course.gates.forEachIndexed { i, gate ->
            val sel = i == selectedIndex
            gateList.addView(Ui.text(this, String.format(Locale.US, "%s%2d  %-4s %5.1f m  %3.0f°", if (sel) "▶" else " ", i + 1, gate.color, gate.distanceM, gate.bearingDeg),
                13f, if (sel) R.color.accent else if (gate.color == GateColor.RED) R.color.gate_red else R.color.gate_blue, bold = sel, mono = true).apply {
                setPadding(0, Ui.dp(context, 3), 0, Ui.dp(context, 3))
                setOnClickListener { selectedIndex = i; refreshPanel() }
            })
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            val pose = currentPose()
            val sensor = if (tracker.ready) "rotation sensor" else if (tracker.available) "sensor starting" else "NO rotation sensor: gates won't follow the camera"
            planOverlay.status = String.format(Locale.US, "%s · heading %.0f° pitch %.0f° (%s)", cameraState, pose.headingDeg, pose.pitchDeg, sensor)
            info.text = "$cameraLine\n${CameraDiagnostics.report(this@CameraPlanActivity)}"
            main.postDelayed(this, 500)
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun log(event: String) = Log.i(LocationHub.TAG, "cam $event | gates=${course.gates.size} sel=${selectedIndex?.plus(1)} state=$cameraState")

    companion object {
        const val LOCK_KMH = 5.0
        private const val REQ_CAMERA = 41
    }
}
