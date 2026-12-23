package com.arunprakashg.pitwall.rides

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arunprakashg.pitwall.account.GroupSync
import com.arunprakashg.pitwall.analytics.FuelFlow
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideDao
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Field
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameFile
import com.arunprakashg.pitwall.protocol.Telemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import java.io.File

/**
 * Records rides from whichever source is live, the bike or the demo bike.
 *
 * Frame threads only copy and enqueue; one coroutine does the rest in order. A ride starts when
 * the bike moves and ends after [IDLE_END_MS] standing still, [SILENT_END_MS] without frames, a
 * change of source or a disconnect. Every frame goes to the ride's frame file; one sample a second
 * goes to the database. Rides too short to matter are dropped.
 */
object Recorder {
    private const val TAG = "Recorder"
    private const val SAMPLE_MS = 1_000L
    private const val IDLE_END_MS = 120_000L
    private const val SILENT_END_MS = 30_000L
    private const val FLUSH_EVERY = 10
    private const val GPS_FRESH_MS = 5_000L
    private const val PARK_FIX_MS = 120_000L
    /** An upshift counts as clutchless when the throttle stayed this open for [QS_WINDOW_MS] before the gear changed. */
    internal const val QS_THROTTLE_PCT = 20
    private const val QS_WINDOW_MS = 700L
    private const val MIN_SHIFT_KMH = 10

    private sealed interface Event
    private class FrameEvent(val source: Source, val atMs: Long, val frame: ByteArray, val v: IntArray) : Event
    private class LocationEvent(val atMs: Long, val lat: Double, val lon: Double, val altM: Double?, val accuracyM: Float?) : Event
    private class EndEvent(val source: Source) : Event
    private class ParkEvent(val atMs: Long, val fix: Fix?) : Event

    /** A location taken outside the ride's own GPS stream. */
    class Fix(val atMs: Long, val lat: Double, val lon: Double, val altM: Double?, val accuracyM: Float?)
    private data object MarkSpotEvent : Event
    private data object Tick : Event
    private data object ImportEvent : Event

    private val events = Channel<Event>(capacity = 4_096)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val _recording = MutableStateFlow<Source?>(null)

    /** The source of the ride being recorded, or null. */
    val recording: StateFlow<Source?> = _recording.asStateFlow()

    // The ride being recorded. State, so the cockpit follows it; [ThisRide] turns it into the figures on show.
    /** Its id, for alerts to point at. */
    var currentRideId: Long? by mutableStateOf(null)
        private set
    /** Its wall-clock start and odometer (0.1 km). */
    var currentRideStartMs: Long by mutableLongStateOf(0L)
        private set
    var currentRideStartOdo: Int by mutableIntStateOf(Telemetry.UNKNOWN)
        private set
    var currentRideTopKmh: Int by mutableIntStateOf(0)
        private set
    /** Estimated fuel burned so far, in millilitres (see FuelFlow). */
    var currentRideUsedMl: Int by mutableIntStateOf(0)
        private set

    /** Ride logging is on, so a ride starts by itself when the bike moves. */
    val logging: Boolean get() = started && Settings(app).rideLogging

    private val _saved = MutableSharedFlow<Long>(extraBufferCapacity = 4)

    /** Ids of rides as they finish and are kept. */
    val saved: SharedFlow<Long> = _saved.asSharedFlow()

    /** Wall clock for the silence timeout. Tests drive it so a stop can pass without waiting. */
    @Volatile var clock: () -> Long = System::currentTimeMillis

    @Volatile private var started = false
    @Volatile private lateinit var app: Context
    @Volatile private lateinit var dao: RideDao

    // Values copied from each frame, in this order.
    private val FIELDS = intArrayOf(Field.SPEED_KMH, Field.RPM, Field.THROTTLE_PCT, Field.GEAR, Field.BRAKE, Field.FUEL_PCT, Field.ODO_DECI_KM, Field.BATTERY_V, Field.ENGINE_TEMP_RAW)

    /**
     * Call on every app start; safe to repeat. The first call finishes rides cut off by a crash;
     * every call brings in any pre-Pitwall CSV rides it finds.
     */
    fun start(context: Context) {
        synchronized(this) {
            app = context.applicationContext
            dao = PitwallDb.get(app).rides()
            if (started) { events.trySend(ImportEvent); return }
            started = true
        }
        scope.launch {
            runCatching { recoverUnfinished() }.onFailure { BikeLog.w(TAG, "recovery failed: $it") }
            runCatching { RideJoin.sweep(app, dao) }.onFailure { BikeLog.w(TAG, "stop sweep failed: $it") }
            runCatching { RideJoin.recountFuel(app, dao) }.onFailure { BikeLog.w(TAG, "fuel recount failed: $it") }
            runCatching { RideJoin.returnBikes(app, dao) }.onFailure { BikeLog.w(TAG, "bike repair failed: $it") }
            events.trySend(ImportEvent)
            for (e in events) runCatching { handle(e) }.onFailure { BikeLog.w(TAG, "event failed: $it") }
        }
        scope.launch { while (true) { delay(SAMPLE_MS); events.trySend(Tick) } }
    }

    /** From the frame thread, after decoding. [frame] is copied. */
    fun onFrame(source: Source, frame: ByteArray, t: Telemetry, atMs: Long) {
        if (!started) return
        val v = IntArray(FIELDS.size) { t[FIELDS[it]] }
        events.trySend(FrameEvent(source, atMs, frame.copyOf(Frame.SIZE), v))
    }

    fun onLocation(atMs: Long, lat: Double, lon: Double, altM: Double? = null, accuracyM: Float? = null) {
        if (started) events.trySend(LocationEvent(atMs, lat, lon, altM, accuracyM))
    }

    /** The source went away: the bike disconnected or the demo stopped. */
    fun onSourceEnded(source: Source) {
        if (started) events.trySend(EndEvent(source))
    }

    /**
     * The ignition went off. A bike ride in progress ends here, parked at [fix] or at its own last fix;
     * with no ride, [fix] alone becomes the parking spot.
     */
    fun onPark(atMs: Long, fix: Fix?) {
        if (started) events.trySend(ParkEvent(atMs, fix))
    }

    /** The rider asked to remember where the bike is now, from the ride notification. */
    fun markSpot() {
        if (started) events.trySend(MarkSpotEvent)
    }

    // ---- recorder thread ----

    private class Session(val rideId: Long, val source: Source, val writer: FrameFile.Writer, val startMs: Long, burnedL: Double = 0.0) {
        val fuel = FuelFlow.Meter(startLitres = burnedL)
        val pending = ArrayList<Sample>()
        var lastSampleMs = 0L
        var lastFrameMs = 0L
        /** The fix as the last frame arrived: where the bike stood when the key went off. */
        var parkFix: LocationEvent? = null
        var idleSinceMs = 0L
        var sampleCount = 0
        /** The geared position last seen, 1..6, or -1 in neutral and before the first status frame. */
        var gear = -1
        /** Throttle readings (time, %) from the last [QS_WINDOW_MS], to see whether it closed before a shift. */
        val throttle = ArrayDeque<Pair<Long, Int>>()
        var upshifts = 0
        var clutchless = 0
    }

    private var session: Session? = null
    private var latest = IntArray(FIELDS.size) { Telemetry.UNKNOWN }
    private var fix: LocationEvent? = null
    private var lastSource: Source? = null

    private suspend fun handle(e: Event) {
        when (e) {
            is FrameEvent -> onFrameEvent(e)
            is LocationEvent -> fix = e
            is EndEvent -> {
                if (session?.source == e.source) end("source ended")
                // Speed, revs, throttle, gear and brake were true then, not when it comes back. The odometer still holds.
                if (lastSource == e.source) latest.fill(Telemetry.UNKNOWN, 0, 5)
            }
            is ParkEvent -> onParkEvent(e)
            ImportEvent -> LegacyImport.run(app, dao)
            MarkSpotEvent -> fix?.let { f ->
                val s = session
                val origin = if ((s?.source ?: lastSource) == Source.Demo) RideOrigin.DEMO else RideOrigin.BIKE
                PitwallDb.get(app).garage().insert(ParkingSpot(atMs = System.currentTimeMillis(), lat = f.lat, lon = f.lon, origin = origin, odoKm = odoKm(), rideId = s?.rideId, accuracyM = f.accuracyM))
            }
            Tick -> session?.let { s ->
                if (clock() - s.lastFrameMs > SILENT_END_MS) end("no frames")
            }
        }
    }

    private suspend fun onParkEvent(e: ParkEvent) {
        val f = e.fix?.let { LocationEvent(it.atMs, it.lat, it.lon, it.altM, it.accuracyM) }
        val s = session
        if (s != null && s.source == Source.Bike) {
            if (f != null) s.parkFix = f
            end("key off")
            return
        }
        if (f == null) return
        PitwallDb.get(app).garage().insert(
            ParkingSpot(atMs = e.atMs, lat = f.lat, lon = f.lon, origin = RideOrigin.BIKE, odoKm = odoKm(), rideId = null, accuracyM = f.accuracyM),
        )
        BikeLog.i(TAG, "parking spot saved at key-off")
    }

    private suspend fun onFrameEvent(e: FrameEvent) {
        if (e.source != lastSource) {
            if (session != null) end("source changed")
            lastSource = e.source
            latest.fill(Telemetry.UNKNOWN)
            fix = null
        }
        // Unknown fields keep their last known value.
        for (i in e.v.indices) if (e.v[i] != Telemetry.UNKNOWN) latest[i] = e.v[i]
        val speed = latest[0]
        var s = session
        if (s == null) {
            if (speed <= 0 || !Settings(app).rideLogging) return
            s = begin(e.source, e.atMs)
        }
        s.writer.write(e.atMs, e.frame)
        s.lastFrameMs = e.atMs
        s.parkFix = fix

        trackShifts(s, e.atMs, speed)
        if (currentRideStartOdo == Telemetry.UNKNOWN) currentRideStartOdo = latest[6]
        if (speed > currentRideTopKmh) currentRideTopKmh = speed
        s.fuel.push(e.atMs, latest[1], latest[2].coerceAtLeast(0), latest[3].coerceAtLeast(0), speed.coerceAtLeast(0))
        currentRideUsedMl = (s.fuel.litres * 1000).toInt()

        val idle = speed <= 0 && latest[1] <= 0
        if (!idle) s.idleSinceMs = 0L
        else if (s.idleSinceMs == 0L) s.idleSinceMs = e.atMs
        else if (e.atMs - s.idleSinceMs >= IDLE_END_MS) { end("idle"); return }

        if (e.atMs - s.lastSampleMs >= SAMPLE_MS) {
            s.lastSampleMs = e.atMs
            s.pending += sampleAt(s.rideId, e.atMs)
            if (++s.sampleCount % FLUSH_EVERY == 0) flush(s)
        }
    }

    /**
     * Counts upshifts and, of those, the ones with the throttle held open. The cluster never says
     * whether the clutch was pulled, so this is the quickshifter's signature rather than a reading:
     * with the clutch the throttle is rolled off before the lever moves, without it the gear changes
     * under load.
     */
    private fun trackShifts(s: Session, atMs: Long, speed: Int) {
        val throttle = latest[2]
        if (throttle != Telemetry.UNKNOWN) {
            s.throttle.addLast(atMs to throttle)
            while (s.throttle.isNotEmpty() && atMs - s.throttle.first().first > QS_WINDOW_MS) s.throttle.removeFirst()
        }
        val gear = latest[3].takeIf { it in 1..6 } ?: -1
        if (gear == s.gear) return
        if (s.gear in 1..5 && gear == s.gear + 1 && speed >= MIN_SHIFT_KMH) {
            s.upshifts++
            val held = s.throttle.size >= 2 && s.throttle.all { it.second >= QS_THROTTLE_PCT }
            if (held) s.clutchless++
        }
        s.gear = gear
    }

    private suspend fun begin(source: Source, atMs: Long): Session {
        val origin = if (source == Source.Demo) RideOrigin.DEMO else RideOrigin.BIKE
        resumable(origin, atMs)?.let { return resume(it, source) }
        val model = Settings(app).modelId
        val bike = if (origin == RideOrigin.DEMO) null else com.arunprakashg.pitwall.data.Bikes.current(app)
        val id = dao.insert(Ride(origin = origin, startMs = atMs, modelId = model, bikeId = bike))
        val name = "$id.pwf"
        dao.get(id)?.let { dao.update(it.copy(framesFile = name)) }
        val s = Session(id, source, FrameFile.Writer(File(ridesDir(app), name), atMs), atMs)
        session = s
        currentRideStartMs = atMs
        currentRideStartOdo = latest[6]
        currentRideTopKmh = 0
        currentRideUsedMl = 0
        currentRideId = id
        _recording.value = source
        BikeRepository.recordingFlow.value = true
        BikeLog.i(TAG, "ride $id started ($origin)")
        return s
    }

    /** The ride this one carries on from, if the bike moved off again from a short stop. */
    private suspend fun resumable(origin: String, atMs: Long): Ride? {
        val windowMs = Settings(app).joinStopMin * 60_000L
        if (windowMs <= 0) return null
        val prev = dao.lastFinished() ?: return null
        if (prev.origin != origin || prev.endMs == null) return null
        if (origin != RideOrigin.DEMO && prev.bikeId != null && prev.bikeId != com.arunprakashg.pitwall.data.Bikes.current(app)) return null   // another bike
        val next = Sample(rideId = 0, tMs = atMs, speedKmh = null, rpm = null, throttlePct = null, gear = null, brake = null, fuelPct = null,
            odoKm = latest[6].takeIf { it != Telemetry.UNKNOWN }?.let { it / 10.0 },
            lat = fix?.lat, lon = fix?.lon, altM = null, batteryV = null, engineTempRaw = null)
        return prev.takeIf { RideMath.continues(prev.endMs!!, atMs, windowMs, dao.lastSample(prev.id), next) }
    }

    /** Reopens [prev] so the samples and frames that follow go on the same ride, across the stop. */
    private suspend fun resume(prev: Ride, source: Source): Session {
        val dir = ridesDir(app)
        val name = prev.framesFile ?: "${prev.id}.pwf"
        val old = prev.framesFile?.let { FrameFile.read(File(dir, it)) }
        val tmp = File(dir, "$name.resume")
        val writer = FrameFile.Writer(tmp, old?.first ?: prev.startMs)
        old?.let { (start, frames) -> frames.forEach { writer.write(start + it.atMs, it.bytes) } }
        tmp.renameTo(File(dir, name))   // the open writer keeps working on the renamed file
        val garage = PitwallDb.get(app).garage()
        garage.deleteSpotsOfRide(prev.id)   // the bike did not stay at the stop
        dao.update(prev.copy(endMs = null, framesFile = name))
        val s = Session(prev.id, source, writer, prev.startMs, burnedL = FuelFlow.rawLitres(dao.samples(prev.id)) * FuelFlow.scale)
        s.upshifts = prev.upshifts
        s.clutchless = prev.clutchlessUpshifts
        session = s
        currentRideStartMs = prev.startMs
        currentRideStartOdo = dao.firstSample(prev.id)?.odoKm?.let { (it * 10).roundToInt() } ?: latest[6]
        currentRideTopKmh = prev.maxSpeedKmh
        currentRideUsedMl = (s.fuel.litres * 1000).toInt()
        currentRideId = prev.id
        _recording.value = source
        BikeRepository.recordingFlow.value = true
        BikeLog.i(TAG, "ride ${prev.id} carries on after a stop")
        return s
    }

    private fun sampleAt(rideId: Long, atMs: Long): Sample {
        val v = latest
        fun known(i: Int) = v[i].takeIf { it != Telemetry.UNKNOWN }
        val loc = fix?.takeIf { atMs - it.atMs in -GPS_FRESH_MS..GPS_FRESH_MS }
        return Sample(
            rideId = rideId, tMs = atMs,
            speedKmh = known(0), rpm = known(1), throttlePct = known(2), gear = known(3),
            brake = known(4)?.let { it != 0 }, fuelPct = known(5), odoKm = known(6)?.let { it / 10.0 },
            lat = loc?.lat, lon = loc?.lon, altM = loc?.altM,
            batteryV = known(7), engineTempRaw = known(8),
        )
    }

    private suspend fun flush(s: Session) {
        if (s.pending.isNotEmpty()) {
            dao.insertSamples(ArrayList(s.pending))
            s.pending.clear()
        }
        s.writer.flush()
    }

    private suspend fun end(why: String) {
        val s = session ?: return
        session = null
        currentRideId = null
        _recording.value = null
        BikeRepository.recordingFlow.value = false
        runCatching { flush(s) }
        runCatching { s.writer.close() }
        // Where the bike was left: the fix held when the last frame arrived, which is key-off (the
        // cluster goes quiet) or the bike standing idle. Later fixes may be the rider walking away
        // while the link times out.
        val spot = s.parkFix?.takeIf { s.lastFrameMs - it.atMs < PARK_FIX_MS }
        val kept = finish(s.rideId, why, s)
        if (spot != null) {
            val origin = if (s.source == Source.Demo) RideOrigin.DEMO else RideOrigin.BIKE
            PitwallDb.get(app).garage().insert(
                ParkingSpot(atMs = s.lastFrameMs, lat = spot.lat, lon = spot.lon, origin = origin, odoKm = odoKm(), rideId = s.rideId.takeIf { kept }, accuracyM = spot.accuracyM),
            )
        }
        if (kept) {
            _saved.tryEmit(s.rideId)
            GroupSync.kick(app)
        }
    }

    private fun odoKm(): Double? = latest[6].takeIf { it != Telemetry.UNKNOWN }?.let { it / 10.0 }

    private suspend fun finish(rideId: Long, why: String, s: Session? = null): Boolean {
        val ride = dao.get(rideId) ?: return false
        val summary = RideMath.summarise(ride, dao.samples(rideId))
        val done = if (s == null) summary else summary.copy(upshifts = s.upshifts, clutchlessUpshifts = s.clutchless)
        if (RideMath.worthKeeping(done) || com.arunprakashg.pitwall.alerts.CrashChecks.keepsRide(app, rideId)) {
            dao.update(done)
            BikeLog.i(TAG, "ride $rideId kept ($why): ${done.distanceKm} km, ${done.durationS} s")
            return true
        } else {
            dao.delete(rideId)
            ride.framesFile?.let { File(ridesDir(app), it).delete() }
            BikeLog.i(TAG, "ride $rideId dropped ($why): too short")
            return false
        }
    }

    private suspend fun recoverUnfinished() {
        for (r in dao.unfinished()) finish(r.id, "recovered after restart")
    }

    fun ridesDir(context: Context): File = File(context.applicationContext.filesDir, "rides").apply { mkdirs() }
}
