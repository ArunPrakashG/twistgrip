package com.arunprakashg.pitwall.wear

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import androidx.wear.tiles.TileService
import com.arunprakashg.pitwall.protocol.WearLink
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the watch knows, all of it from the phone. A ride lives only in memory; the parked state is
 * kept, so the tile can draw it after the watch restarts.
 */
object WearState {
    private const val PREFS = "pitwall_wear"
    private const val CHANNEL = "ride"
    private const val RIDE_NOTIFICATION = 1

    private var lastTileMs = 0L
    private val _ride = MutableStateFlow<WearLink.Ride?>(null)
    private val _parked = MutableStateFlow<WearLink.Parked?>(null)
    val ride: StateFlow<WearLink.Ride?> = _ride.asStateFlow()
    val parked: StateFlow<WearLink.Parked?> = _parked.asStateFlow()

    /** Read the saved parked state once, on start. */
    fun load(context: Context) {
        if (_parked.value != null) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("parked", null)?.let {
            _parked.value = WearLink.decodeParked(it.toByteArray())
        }
    }

    /** A message from the phone. */
    fun onMessage(context: Context, path: String, data: ByteArray) {
        when (path) {
            WearLink.PATH_RIDE -> {
                val r = WearLink.decodeRide(data) ?: return
                val first = _ride.value == null
                _ride.value = r
                if (first) showOngoing(context, r)
                // Tile refreshes are rate limited, so ask for one every ten seconds at most.
                val nowMs = SystemClock.elapsedRealtime()
                if (nowMs - lastTileMs >= 10_000L) { lastTileMs = nowMs; runCatching { TileService.getUpdater(context).requestUpdate(LiveRideTile::class.java) } }
                FaceUpdates.ride(context, r)
            }
            WearLink.PATH_RIDE_END -> {
                _ride.value = null
                runCatching { TileService.getUpdater(context).requestUpdate(LiveRideTile::class.java) }
                context.getSystemService(NotificationManager::class.java).cancel(RIDE_NOTIFICATION)
                FaceUpdates.ride(context, null)
            }
            WearLink.PATH_ALERT -> Haptics.play(context, String(data))
        }
    }

    /** The phone's parked data item changed. */
    fun onParked(context: Context, data: ByteArray) {
        _parked.value = WearLink.decodeParked(data)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("parked", String(data)).apply()
        runCatching { TileService.getUpdater(context).requestUpdate(ParkedTile::class.java) }
        _parked.value?.let { FaceUpdates.fuel(context, it.fuelPct, it.rangeKm, it.miles) }
    }

    fun rideNow(): WearLink.Ride? = _ride.value

    fun parkedNow(context: Context): WearLink.Parked? {
        load(context)
        return _parked.value
    }

    /** The ride on the watch face: ride time ticks there without the app running. */
    private fun showOngoing(context: Context, r: WearLink.Ride) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Ride in progress", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val title = if (r.demo) "Demo ride" else "Riding"
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pitwall)
            .setContentTitle(title)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setContentIntent(open)
        val since = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - r.startMs)
        OngoingActivity.Builder(context, RIDE_NOTIFICATION, builder)
            .setStaticIcon(R.drawable.ic_stat_pitwall)
            .setTouchIntent(open)
            .setStatus(Status.Builder().addTemplate("#time#").addPart("time", Status.StopwatchPart(since)).build())
            .build()
            .apply(context)
        nm.notify(RIDE_NOTIFICATION, builder.build())
    }
}

/** Taps on the wrist, so the rider never has to look. */
object Haptics {
    fun play(context: Context, kind: String) {
        val effect = when (kind) {
            // Two short taps for the indicator, one long tap for low fuel.
            "indicator" -> VibrationEffect.createWaveform(longArrayOf(0, 70, 110, 70), -1)
            // Three long ones for the key: the rider is walking and the phone is in a pocket.
            "walked_away", "key_reminder" -> VibrationEffect.createWaveform(longArrayOf(0, 450, 200, 450, 200, 450), -1)
            "fuel_low" -> VibrationEffect.createOneShot(600, VibrationEffect.DEFAULT_AMPLITUDE)
            else -> VibrationEffect.createOneShot(250, VibrationEffect.DEFAULT_AMPLITUDE)
        }
        context.getSystemService(Vibrator::class.java)?.vibrate(effect)
    }
}

/** The system wakes this when the phone sends a message or changes the parked data item. */
class PhoneListener : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        WearState.onMessage(this, event.path, event.data)
    }

    override fun onDataChanged(events: DataEventBuffer) {
        for (e in events) {
            if (e.type == DataEvent.TYPE_CHANGED && e.dataItem.uri.path == WearLink.PATH_PARKED) {
                e.dataItem.data?.let { WearState.onParked(this, it) }
            }
        }
        events.release()
    }
}
