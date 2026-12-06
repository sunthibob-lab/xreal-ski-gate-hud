package com.skigatehud.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.skigatehud.app.gps.Storage
import com.skigatehud.core.GateColor
import com.skigatehud.core.HudFormat
import com.skigatehud.core.geo.DemoData
import com.skigatehud.core.geo.GeoCourse
import com.skigatehud.core.geo.Gpx
import com.skigatehud.core.gps.FixSource
import com.skigatehud.core.gps.RecordedRun
import com.skigatehud.core.gps.RunStats
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Post-run statistics and the GPS route on an OpenStreetMap map. */
class RunDetailActivity : Activity() {
    private lateinit var file: File
    private var run: RecordedRun? = null
    private var course: GeoCourse? = null
    private var map: MapView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        file = File(intent.getStringExtra(EXTRA_FILE) ?: "")
        val content = runCatching { Storage.load(file) }.getOrNull()
        run = content?.run; course = content?.course
        val r = run ?: run { finish(); return }
        val s = RunStats.of(r)
        val pad = Ui.dp(this, 14)

        val stats = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        stats.addView(Ui.text(this, r.name, 20f, bold = true))
        stats.addView(Ui.text(this, SimpleDateFormat("EEE d MMM yyyy HH:mm", Locale.getDefault()).format(Date(r.startTimeMs)), 13f, R.color.hud_dim))
        if (r.points.any { it.fix.source == FixSource.SIMULATED } || r.name.startsWith(DemoData.PREFIX))
            stats.addView(Ui.text(this, "SIMULATED DEMO DATA: not a real run", 14f, R.color.warn, bold = true))
        if (s.lowConfidence && r.points.none { it.fix.source == FixSource.SIMULATED })
            stats.addView(Ui.text(this, String.format(Locale.US, "LOW GPS QUALITY: only %.0f%% of fixes were ±15 m or better. Treat the numbers as rough.", s.usablePercent), 13f, R.color.bad))
        fun stat(label: String, value: String) = stats.addView(Ui.row(this,
            Ui.label(this, label).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) },
            Ui.text(this, value, 17f, bold = true, mono = true)).apply { setPadding(0, Ui.dp(context, 5), 0, Ui.dp(context, 5)) })
        fun kmh(v: Double?) = v?.let { String.format(Locale.US, "%.1f km/h", it) } ?: "--"
        stat("DURATION", HudFormat.time(s.durationSeconds))
        stat("MOVING TIME", HudFormat.time(s.movingSeconds))
        stat("DISTANCE", Ui.distance(s.distanceM))
        stat("MAX SPEED", kmh(s.maxSpeedKmh))
        stat("AVG SPEED", kmh(s.avgSpeedKmh))
        stat("AVG MOVING SPEED", kmh(s.avgMovingSpeedKmh))
        stat("DESCENT (GPS ALT, ±)", s.totalDescentM?.let { String.format(Locale.US, "%.0f m", it) } ?: "--")
        stat("ALTITUDE RANGE (±)", s.verticalRangeM?.let { String.format(Locale.US, "%.0f m", it) } ?: "--")
        stat("GPS POINTS", "${s.pointCount} (${String.format(Locale.US, "%.0f", s.usablePercent)}% usable)")
        stat("MEDIAN ACCURACY", s.medianAccuracyM?.let { String.format(Locale.US, "±%.1f m", it) } ?: "unknown")
        stat("COURSE", course?.let { "${it.name} (${it.gates.size} gates)" } ?: (r.courseName ?: "none"))

        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(ScrollView(context).apply { addView(stats) }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(Ui.row(context,
                Ui.button(context, "3D REPLAY") { startActivity(Intent(context, CourseViewActivity::class.java).putExtra(CourseViewActivity.EXTRA_RUN_FILE, file.absolutePath)) },
                Ui.button(context, "EXPORT GPX") { export() }))
            addView(Ui.row(context,
                Ui.button(context, "DELETE") { confirmDelete() },
                Ui.button(context, "BACK") { finish() }))
        }
        val mapFrame = FrameLayout(this).apply { setBackgroundColor(Color.rgb(24, 28, 32)) }
        runCatching { createMap(r) }.onSuccess { mapFrame.addView(it, FrameLayout.LayoutParams(-1, -1)) }
            .onFailure { mapFrame.addView(Ui.text(this, "Map unavailable: ${it.message}", 14f, R.color.bad)) }
        mapFrame.addView(Ui.text(this, getString(R.string.map_attribution) + " · speed: green slow → yellow → white fast", 11f, R.color.hud_text).apply {
            setBackgroundColor(Color.argb(170, 0, 0, 0)); setPadding(8, 4, 8, 4)
        }, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.BOTTOM or android.view.Gravity.START))

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(getColor(R.color.black)); setPadding(pad, pad, pad, pad)
            addView(left, LinearLayout.LayoutParams(0, -1, 1f))
            addView(mapFrame, LinearLayout.LayoutParams(0, -1, 1.5f).apply { marginStart = pad })
        })
    }

    private fun createMap(r: RecordedRun): MapView {
        Configuration.getInstance().apply {
            load(applicationContext, getSharedPreferences("osmdroid", MODE_PRIVATE))
            userAgentValue = packageName // OSM tile usage policy: identify the app
            osmdroidBasePath = File(cacheDir, "osmdroid")
            osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
        }
        val mv = MapView(this)
        mv.setTileSource(TileSourceFactory.MAPNIK)
        mv.setMultiTouchControls(true)
        mv.zoomController.setVisibility(CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT)

        // Route coloured by speed: consecutive points with the same colour band form one polyline.
        val pts = r.points
        var start = 0
        fun band(i: Int) = ((pts[i].speedMps ?: pts[i].fix.speedMps)?.times(3.6) ?: -1.0).let { if (it < 0) -1 else (it / 15).toInt().coerceAtMost(4) }
        for (i in 1..pts.size) {
            if (i == pts.size || band(i) != band(start) || pts[i].segment != pts[start].segment) {
                val seg = pts.subList(start, minOf(i + 1, pts.size)).filter { it.segment == pts[start].segment }
                if (seg.size >= 2) mv.overlays.add(Polyline(mv).apply {
                    setPoints(seg.map { GeoPoint(it.fix.lat, it.fix.lon) })
                    outlinePaint.color = bandColor(band(start)); outlinePaint.strokeWidth = 9f
                })
                start = i
            }
        }
        course?.gates?.forEachIndexed { i, g -> mv.overlays.add(dot(mv, g.point.lat, g.point.lon,
            if (g.color == GateColor.RED) Color.rgb(255, 26, 20) else Color.rgb(26, 107, 255), "Gate ${i + 1}")) }
        pts.firstOrNull()?.let { mv.overlays.add(dot(mv, it.fix.lat, it.fix.lon, Color.rgb(53, 224, 160), "Start")) }
        pts.lastOrNull()?.let { mv.overlays.add(dot(mv, it.fix.lat, it.fix.lon, Color.WHITE, "End")) }

        val all = pts.map { GeoPoint(it.fix.lat, it.fix.lon) } + (course?.gates?.map { GeoPoint(it.point.lat, it.point.lon) } ?: emptyList())
        mv.controller.setZoom(16.0)
        mv.controller.setCenter(all.first())
        mv.addOnFirstLayoutListener { _, _, _, _, _ -> runCatching { mv.zoomToBoundingBox(BoundingBox.fromGeoPoints(all).increaseByScale(1.3f), false, 40) } }
        map = mv
        return mv
    }

    private fun dot(mv: MapView, lat: Double, lon: Double, color: Int, title: String) = Marker(mv).apply {
        position = GeoPoint(lat, lon)
        icon = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color); setStroke(3, Color.BLACK); setSize(30, 30) }
        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        this.title = title
    }

    private fun bandColor(b: Int) = when (b) {
        -1 -> Color.GRAY
        0 -> Color.rgb(53, 224, 160)   // < 15 km/h
        1 -> Color.rgb(140, 230, 90)   // 15-30
        2 -> Color.rgb(245, 220, 40)   // 30-45
        3 -> Color.rgb(255, 160, 40)   // 45-60
        else -> Color.WHITE            // > 60
    }

    override fun onResume() { super.onResume(); Ui.hideSystemBars(this); map?.onResume() }
    override fun onPause() { map?.onPause(); super.onPause() }

    private fun export() = startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE); type = "application/gpx+xml"; putExtra(Intent.EXTRA_TITLE, file.name)
    }, REQ_EXPORT)

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != REQ_EXPORT || resultCode != RESULT_OK) return
        runCatching { contentResolver.openOutputStream(uri)!!.use { it.write(Gpx.writeRun(run!!, course).toByteArray()) } }
            .onSuccess { Toast.makeText(this, "Exported", Toast.LENGTH_SHORT).show() }
            .onFailure { Toast.makeText(this, "Export failed: ${it.message}", Toast.LENGTH_LONG).show() }
    }

    private fun confirmDelete() = AlertDialog.Builder(this).setTitle("Delete this run?")
        .setPositiveButton("DELETE") { _, _ -> file.delete(); finish() }
        .setNegativeButton("CANCEL", null).show()

    companion object {
        const val EXTRA_FILE = "file"
        private const val REQ_EXPORT = 31
    }
}
