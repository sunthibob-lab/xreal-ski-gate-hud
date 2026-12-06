package com.skigatehud.app.gps

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import com.skigatehud.app.DashboardActivity
import com.skigatehud.app.R
import com.skigatehud.core.HudFormat
import com.skigatehud.core.gps.RecordingState

/**
 * Keeps GPS recording alive with the screen off (foreground service of type
 * "location"), so the device can stay in a pocket while skiing.
 */
class RecordingService : Service(), LocationHub.Listener {
    private var lastNotify = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.rec_channel), NotificationManager.IMPORTANCE_LOW))
        startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        LocationHub.acquire(this, this)
        LocationHub.addListener(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onDestroy() {
        LocationHub.removeListener(this)
        LocationHub.release(this)
        super.onDestroy()
    }

    override fun onLocationUpdate() {
        if (LocationHub.recorder.state == RecordingState.STOPPED || LocationHub.recorder.state == RecordingState.IDLE) { stopSelf(); return }
        val now = SystemClock.elapsedRealtime()
        if (now - lastNotify > 5000) {
            lastNotify = now
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun buildNotification(): Notification {
        val live = LocationHub.recorder.live(SystemClock.elapsedRealtimeNanos())
        val text = getString(R.string.rec_notification, HudFormat.time(live.elapsedSeconds), live.distanceM / 1000.0,
            if (live.state == RecordingState.PAUSED) getString(R.string.rec_paused) else getString(R.string.rec_recording))
        val open = PendingIntent.getActivity(this, 0, Intent(this, DashboardActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rec)
            .setContentTitle(getString(R.string.rec_title))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val CHANNEL = "recording"
        private const val NOTIFICATION_ID = 7

        fun start(ctx: Context) = ctx.startForegroundService(Intent(ctx, RecordingService::class.java))
        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, RecordingService::class.java))
    }
}
