package com.skigatehud.app.cam

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.google.ar.core.ArCoreApk
import com.skigatehud.app.gps.LocationHub
import java.util.Locale

/**
 * What this device's cameras and AR stack offer, checked at runtime with standard Android APIs.
 * Nothing here is XREAL-specific: the XREAL SDK has no API for the Beam Pro's own cameras
 * (see docs/CAMERA_AR_FEASIBILITY.md).
 */
object CameraDiagnostics {

    data class CameraInfo(
        val id: String, val facing: String, val focalMm: Double?, val sensorWmm: Double?, val sensorHmm: Double?,
        val orientation: Int?, val level: String, val logicalMulti: Boolean, val physicalIds: Set<String>,
    ) {
        fun line(): String = String.format(Locale.US, "id %s %s · f=%s mm · sensor %s · %s%s", id, facing,
            focalMm?.let { String.format(Locale.US, "%.2f", it) } ?: "?",
            if (sensorWmm != null && sensorHmm != null) String.format(Locale.US, "%.2f×%.2f mm", sensorWmm, sensorHmm) else "?",
            level, if (logicalMulti) " · LOGICAL multi-camera of ${physicalIds.joinToString()}" else "")
    }

    fun cameras(ctx: Context): List<CameraInfo> {
        val cm = ctx.getSystemService(CameraManager::class.java) ?: return emptyList()
        return try {
            cm.cameraIdList.map { id ->
                val c = cm.getCameraCharacteristics(id)
                val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
                val logical = caps.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
                CameraInfo(
                    id = id,
                    facing = when (c.get(CameraCharacteristics.LENS_FACING)) {
                        CameraMetadata.LENS_FACING_BACK -> "BACK"; CameraMetadata.LENS_FACING_FRONT -> "FRONT"
                        CameraMetadata.LENS_FACING_EXTERNAL -> "EXTERNAL"; else -> "?"
                    },
                    focalMm = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()?.toDouble(),
                    sensorWmm = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width?.toDouble(),
                    sensorHmm = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.height?.toDouble(),
                    orientation = c.get(CameraCharacteristics.SENSOR_ORIENTATION),
                    level = when (c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
                        else -> "?"
                    },
                    logicalMulti = logical,
                    physicalIds = if (logical) c.physicalCameraIds else emptySet(),
                )
            }
        } catch (e: Exception) {
            Log.w(LocationHub.TAG, "camera list failed", e); emptyList()
        }
    }

    /** True if a device-admin policy blocks all cameras (then no app can open one). */
    fun cameraDisabledByPolicy(ctx: Context): Boolean =
        runCatching { ctx.getSystemService(DevicePolicyManager::class.java)?.getCameraDisabled(null) == true }.getOrDefault(false)

    fun hasCameraFeature(ctx: Context) = ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

    @Volatile private var arCache: ArCoreApk.Availability? = null
    @Volatile private var arCheckedAt = 0L

    /**
     * ARCore support as Google Play Services for AR reports it on THIS device. Only a check: no AR
     * session is started. May be UNKNOWN_CHECKING at first; call again later.
     */
    fun arCore(ctx: Context): String {
        // Robolectric's fake service binding hands ARCore a null binder; real devices don't.
        if (Build.FINGERPRINT == "robolectric") return "not checked (JVM test)"
        val now = SystemClock.elapsedRealtime()
        val cached = arCache
        val a = if (cached != null && (!cached.isTransient || now - arCheckedAt < 2000)) cached
        else runCatching { ArCoreApk.getInstance().checkAvailability(ctx) }
            .onFailure { Log.w(LocationHub.TAG, "ARCore check failed", it) }.getOrNull()
            .also { arCheckedAt = now }
        arCache = a
        return when {
            a == null -> "check failed"
            a.isSupported -> "$a → 6DoF camera tracking possible (not used yet)"
            a.isUnsupported -> "$a → no 6DoF camera tracking on this device"
            a.isTransient -> "$a (checking…)"
            else -> "$a → could not determine (Google Play Services for AR missing?)"
        }
    }

    fun report(ctx: Context): String = buildString {
        val cams = cameras(ctx)
        val back = cams.count { it.facing == "BACK" }
        appendLine("Cameras (Camera2)        ${cams.size} · back ${back}${if (cameraDisabledByPolicy(ctx)) " · DISABLED BY DEVICE POLICY" else ""}")
        cams.forEach { appendLine("  ${it.line()}") }
        append("ARCore                   ${arCore(ctx)}")
    }
}
