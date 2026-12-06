package com.skigatehud.app.gps

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.ScrollView
import android.widget.TextView
import com.skigatehud.app.Ui
import com.skigatehud.app.ui.Style
import com.skigatehud.core.gps.GpsAction
import com.skigatehud.core.gps.GpsCause
import com.skigatehud.core.gps.GpsDiagnosis
import com.skigatehud.core.gps.LocationPermission
import java.util.Locale
import kotlin.math.abs

/** Shows why GPS is (not) working, with the raw facts, and offers the one action that helps. */
object GpsUi {

    fun level(d: GpsDiagnosis): Style.Level = when (d.cause) {
        GpsCause.GOOD -> Style.Level.OK
        GpsCause.FAIR, GpsCause.STARTING, GpsCause.WEAK_SIGNAL -> Style.Level.LIMITED
        else -> Style.Level.NONE
    }

    fun actionLabel(a: GpsAction): String? = when (a) {
        GpsAction.GRANT_PERMISSION -> "Allow location"
        GpsAction.GRANT_PRECISE -> "Allow precise location"
        GpsAction.OPEN_LOCATION_SETTINGS -> "Open location settings"
        else -> null
    }

    fun act(a: Activity, action: GpsAction) {
        when (action) {
            GpsAction.GRANT_PERMISSION -> Ui.requestLocation(a)
            GpsAction.GRANT_PRECISE -> {
                // Android 12+ shows the "change to precise" dialog for this request. If the user
                // refused before, Android may not show it again: then app settings is the way.
                Ui.requestLocation(a)
                a.window.decorView.postDelayed({
                    if (LocationHub.permission(a) == LocationPermission.APPROXIMATE && !a.isFinishing) {
                        AlertDialog.Builder(a).setTitle("Precise location")
                            .setMessage("If no dialog appeared, open the app's settings → Permissions → Location and turn on “Use precise location”.")
                            .setPositiveButton("Open app settings") { _, _ ->
                                a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.packageName, null)))
                            }.setNegativeButton("Close", null).show()
                    }
                }, 1500)
            }
            GpsAction.OPEN_LOCATION_SETTINGS -> a.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            else -> Unit
        }
    }

    /** The full facts behind the diagnosis, for the dialog and logcat. */
    fun facts(a: Activity): String {
        val e = LocationHub.environment(a)
        fun fix(f: com.skigatehud.core.gps.GpsFix?): String = f?.let {
            String.format(Locale.US, "%.5f°%s %.5f°%s ±%s m · %s · %.0f s ago", abs(it.lat), if (it.lat >= 0) "N" else "S",
                abs(it.lon), if (it.lon >= 0) "E" else "W", it.accuracyM?.let { acc -> "%.0f".format(Locale.US, acc) } ?: "?",
                it.source, (e.nowNanos - it.elapsedNanos) / 1e9)
        } ?: "none"
        return buildString {
            appendLine("Permission        ${e.permission.name.lowercase()}")
            appendLine("Location setting  ${when (e.locationEnabled) { true -> "on"; false -> "OFF"; null -> "unknown" }}")
            appendLine("GNSS hardware     ${if (e.gnssHardware) "yes" else "not reported"}")
            appendLine("Providers         ${e.providers.joinToString { if (it in e.enabledProviders) it else "$it (off)" }.ifEmpty { "none" }}")
            appendLine("Listening on      ${LocationHub.activeProvider ?: "nothing"}")
            appendLine("Searching for     ${e.searchingS?.let { "%.0f s".format(Locale.US, it) } ?: "-"}")
            appendLine("Satellites        ${e.satellites?.let { s -> "${s.used} used / ${s.visible} in view" + (s.bestCn0DbHz?.let { " · best %.0f dB-Hz".format(Locale.US, it) } ?: "") } ?: "no data"}")
            appendLine("Satellite fix     ${fix(e.gpsFix)}")
            append("Network fix       ${fix(e.networkFix)}")
        }
    }

    fun showDialog(a: Activity) {
        val d = LocationHub.diagnosis(a)
        val body = TextView(a).apply {
            val p = Style.dp(a, 20); setPadding(p, Style.dp(a, 8), p, p)
            text = d.detail + "\n\n" + facts(a)
            textSize = 14f; setTextIsSelectable(true)
            typeface = android.graphics.Typeface.MONOSPACE
        }
        val b = AlertDialog.Builder(a).setTitle(d.headline).setView(ScrollView(a).apply { addView(body) })
            .setNegativeButton("Close", null)
        actionLabel(d.action)?.let { label -> b.setPositiveButton(label) { _, _ -> act(a, d.action) } }
        b.show()
    }
}
