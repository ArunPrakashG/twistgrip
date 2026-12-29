package com.arunprakashg.pitwall.surfaces

import com.arunprakashg.pitwall.ui.records.RecordMoments
import android.content.Context
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.protocol.WearLink
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.rides.ThisRide
import com.arunprakashg.pitwall.widgets.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps every surface outside the app in step with the bike: the ride notification, the home-screen
 * widgets and the watch. Nothing here polls the bike. It rereads the live state every [TICK_MS] and
 * at once when a ride starts or ends, the link changes or a parking spot is saved, and it redraws
 * only what changed.
 */
object Surfaces {
    private const val TAG = "Surfaces"
    const val TICK_MS = 10_000L
    private const val WATCH_RIDE_MS = 1_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private val _state = MutableStateFlow<Snapshot?>(null)
    @Volatile private var started = false

    /** The latest snapshot; widgets draw from this while their session runs. */
    val state: StateFlow<Snapshot?> = _state.asStateFlow()

    /** Call on every app or service start; safe to repeat. */
    fun start(context: Context) {
        val app = context.applicationContext
        synchronized(this) {
            if (started) return
            started = true
        }
        RideNotification.createChannels(app)
        com.arunprakashg.pitwall.rides.RidePlaces.load(app)
        com.arunprakashg.pitwall.rides.RegularRoutes.load(app)
        // On the main thread before the first frame, like Live below: it holds Compose state.
        com.arunprakashg.pitwall.data.GaugePoint.start(app)
        // After a restore from Android backup, put the rides' readings back.
        scope.launch { runCatching { com.arunprakashg.pitwall.backup.DeviceBackup.finishRestore(app) } }
        // Riders who paired before bikes were kept get theirs made, with their rides and fill-ups on it.
        scope.launch { runCatching { com.arunprakashg.pitwall.data.Bikes.ensure(app) }.onFailure { android.util.Log.w("Bikes", "ensure failed", it) } }
        // Create Live's state here, on the main thread, before the first frame. If a worker below
        // created it mid-composition, Compose would read state newer than its snapshot and crash.
        Live.source
        scope.launch {
            Recorder.recording.collect { rec ->
                if (rec != null) Automations.send(app, Automations.RIDE_STARTED, rec == Source.Demo) {
                    Live.uprightFuelPct.intValue.takeIf { it != Telemetry.UNKNOWN }?.let { putExtra(Automations.EXTRA_FUEL_PCT, it) }
                    Live.uprightRangeKm.intValue.takeIf { it != Telemetry.UNKNOWN }?.let { putExtra(Automations.EXTRA_RANGE_KM, it) }
                }
                if (rec == null) {
                    // Muting lasts until the ride ends.
                    Watch.muted = false
                    com.arunprakashg.pitwall.alerts.Voice.release(app)
                    WearBridge.rideEnded(app)
                }
                refresh(app)
            }
        }
        scope.launch {
            Recorder.saved.collect { id ->
                // A record this ride set, once per ride: on screen if the app is open, else in the notification.
                runCatching { com.arunprakashg.pitwall.rides.RidePlaces.fillOne(app, id) }
                runCatching { com.arunprakashg.pitwall.rides.RegularRoutes.fill(app) }
                val record = runCatching { RecordMoments.firstTime(app, id) }.getOrNull()
                val shown = record != null && RecordMoments.watched && RecordMoments.open.tryEmit(id)
                RideNotification.saved(app, id, record.takeUnless { shown })
                Automations.rideEnded(app, id)
            }
        }
        scope.launch {
            var newest = PitwallDb.get(app).garage().latestSpot()?.atMs
            PitwallDb.get(app).garage().spots().drop(1).collect { spots ->
                spots.firstOrNull()?.takeIf { it.atMs != newest }?.let { spot ->
                    newest = spot.atMs
                    Automations.send(app, Automations.PARKED, spot.origin == RideOrigin.DEMO) {
                        spot.odoKm?.let { putExtra(Automations.EXTRA_ODO_KM, it) }
                    }
                }
                refresh(app)
            }
        }
        scope.launch {
            var streaming = BikeRepository.link.value == LinkState.STREAMING
            BikeRepository.link.drop(1).collect { link ->
                val now = link == LinkState.STREAMING
                if (now != streaming) Automations.send(app, if (now) Automations.BIKE_CONNECTED else Automations.BIKE_DISCONNECTED, demo = false)
                streaming = now
                refresh(app)
            }
        }
        // Another bike became the active one: its fuel, parking spot and last ride.
        scope.launch { com.arunprakashg.pitwall.data.Bikes.scope(app).drop(1).collect { refresh(app) } }
        scope.launch { while (true) { delay(TICK_MS); refresh(app) } }
        // The watch's ride screen gets one update a second, and only while a ride records.
        scope.launch {
            while (true) {
                delay(WATCH_RIDE_MS)
                val s = _state.value ?: continue
                if (Recorder.recording.value == null) continue
                WearBridge.ride(
                    app,
                    WearLink.Ride(
                        speedKmh = Live.speed.intValue, gear = Live.gear.intValue.takeIf { it != Telemetry.UNKNOWN }, fuelPct = s.fuelPct, rangeKm = s.rangeKm,
                        deciKm = s.rideDeciKm, startMs = s.rideStartMs, demo = s.demo,
                        rpm = Live.rpm.intValue, indicator = Live.indicator.intValue,
                        flowMlH = Live.fuelFlowMlH.intValue.takeIf { it >= 0 } ?: -1, usedMl = ThisRide.usedMl() ?: -1, miles = s.miles,
                    ),
                )
            }
        }
    }

    /** Reread now, after the rider changed something a surface shows (mute, mark spot). */
    fun refreshNow(context: Context) {
        val app = context.applicationContext
        scope.launch { refresh(app) }
    }

    private suspend fun refresh(app: Context) = lock.withLock {
        val s = runCatching { Snapshots.read(app) }.getOrElse { BikeLog.w(TAG, "snapshot failed: $it"); return@withLock }
        val old = _state.value
        if (s == old) return@withLock
        _state.value = s
        runCatching { RideNotification.update(app, s, old) }.onFailure { BikeLog.w(TAG, "ride notification: $it") }
        runCatching { Widgets.update(app, s, old) }.onFailure { BikeLog.w(TAG, "widgets: $it") }
        if (!s.riding && (old == null || old.fuelPct != s.fuelPct || old.rangeKm != s.rangeKm || old.spot != s.spot || old.lastRideRs != s.lastRideRs || old.miles != s.miles)) {
            WearBridge.parked(
                app,
                WearLink.Parked(s.fuelPct, s.rangeKm, s.spot?.lat, s.spot?.lon, s.spot?.atMs, s.fuelFromDemo, s.lastRideRs, s.miles),
            )
        }
    }
}
