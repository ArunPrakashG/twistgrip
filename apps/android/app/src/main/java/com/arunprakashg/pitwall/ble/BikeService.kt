package com.arunprakashg.pitwall.ble

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.arunprakashg.pitwall.R
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.alerts.RainCheck
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.cameras.CameraRide
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.surfaces.Surfaces
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import com.arunprakashg.pitwall.ui.MainActivity

/**
 * Foreground service that exists only while the bike is around. Started by [BikePresenceService]
 * when the system sees the bike advertising, or by the Connect button. No wake locks, no scanning,
 * no location unless a ride is being recorded with GPS.
 */
class BikeService : Service(), LocationFgs {
    private lateinit var link: BikeLink
    private lateinit var gps: RideGps
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val main = Handler(Looper.getMainLooper())
    private var fgsTypes = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
    private var lastNotifiedLink: LinkState? = null
    private var lastNotifiedRecording = false
    private var switchedOn = false

    /** Presence left the service up for "Got your key?"; that wait is over. */
    private val keyWatchOver = Runnable { stopIfDone("key wait over") }

    /** Stops once the bike has gone, unless something is still to come after the ride: "Got your key?", or the camera's stop. */
    private fun stopIfDone(why: String) {
        if (!bikeGone || BikeRepository.link.value == LinkState.STREAMING || waitsAfterRide(this)) return
        BikeLog.i(TAG, "$why and bike gone, stopping")
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // Android needs a notification while the link runs in the background. Keep it out of the way: no sound,
        // no status-bar icon, folded at the bottom of the shade. A channel's importance can't be lowered once
        // created, so the old "link" channel is replaced.
        getSystemService(NotificationManager::class.java).apply {
            deleteNotificationChannel(OLD_CHANNEL)
            createNotificationChannel(
                NotificationChannel(CHANNEL, "Bike link", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false); setSound(null, null); enableVibration(false) }
            )
        }
        Watch.start(this)
        com.arunprakashg.pitwall.alerts.CrashCheck.start(this)
        com.arunprakashg.pitwall.data.Bikes.follow(this)
        com.arunprakashg.pitwall.data.Trips.init(this)
        Recorder.start(this)
        Surfaces.start(this)
        gps = RideGps(this, this)
        CameraRide.onSettled = { stopIfDone("camera done") }
        // GPS runs only while a bike ride records.
        scope.launch {
            Recorder.recording.collect {
                if (it == Source.Bike) gps.start() else gps.stop()
                CameraRide.onRecording(this@BikeService, it)
                refreshNotification()
            }
        }
        // Once for each time the key is turned: a link that drops and comes back mid-ride is not a new start.
        scope.launch {
            BikeRepository.link.collect {
                if (it != LinkState.STREAMING || switchedOn) return@collect
                switchedOn = true
                RainCheck.onSwitchOn(this@BikeService)
            }
        }
        link = BikeLink(this, onDown = {
            com.arunprakashg.pitwall.live.LastKnown.flush()
            Recorder.onSourceEnded(Source.Bike)   // stale telemetry must not keep a ride open
            refreshNotification()
            stopIfDone("link down")   // presence said the bike left while we were still linked
        }, onKeyOff = { atMs ->
            BikeLog.i(TAG, "key off")
            switchedOn = false
            gps.parkFix(atMs)
            refreshNotification()
            main.removeCallbacks(keyWatchOver)
            main.postDelayed(keyWatchOver, Watch.KEY_WATCH_MS + 1_000)
        }) { s ->
            refreshNotification()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!startFg(fgsTypes)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val address = Settings(this).bikeAddress
        if (address == null || ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            BikeLog.w(TAG, "not paired or no BLUETOOTH_CONNECT")
            stopSelf()
            return START_NOT_STICKY
        }
        com.arunprakashg.pitwall.cluster.Calls.watch(this)
        com.arunprakashg.pitwall.cluster.PhoneStatus.watch(this)
        com.arunprakashg.pitwall.audio.HelmetVolume.sync(this)
        if (Settings(this).wantsNotificationAccess) {   // the system does not always rebind notification access after an update
            runCatching { android.service.notification.NotificationListenerService.requestRebind(android.content.ComponentName(this, com.arunprakashg.pitwall.cluster.LabsListener::class.java)) }
        }
        BikeLog.i(TAG, "start request action=${intent?.action} running=$running live=${if (running) link.isLive else false}")
        if (!running) {
            running = true
            FastScan.disarm(this)   // linked: nothing to watch for until the link drops
            val device = getSystemService(BluetoothManager::class.java).adapter.getRemoteDevice(address)
            Watch.reset()
            Recorder.onSourceEnded(Source.Bike)   // a ride cannot survive a reconnect
            link.connect(device)
        } else if (!link.isLive) {
            // Connect button, or presence says the bike (re)appeared, while our link sits silent.
            link.reconnectNow(intent?.action ?: "start request")
        }
        return START_NOT_STICKY   // presence or the user restarts us; never resurrect a stale link
    }

    override fun onDestroy() {
        running = false
        com.arunprakashg.pitwall.cluster.Calls.unwatch(this)
        com.arunprakashg.pitwall.cluster.PhoneStatus.unwatch(this)
        com.arunprakashg.pitwall.audio.HelmetVolume.stop(this)
        FastScan.arm(this)
        main.removeCallbacksAndMessages(null)
        link.close()
        Recorder.onSourceEnded(Source.Bike)
        CameraRide.onSettled = null
        CameraRide.onServiceGone(this)
        gps.stop()
        scope.cancel()
        BikeRepository.linkFlow.value = if (Settings(this).bikeAddress == null) LinkState.NOT_PAIRED else LinkState.WAITING_FOR_BIKE
        super.onDestroy()
    }

    // ---- LocationFgs: add/remove the location type only while a ride records GPS ----

    override fun enableLocation(): Boolean {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return false
        return startFg(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
    }

    override fun disableLocation() {
        startFg(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
    }

    private fun startFg(types: Int): Boolean = try {
        startForeground(NOTIF_ID, buildNotification(), types)
        fgsTypes = types
        true
    } catch (e: Exception) {   // ForegroundServiceStartNotAllowedException / SecurityException
        BikeLog.w(TAG, "startForeground($types) refused: $e")
        false
    }

    private fun refreshNotification() {
        // Only touch the notification when its text would change; per-frame updates cost battery.
        val linkNow = BikeRepository.link.value
        val rec = BikeRepository.recording.value
        if (linkNow == lastNotifiedLink && rec == lastNotifiedRecording) return
        lastNotifiedLink = linkNow
        lastNotifiedRecording = rec
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, BikeService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val text = when (BikeRepository.link.value) {
            LinkState.STREAMING -> if (BikeRepository.recording.value) "Live, recording ride" else "Live"
            LinkState.CONNECTING -> "Connecting"
            else -> "Waiting for the bike"
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pitwall)
            .setContentTitle(BikeRepository.model.value.shortName)
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "Disconnect", stop)
            .build()
    }

    companion object {
        private const val TAG = "BikeService"
        private const val CHANNEL = "link_quiet"
        private const val OLD_CHANNEL = "link"
        private const val NOTIF_ID = 1
        private const val ACTION_STOP = "com.arunprakashg.pitwall.STOP"
        @Volatile private var running = false
        /** Set by [BikePresenceService]: the system says the bike is out of range / off. */
        @Volatile var bikeGone = false

        /** Something is still to come after the ride that needs this service: "Got your key?", or the camera's stop. */
        fun waitsAfterRide(context: Context): Boolean = Watch.keyReminderPending(System.currentTimeMillis()) || CameraRide.holds(context)

        /** A call switch or the Phone permission changed: the call listener needs both, so a running service picks it up now. */
        fun watchCalls(context: Context) {
            if (running) com.arunprakashg.pitwall.cluster.Calls.watch(context)
        }

        /** The helmet volume switch changed: a running service follows it now. */
        fun syncHelmetVolume(context: Context) {
            if (running) com.arunprakashg.pitwall.audio.HelmetVolume.sync(context)
        }

        /**
         * False without Nearby devices. The link can't work then, and from Android 14 the system won't let this
         * service run in the foreground, which after startForegroundService ends the app.
         */
        fun start(context: Context): Boolean {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                BikeLog.w(TAG, "not starting: no BLUETOOTH_CONNECT")
                return false
            }
            bikeGone = false
            ContextCompat.startForegroundService(context, Intent(context, BikeService::class.java))
            return true
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BikeService::class.java))
        }
    }
}
