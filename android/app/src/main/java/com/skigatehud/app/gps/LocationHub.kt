package com.skigatehud.app.gps

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.skigatehud.core.gps.FixSource
import com.skigatehud.core.gps.GpsDiagnosis
import com.skigatehud.core.gps.GpsEnvironment
import com.skigatehud.core.gps.GpsFix
import com.skigatehud.core.gps.LocationPermission
import com.skigatehud.core.gps.GpsQuality
import com.skigatehud.core.gps.GpsQualityReport
import com.skigatehud.core.gps.RecordedRun
import com.skigatehud.core.gps.RunRecorder
import com.skigatehud.core.gps.SatelliteInfo

/**
 * Single owner of real location data. Screens and the recording service
 * [acquire] it while they need fixes; it listens to Android's LocationManager
 * (no Google Play services needed) only while someone holds it.
 * All methods run on the main thread.
 */
object LocationHub {
    const val TAG = "SkiGateHud"
    private const val MIN_INTERVAL_MS = 1000L

    fun interface Listener { fun onLocationUpdate() }

    private val listeners = LinkedHashSet<Listener>()
    private val holders = HashSet<Any>()
    private var lm: LocationManager? = null
    private val main = Handler(Looper.getMainLooper())

    var recorder = RunRecorder()
        private set
    var lastFix: GpsFix? = null
        private set
    var satellites: SatelliteInfo? = null
        private set
    /** Provider in use: "gps", "fused" or "network"; null when not listening. */
    var activeProvider: String? = null
        private set
    var hasGnssReceiver = true
        private set
    /** Last Wi-Fi/cell (network) fix: shown as approximate location only, never recorded. */
    var networkFix: GpsFix? = null
        private set
    /** When the satellite provider started listening (elapsedRealtimeNanos), for the diagnosis. */
    private var gpsStartNanos: Long? = null
    private var networkListening = false

    fun addListener(l: Listener) { listeners += l }
    fun removeListener(l: Listener) { listeners -= l }
    private fun notifyListeners() = listeners.toList().forEach { it.onLocationUpdate() }

    fun hasPermission(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun quality(): GpsQualityReport = GpsQuality.classify(lastFix, SystemClock.elapsedRealtimeNanos(), hasGnssReceiver)

    fun permission(ctx: Context): LocationPermission = when {
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED -> LocationPermission.PRECISE
        ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED -> LocationPermission.APPROXIMATE
        else -> LocationPermission.NONE
    }

    /** Everything known about location right now, for [GpsDiagnosis]. */
    fun environment(ctx: Context): GpsEnvironment {
        val m = ctx.getSystemService(LocationManager::class.java)
        val caps = capabilities(ctx)
        val now = SystemClock.elapsedRealtimeNanos()
        return GpsEnvironment(
            permission = permission(ctx),
            locationEnabled = m?.let { runCatching { it.isLocationEnabled }.getOrNull() },
            gnssHardware = caps.gpsFeature,
            providers = caps.providers,
            enabledProviders = caps.providers.filter { p -> runCatching { m?.isProviderEnabled(p) == true }.getOrDefault(false) },
            searchingS = gpsStartNanos?.let { (now - it) / 1e9 },
            satellites = satellites,
            gpsFix = lastFix,
            networkFix = networkFix,
            nowNanos = now,
        )
    }

    fun diagnosis(ctx: Context): GpsDiagnosis = GpsDiagnosis.of(environment(ctx))

    /** The best position to show on a map: a current satellite fix, else a recent network fix (approximate). */
    fun displayFix(): GpsFix? {
        val now = SystemClock.elapsedRealtimeNanos()
        val g = lastFix?.takeIf { (now - it.elapsedNanos) / 1e9 < 30 }
        val n = networkFix?.takeIf { (now - it.elapsedNanos) / 1e9 < 120 }
        return g ?: n ?: lastFix
    }

    /** What this device offers, for the Device check screen and provider choice. */
    data class Capabilities(val gpsFeature: Boolean, val providers: List<String>, val gpsProviderPresent: Boolean)

    fun capabilities(ctx: Context): Capabilities {
        val m = ctx.getSystemService(LocationManager::class.java)
        val providers = m?.allProviders.orEmpty()
        return Capabilities(
            ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS),
            providers, LocationManager.GPS_PROVIDER in providers,
        )
    }

    /** Start listening for [owner]. Returns false if permission is missing or no provider exists. */
    fun acquire(ctx: Context, owner: Any): Boolean {
        if (!hasPermission(ctx)) return false
        holders += owner
        if (lm == null) start(ctx.applicationContext)
        return activeProvider != null
    }

    fun release(owner: Any) {
        holders -= owner
        if (holders.isEmpty()) stop()
    }

    @Suppress("MissingPermission") // checked in acquire()
    private fun start(app: Context) {
        val m = app.getSystemService(LocationManager::class.java) ?: return
        val caps = capabilities(app)
        hasGnssReceiver = caps.gpsFeature || caps.gpsProviderPresent
        val provider = when {
            caps.gpsProviderPresent -> LocationManager.GPS_PROVIDER
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocationManager.FUSED_PROVIDER in caps.providers -> LocationManager.FUSED_PROVIDER
            LocationManager.NETWORK_PROVIDER in caps.providers -> LocationManager.NETWORK_PROVIDER
            else -> null
        }
        lm = m
        activeProvider = provider
        if (provider == null) { Log.w(TAG, "No location provider available"); notifyListeners(); return }
        try {
            m.requestLocationUpdates(provider, MIN_INTERVAL_MS, 0f, locationListener, Looper.getMainLooper())
            if (provider == LocationManager.GPS_PROVIDER) { m.registerGnssStatusCallback(gnssCallback, main); gpsStartNanos = SystemClock.elapsedRealtimeNanos() }
        } catch (e: SecurityException) {
            Log.w(TAG, "Location permission revoked", e); activeProvider = null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Provider $provider unavailable", e); activeProvider = null
        }
        // Also listen to network location when the main provider is satellite-based, so the app
        // can show an approximate position (labelled) while GPS is still searching or blocked.
        if (provider != LocationManager.NETWORK_PROVIDER && LocationManager.NETWORK_PROVIDER in caps.providers) {
            try {
                m.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 0f, networkListener, Looper.getMainLooper())
                networkListening = true
            } catch (e: Exception) { Log.w(TAG, "network location unavailable: ${e.message}") }
        }
        Log.i(TAG, "location: listening on $activeProvider (gnssFeature=${caps.gpsFeature}, providers=${caps.providers})")
        main.post(ticker)
        notifyListeners()
    }

    private fun stop() {
        lm?.let { m ->
            runCatching { m.removeUpdates(locationListener) }
            if (networkListening) runCatching { m.removeUpdates(networkListener) }
            runCatching { m.unregisterGnssStatusCallback(gnssCallback) }
        }
        lm = null; activeProvider = null; satellites = null; gpsStartNanos = null; networkListening = false
        main.removeCallbacks(ticker)
    }

    /** Refresh listeners every 500 ms so time and fix age update between fixes. */
    private val ticker = object : Runnable {
        override fun run() { notifyListeners(); if (lm != null) main.postDelayed(this, 500) }
    }

    private val locationListener = LocationListener { loc -> onLocation(loc) }
    private val networkListener = LocationListener { loc ->
        networkFix = loc.toFix(LocationManager.NETWORK_PROVIDER, SystemClock.elapsedRealtimeNanos())
        notifyListeners()
    }

    /** Entry point for a fix (also used by tests). */
    fun onLocation(loc: Location) {
        val fix = loc.toFix(activeProvider, SystemClock.elapsedRealtimeNanos())
        lastFix = fix
        recorder.onFix(fix)
        notifyListeners()
    }

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            var best: Double? = null
            for (i in 0 until status.satelliteCount) {
                if (status.usedInFix(i)) used++
                val c = status.getCn0DbHz(i).toDouble()
                if (c > 0 && (best == null || c > best)) best = c
            }
            satellites = SatelliteInfo(used, status.satelliteCount, best)
        }
    }

    // ---- recording ----

    fun startRecording() { recorder.start(SystemClock.elapsedRealtimeNanos(), System.currentTimeMillis()); notifyListeners() }
    fun pauseRecording() { recorder.pause(SystemClock.elapsedRealtimeNanos()); notifyListeners() }
    fun resumeRecording() { recorder.resume(SystemClock.elapsedRealtimeNanos()); notifyListeners() }
    fun stopRecording(name: String, courseName: String?, hill: String? = null): RecordedRun {
        val run = recorder.stop(SystemClock.elapsedRealtimeNanos(), name, courseName, hill)
        notifyListeners()
        return run
    }

    /** For tests: forget state. */
    fun resetForTest() { stop(); holders.clear(); listeners.clear(); lastFix = null; networkFix = null; satellites = null; hasGnssReceiver = true; recorder = RunRecorder() }
}

/**
 * Copies an android.location.Location into the JVM-testable [GpsFix].
 * [receivedNanos] (SystemClock.elapsedRealtimeNanos at delivery) replaces the fix's own
 * monotonic timestamp when that one is missing or impossible (in the future); some GNSS HALs,
 * including the Android emulator's, report wall-clock time there, which would break the
 * fix-age / STALE check and the speed estimator.
 */
fun Location.toFix(provider: String?, receivedNanos: Long): GpsFix {
    val mock = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) isMock else @Suppress("DEPRECATION") isFromMockProvider
    val source = when {
        mock -> FixSource.EXTERNAL
        provider == LocationManager.NETWORK_PROVIDER || this.provider == LocationManager.NETWORK_PROVIDER -> FixSource.NETWORK
        provider == "fused" -> FixSource.FUSED
        else -> FixSource.GPS
    }
    return GpsFix(
        timeMs = time,
        elapsedNanos = elapsedRealtimeNanos.takeIf { it in 1..(receivedNanos + 1_000_000_000L) } ?: receivedNanos,
        lat = latitude, lon = longitude,
        altitudeM = if (hasAltitude()) altitude else null,
        accuracyM = if (hasAccuracy()) accuracy.toDouble() else null,
        verticalAccuracyM = if (hasVerticalAccuracy()) verticalAccuracyMeters.toDouble() else null,
        speedMps = if (hasSpeed()) speed.toDouble() else null,
        speedAccuracyMps = if (hasSpeedAccuracy()) speedAccuracyMetersPerSecond.toDouble() else null,
        bearingDeg = if (hasBearing()) bearing.toDouble() else null,
        source = source,
    )
}
