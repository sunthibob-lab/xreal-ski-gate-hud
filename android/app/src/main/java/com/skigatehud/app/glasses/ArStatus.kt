package com.skigatehud.app.glasses

/**
 * What the treadmill view is doing, published once a second by the treadmill screen for the
 * glasses diagnostics page. Only values the app itself counted or Android reported; nothing about
 * the glasses' internals (this app cannot read them). Null = treadmill screen not opened yet.
 */
object ArStatus {
    data class Snapshot(
        val updatedMs: Long,
        val status: String,
        val outputDisplay: String?,
        val fullScreen: Boolean,
        val phoneFrames: Long,
        val glassesFrames: Long?,
        val method: String,
    )

    @Volatile var last: Snapshot? = null
}
