package com.skigatehud.app.glasses

/**
 * What the AR Preview is doing right now, published by [ArPreviewActivity] for the AR diagnostics
 * page. Only values the app itself computed or Android reported; nothing about the glasses'
 * internals (this app cannot read them). Null fields = not known / AR Preview not opened yet.
 */
object ArStatus {
    data class Snapshot(
        val updatedMs: Long,
        val courseName: String?,
        val viewpointLabel: String?,
        val viewpointLatLon: String?,
        val viewpointFromGps: Boolean,
        val gpsAccuracyM: Double?,
        val groundElevationM: Double?,
        val headingDeg: Double?,
        val pitchDeg: Double,
        val tracking: String,
        val stereo: Boolean,
        val calibrated: Boolean,
        val outputDisplay: String?,
        val gatesTotal: Int,
        val gatesDrawn: Int,
        val gatesInView: Int,
        val hiddenWhileMoving: Boolean,
        val phoneFrames: Long,
        val glassesFrames: Long?,
        val fullScreen: Boolean,
        val method: String = "",
    )

    @Volatile var last: Snapshot? = null
}
