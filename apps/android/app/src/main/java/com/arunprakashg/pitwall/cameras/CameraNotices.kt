package com.arunprakashg.pitwall.cameras

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.arunprakashg.pitwall.R
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.surfaces.DeepLink

/** What [CameraRide] says outside the app, and the alarm that wakes it when a wait is over. */
internal object CameraNotices {
    private const val TAG = "CameraNotices"
    private const val CHANNEL = "camera_wait"
    internal const val WAIT_ID = 5
    internal const val TOLD_ID = 6
    internal const val ACTION_STOP = "com.arunprakashg.pitwall.CAMERA_STOP_NOW"
    internal const val ACTION_KEEP = "com.arunprakashg.pitwall.CAMERA_KEEP"
    internal const val ACTION_DUE = "com.arunprakashg.pitwall.CAMERA_DUE"

    private val onAlarm = AlarmManager.OnAlarmListener { CameraRide.onAlarm() }
    private var shownMin = 0L

    /** The ride is over and the camera stops in [leftMs]. Only posted again when the minutes change. */
    fun waiting(context: Context, leftMs: Long) {
        val min = (leftMs + 59_999) / 60_000
        if (min == shownMin) return
        shownMin = min
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Camera about to stop", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pitwall)
            .setContentTitle("Camera stops in $min min")
            .setContentText("Your ride is over. It carries on if you ride again.")
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(leftMs + 60_000)   // never outlives the wait, even if the app does not
            .setContentIntent(DeepLink.pending(context, DeepLink.CAMERA))
            .addAction(0, "Stop now", broadcast(context, ACTION_STOP))
            .addAction(0, "Keep recording", broadcast(context, ACTION_KEEP))
            .build()
        runCatching { nm.notify(WAIT_ID, n) }.onFailure { BikeLog.w(TAG, "wait notice: $it") }
    }

    fun waitOver(context: Context) {
        if (shownMin == 0L) return
        shownMin = 0L
        context.getSystemService(NotificationManager::class.java).cancel(WAIT_ID)
    }

    fun tell(context: Context, title: String, text: String) {
        Watch.start(context)   // makes the channel
        val n = NotificationCompat.Builder(context, Watch.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pitwall)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(DeepLink.pending(context, DeepLink.CAMERA))
            .setAutoCancel(true)
            .build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(TOLD_ID, n) }.onFailure { BikeLog.w(TAG, "notice: $it") }
    }

    /**
     * Wakes the app at [atMs], or not at all when null. Android 14 gives an app's own listener an exact time without
     * a permission; before that this is a few minutes loose, and only matters when the camera is quiet and the phone asleep.
     */
    fun alarm(context: Context, atMs: Long?) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val due = broadcast(context, ACTION_DUE)
        am.cancel(onAlarm)
        am.cancel(due)
        if (atMs == null) return
        runCatching {
            if (Build.VERSION.SDK_INT >= 34) am.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, atMs, TAG, onAlarm, Handler(Looper.getMainLooper()))
            else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, atMs, due)
        }.onFailure { BikeLog.w(TAG, "alarm: $it") }
    }

    private fun broadcast(context: Context, what: String): PendingIntent = PendingIntent.getBroadcast(
        context, what.hashCode(), Intent(context, CameraActions::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE,
    )
}

/** The waiting camera's notification buttons, and its alarm before Android 14. */
class CameraActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            CameraNotices.ACTION_STOP -> CameraRide.stopNow()
            CameraNotices.ACTION_KEEP -> CameraRide.keepRecording()
            CameraNotices.ACTION_DUE -> CameraRide.onAlarm()
        }
    }
}
