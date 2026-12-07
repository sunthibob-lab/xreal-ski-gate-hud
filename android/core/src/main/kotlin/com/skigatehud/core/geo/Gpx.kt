package com.skigatehud.core.geo

import com.skigatehud.core.GateColor
import com.skigatehud.core.gps.FixSource
import com.skigatehud.core.gps.GpsFix
import com.skigatehud.core.gps.RecordedRun
import com.skigatehud.core.gps.SpeedSource
import com.skigatehud.core.gps.TrackPoint
import org.w3c.dom.Element
import java.io.InputStream
import java.time.Instant
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** Contents of a GPX file: a recorded run (trk), a gate course (wpt), or both. */
data class GpxContent(val run: RecordedRun?, val course: GeoCourse?)

/**
 * GPX 1.1 reader/writer. Runs are written as tracks (one trkseg per recording
 * segment) and courses as waypoints, so both open in any GPS or mapping tool.
 * Accuracy, speed and gate width go into a private extension namespace.
 */
object Gpx {
    const val NS_GPX = "http://www.topografix.com/GPX/1/1"
    const val NS_EXT = "https://github.com/sunthibob-lab/xreal-ski-gate-hud/gpx/1"

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun num(v: Double, digits: Int) = String.format(Locale.US, "%.${digits}f", v)
    private fun iso(ms: Long) = Instant.ofEpochMilli(ms).toString()

    private fun header(sb: StringBuilder, name: String, timeMs: Long?, ext: String = "") {
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"XREAL Ski Gate HUD\" xmlns=\"$NS_GPX\" xmlns:sgh=\"$NS_EXT\">\n")
        sb.append("  <metadata><name>${esc(name)}</name>")
        if (timeMs != null) sb.append("<time>${iso(timeMs)}</time>")
        if (ext.isNotEmpty()) sb.append("<extensions>$ext</extensions>")
        sb.append("</metadata>\n")
    }

    private fun waypoints(sb: StringBuilder, course: GeoCourse) {
        course.gates.forEachIndexed { i, g ->
            sb.append("  <wpt lat=\"${num(g.point.lat, 7)}\" lon=\"${num(g.point.lon, 7)}\">")
            g.point.altM?.let { sb.append("<ele>${num(it, 1)}</ele>") }
            // <cmt> is human-readable for other GPS tools; the extensions are what this app reads back.
            sb.append("<name>G${i + 1}</name><cmt>${esc(g.describe())}</cmt><type>${g.color.name}</type>")
            sb.append("<extensions><sgh:width>${num(g.widthM, 2)}</sgh:width><sgh:source>${g.source.name}</sgh:source>")
            g.survey?.let { v -> sb.append("<sgh:survey n=\"${v.samples}\" acc=\"${num(v.accuracyM, 2)}\" spread=\"${num(v.spreadM, 2)}\" time=\"${iso(v.timeMs)}\" dur=\"${num(v.durationS, 1)}\"/>") }
            sb.append("</extensions></wpt>\n")
        }
    }

    fun writeCourse(course: GeoCourse): String {
        val sb = StringBuilder()
        header(sb, course.name, null, buildString {
            append("<sgh:kind>course</sgh:kind>")
            course.hill?.let { append("<sgh:hill>${esc(it)}</sgh:hill>") }
            course.slopeDeg?.let { append("<sgh:slope>${num(it, 1)}</sgh:slope>") }
            if (course.firstBlue) append("<sgh:firstBlue>true</sgh:firstBlue>")
            course.start?.let { append(point("start", it)) }
            course.finish?.let { append(point("finish", it)) }
        })
        waypoints(sb, course)
        if (course.route.size >= 2) {
            sb.append("  <rte><name>Course line</name>\n")
            for (p in course.route) {
                sb.append("    <rtept lat=\"${num(p.lat, 7)}\" lon=\"${num(p.lon, 7)}\">")
                p.altM?.let { sb.append("<ele>${num(it, 1)}</ele>") }
                sb.append("</rtept>\n")
            }
            sb.append("  </rte>\n")
        }
        sb.append("</gpx>\n")
        return sb.toString()
    }

    private fun point(tag: String, p: GeoPoint) =
        "<sgh:$tag lat=\"${num(p.lat, 7)}\" lon=\"${num(p.lon, 7)}\"" + (p.altM?.let { " ele=\"${num(it, 1)}\"" } ?: "") + "/>"

    private fun readPoint(ext: Element?, tag: String): GeoPoint? {
        val e = ext?.let { children(it, tag).firstOrNull() } ?: return null
        val lat = e.getAttribute("lat").toDoubleOrNull() ?: return null
        val lon = e.getAttribute("lon").toDoubleOrNull() ?: return null
        return GeoPoint(lat, lon, e.getAttribute("ele").toDoubleOrNull())
    }

    fun writeRun(run: RecordedRun, course: GeoCourse? = null): String {
        val sb = StringBuilder()
        val ext = buildString {
            append("<sgh:kind>run</sgh:kind>")
            run.activeSeconds?.let { append("<sgh:activeSeconds>${num(it, 2)}</sgh:activeSeconds>") }
            run.courseName?.let { append("<sgh:course>${esc(it)}</sgh:course>") }
            run.hill?.let { append("<sgh:hill>${esc(it)}</sgh:hill>") }
        }
        header(sb, run.name, run.startTimeMs, ext)
        if (course != null) waypoints(sb, course)
        sb.append("  <trk><name>${esc(run.name)}</name>\n")
        for ((_, seg) in run.points.groupBy { it.segment }.toSortedMap()) {
            sb.append("    <trkseg>\n")
            for (p in seg) {
                val f = p.fix
                sb.append("      <trkpt lat=\"${num(f.lat, 7)}\" lon=\"${num(f.lon, 7)}\">")
                f.altitudeM?.let { sb.append("<ele>${num(it, 1)}</ele>") }
                sb.append("<time>${iso(f.timeMs)}</time><extensions>")
                f.accuracyM?.let { sb.append("<sgh:acc>${num(it, 1)}</sgh:acc>") }
                f.verticalAccuracyM?.let { sb.append("<sgh:vacc>${num(it, 1)}</sgh:vacc>") }
                f.speedMps?.let { sb.append("<sgh:gpsSpeed>${num(it, 2)}</sgh:gpsSpeed>") }
                f.speedAccuracyMps?.let { sb.append("<sgh:sacc>${num(it, 2)}</sgh:sacc>") }
                f.bearingDeg?.let { sb.append("<sgh:bearing>${num(it, 1)}</sgh:bearing>") }
                p.speedMps?.let { sb.append("<sgh:speed>${num(it, 2)}</sgh:speed><sgh:speedSrc>${p.speedSource.name}</sgh:speedSrc>") }
                sb.append("<sgh:src>${f.source.name}</sgh:src><sgh:mono>${f.elapsedNanos}</sgh:mono>")
                sb.append("</extensions></trkpt>\n")
            }
            sb.append("    </trkseg>\n")
        }
        sb.append("  </trk>\n</gpx>\n")
        return sb.toString()
    }

    fun read(input: InputStream, fallbackName: String = "Imported"): GpxContent {
        val f = DocumentBuilderFactory.newInstance()
        f.isNamespaceAware = true
        // No DTDs or external entities in untrusted files (XXE).
        for ((feature, value) in listOf(
            "http://apache.org/xml/features/disallow-doctype-decl" to true,
            "http://xml.org/sax/features/external-general-entities" to false,
            "http://xml.org/sax/features/external-parameter-entities" to false,
        )) runCatching { f.setFeature(feature, value) }
        runCatching { f.isExpandEntityReferences = false }
        val doc = f.newDocumentBuilder().parse(input)
        val root = doc.documentElement
        require(root.localName == "gpx") { "Not a GPX file" }

        val meta = children(root, "metadata").firstOrNull()
        val name = meta?.let { text(it, "name") } ?: fallbackName
        val metaTime = meta?.let { text(it, "time") }?.let { parseTime(it) }
        val metaExt = meta?.let { children(it, "extensions").firstOrNull() }

        val wpts = children(root, "wpt")
        val course = if (wpts.isEmpty()) null else GeoCourse(
            metaExt?.let { text(it, "course") } ?: name,
            wpts.map { w ->
                val ext = children(w, "extensions").firstOrNull()
                GeoGate(
                    GeoPoint(w.getAttribute("lat").toDouble(), w.getAttribute("lon").toDouble(), text(w, "ele")?.toDoubleOrNull()),
                    runCatching { GateColor.valueOf(text(w, "type") ?: "") }.getOrDefault(GateColor.RED),
                    ext?.let { text(it, "width") }?.toDoubleOrNull() ?: GeoGate.DEFAULT_WIDTH_M,
                ).let { g -> readSource(ext, g) }
            },
            hill = metaExt?.let { text(it, "hill") },
            slopeDeg = metaExt?.let { text(it, "slope") }?.toDoubleOrNull()?.takeIf { it in 0.0..60.0 },
            start = readPoint(metaExt, "start"),
            finish = readPoint(metaExt, "finish"),
            route = children(root, "rte").firstOrNull()?.let { r -> children(r, "rtept").mapNotNull { p ->
                val lat = p.getAttribute("lat").toDoubleOrNull(); val lon = p.getAttribute("lon").toDoubleOrNull()
                if (lat == null || lon == null) null else GeoPoint(lat, lon, text(p, "ele")?.toDoubleOrNull())
            } }.orEmpty(),
            firstBlue = metaExt?.let { text(it, "firstBlue") } == "true",
        ).normalized()

        val points = ArrayList<TrackPoint>()
        var seg = 0
        for (trk in children(root, "trk")) for (ts in children(trk, "trkseg")) {
            val pts = children(ts, "trkpt")
            if (pts.isEmpty()) continue
            for (pt in pts) {
                val ext = children(pt, "extensions").firstOrNull()
                fun e(tag: String) = ext?.let { text(it, tag) }
                val timeMs = text(pt, "time")?.let { parseTime(it) } ?: continue
                val fix = GpsFix(
                    timeMs = timeMs,
                    elapsedNanos = e("mono")?.toLongOrNull() ?: (timeMs * 1_000_000L),
                    lat = pt.getAttribute("lat").toDouble(),
                    lon = pt.getAttribute("lon").toDouble(),
                    altitudeM = text(pt, "ele")?.toDoubleOrNull(),
                    accuracyM = e("acc")?.toDoubleOrNull(),
                    verticalAccuracyM = e("vacc")?.toDoubleOrNull(),
                    speedMps = e("gpsSpeed")?.toDoubleOrNull(),
                    speedAccuracyMps = e("sacc")?.toDoubleOrNull(),
                    bearingDeg = e("bearing")?.toDoubleOrNull(),
                    source = e("src")?.let { runCatching { FixSource.valueOf(it) }.getOrNull() } ?: FixSource.FILE,
                )
                points += TrackPoint(fix, seg, e("speed")?.toDoubleOrNull(),
                    e("speedSrc")?.let { runCatching { SpeedSource.valueOf(it) }.getOrNull() } ?: SpeedSource.NONE)
            }
            seg++
        }
        val run = if (points.isEmpty()) null else RecordedRun(
            name = name,
            startTimeMs = metaTime ?: points.first().fix.timeMs,
            points = points,
            activeSeconds = metaExt?.let { text(it, "activeSeconds") }?.toDoubleOrNull(),
            courseName = metaExt?.let { text(it, "course") },
            hill = metaExt?.let { text(it, "hill") },
        )
        return GpxContent(run, course)
    }

    /** Files from before v5.2 carry no source: their gates stay PLANNED (nothing says they were measured). */
    private fun readSource(ext: Element?, g: GeoGate): GeoGate {
        val src = ext?.let { text(it, "source") }?.let { runCatching { GateSource.valueOf(it) }.getOrNull() } ?: return g
        val sv = ext.let { children(it, "survey").firstOrNull() }?.let { e ->
            val n = e.getAttribute("n").toIntOrNull(); val acc = e.getAttribute("acc").toDoubleOrNull(); val spread = e.getAttribute("spread").toDoubleOrNull()
            if (n == null || acc == null || spread == null) null
            else GateSurvey(n, acc, spread, parseTime(e.getAttribute("time")) ?: 0L, e.getAttribute("dur").toDoubleOrNull() ?: 0.0)
        }
        // A "surveyed" gate without its survey record cannot show an accuracy: treat it as an estimate.
        return if (src == GateSource.SURVEYED && sv == null) g.copy(source = GateSource.MAP_ESTIMATE)
        else g.copy(source = src, survey = if (src == GateSource.SURVEYED) sv else null)
    }

    private fun parseTime(s: String): Long? = runCatching { Instant.parse(s.trim()).toEpochMilli() }.getOrNull()

    private fun children(parent: Element, localName: String): List<Element> {
        val out = ArrayList<Element>()
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i)
            if (n is Element && (n.localName ?: n.nodeName.substringAfter(':')) == localName) out += n
        }
        return out
    }

    private fun text(parent: Element, localName: String): String? =
        children(parent, localName).firstOrNull()?.textContent?.trim()?.takeIf { it.isNotEmpty() }
}
