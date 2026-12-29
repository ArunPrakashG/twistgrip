package com.arunprakashg.pitwall.surfaces

import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.ui.records.NewRecord
import com.arunprakashg.pitwall.ui.records.RecordText
import com.arunprakashg.pitwall.data.Units
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.arunprakashg.pitwall.R
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.ui.MainActivity
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.logbook.rideTitleAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The ride as a Live Update: promoted to the status bar chip and the top of the shade on Android 16,
 * an ordinary ongoing notification before that. Ride time is a system chronometer, which is also
 * what the chip shows, so the text only changes with distance and fuel.
 */
object RideNotification {
    const val CHANNEL_RIDE = "ride"
    const val CHANNEL_SAVED = "ride_saved"
    const val RIDE_ID = 2
    const val SAVED_ID = 3

    fun createChannels(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_RIDE, "Ride in progress", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
                NotificationChannel(CHANNEL_SAVED, "Ride saved", NotificationManager.IMPORTANCE_LOW),
            ),
        )
    }

    internal fun update(context: Context, s: Snapshot, old: Snapshot?) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!s.riding) {
            if (old?.riding == true) nm.cancel(RIDE_ID)
            return
        }
        val title = if (s.demo) "Demo ride" else rideTitleAt(s.rideStartMs)
        val n = NotificationCompat.Builder(context, CHANNEL_RIDE)
            .setSmallIcon(R.drawable.ic_stat_pitwall)
            .setContentTitle(title)
            .setContentText(rideLine(s))
            .setSubText("Riding · since ${hhmm(s.rideStartMs)}")
            .setWhen(s.rideStartMs)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            // Fuel left, as a bar under the text; the status-bar chip is the ride-time chronometer.
            .apply {
                s.fuelPct?.let { setProgress(100, it.coerceIn(0, 100), false) }
                if (s.barsOf > 0) s.fuelBars?.let { setProgress(s.barsOf, it.coerceIn(0, s.barsOf), false) }
            }
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setRequestPromotedOngoing(true)
            .setContentIntent(DeepLink.pending(context, DeepLink.COCKPIT))
            .addAction(0, "Mark spot", action(context, ACTION_MARK_SPOT))
            .addAction(0, if (s.muted) "Unmute alerts" else "Mute alerts", action(context, ACTION_MUTE))
            .build()
        nm.notify(RIDE_ID, n)
    }

    /** "Ride saved · Evening ride", with View ride and Share; or "New record: longest ride, 146.9 km" when [record] is set. */
    internal suspend fun saved(context: Context, rideId: Long, record: NewRecord? = null) {
        val r = PitwallDb.get(context).rides().get(rideId) ?: return
        val minutes = (r.durationS / 60).coerceAtLeast(1)
        val title = if (r.origin == RideOrigin.DEMO) "Demo ride" else com.arunprakashg.pitwall.ui.logbook.rideTitle(r)
        val cost = runCatching { FuelCost.of(context, r).costRs }.getOrNull()
        val n = NotificationCompat.Builder(context, CHANNEL_SAVED)
            .setSmallIcon(R.drawable.ic_stat_pitwall)
            .setContentTitle(record?.let { "New record: ${it.kind.label.lowercase(Locale.UK)}, ${RecordText.value(it.kind, it.value)} ${RecordText.unit(it.kind, it.value)}" } ?: "Ride saved · $title")
            .setContentText(Units.also { it.load(context) }
            .let { "%.1f %s in %d min · average %d %s".format(Units.dist(r.distanceKm), Units.distUnit, minutes, Units.speed(RideMath.averageKmh(r)), Units.speedUnit) } + (cost?.let { " · ${CostText.about(it)}" } ?: ""))
            .setAutoCancel(true)
            .setContentIntent(DeepLink.pending(context, if (record != null) DeepLink.record(rideId) else DeepLink.ride(rideId)))
            .addAction(0, "View ride", DeepLink.pending(context, DeepLink.ride(rideId)))
            .addAction(0, "Share", DeepLink.pending(context, DeepLink.share(rideId)))
            .build()
        context.getSystemService(NotificationManager::class.java).notify(SAVED_ID, n)
    }

    private fun action(context: Context, what: String): PendingIntent = PendingIntent.getBroadcast(
        context, what.hashCode(), Intent(context, RideActions::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun hhmm(ms: Long) = Clock.time(ms)

    const val ACTION_MARK_SPOT = "com.arunprakashg.pitwall.MARK_SPOT"
    const val ACTION_MUTE = "com.arunprakashg.pitwall.MUTE_ALERTS"
}

/** The ride notification's buttons. */
class RideActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            RideNotification.ACTION_MARK_SPOT -> Recorder.markSpot()
            RideNotification.ACTION_MUTE -> Watch.muted = !Watch.muted
            else -> return
        }
        Surfaces.refreshNow(context)
    }
}

/** Opens a screen of the app from outside it: a notification, a widget or the watch. */
object DeepLink {
    const val EXTRA_ROUTE = "com.arunprakashg.pitwall.ROUTE"
    const val COCKPIT = "Cockpit"
    const val FUEL = "Fuel"
    const val FIND_BIKE = "FindBike"
    const val GARAGE = "Garage"
    const val HEALTH = "Health"
    const val CAMERA = "ActionCamera"
    fun ride(id: Long) = "RideDetail:$id"
    fun share(id: Long) = "Share:$id"
    fun record(rideId: Long) = "NewRecord:$rideId"
    fun document(id: String) = "Document:$id"
    fun crash(uuid: String) = "Crash:$uuid"

    fun intent(context: Context, route: String): Intent = Intent(context, MainActivity::class.java)
        .setAction(Intent.ACTION_VIEW)
        .putExtra(EXTRA_ROUTE, route)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun pending(context: Context, route: String): PendingIntent = PendingIntent.getActivity(
        context, route.hashCode(), intent(context, route), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
