package com.arunprakashg.pitwall.alerts

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.arunprakashg.pitwall.R
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.surfaces.DeepLink

/** [CrashCheck]'s question while the app is not on screen. */
internal object CrashNotice {
    private const val CHANNEL = "crash_check"
    private const val ID = 7
    internal const val ACTION_FINE = "com.arunprakashg.pitwall.CRASH_FINE"
    internal const val ACTION_CAME_OFF = "com.arunprakashg.pitwall.CRASH_CAME_OFF"
    internal const val EXTRA_UUID = "uuid"

    /** Sounds and vibrates once, and stays until it is answered. Alerts muted for the ride keep this one quiet too. */
    fun ask(context: Context, r: CrashRecord, quiet: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Crash check", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 500, 250, 500)
            },
        )
        val text = "A hard knock at ${r.time}, and the bike stopped."
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pitwall)
            .setContentTitle("Did you come off?")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSilent(quiet)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(DeepLink.pending(context, DeepLink.crash(r.uuid)))
            .addAction(0, "I’m fine", broadcast(context, ACTION_FINE, r.uuid))
            .addAction(0, "Yes, I came off", broadcast(context, ACTION_CAME_OFF, r.uuid))
            .build()
        runCatching { nm.notify(r.uuid, ID, n) }.onFailure { BikeLog.w("CrashNotice", "notice: $it") }
    }

    fun done(context: Context, uuid: String) = context.getSystemService(NotificationManager::class.java).cancel(uuid, ID)

    private fun broadcast(context: Context, what: String, uuid: String): PendingIntent = PendingIntent.getBroadcast(
        context, (what + uuid).hashCode(), Intent(context, CrashActions::class.java).setAction(what).putExtra(EXTRA_UUID, uuid), PendingIntent.FLAG_IMMUTABLE,
    )
}

/** The question's two buttons. They answer without opening the app, so they work from the lock screen. */
class CrashActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val uuid = intent.getStringExtra(CrashNotice.EXTRA_UUID) ?: return
        val answer = when (intent.action) {
            CrashNotice.ACTION_FINE -> CrashAnswer.FalseAlarm
            CrashNotice.ACTION_CAME_OFF -> CrashAnswer.CameOff
            else -> return
        }
        val writing = goAsync()
        CrashChecks.answer(context.applicationContext, uuid, answer).invokeOnCompletion { writing.finish() }
    }
}
