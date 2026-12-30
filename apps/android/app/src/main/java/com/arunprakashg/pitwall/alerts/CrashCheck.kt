package com.arunprakashg.pitwall.alerts

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Field
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.rides.Recorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Asks "Did you come off?" after the phone feels a hard knock and the bike comes to a sudden stop and stays there.
 * It only asks and logs the answer; it tells nobody. Off until the rider turns it on, on the Experimental page.
 *
 * The motion sensor runs only while a ride records from the bike. Its readings are compared and dropped, never kept.
 * It is the ordinary kind that doesn't wake the phone: the bike's own frames, ten a second, keep it awake on a ride.
 *
 * None of these limits has been tried in a real crash. They lean towards asking: a wrong question costs one tap.
 */
@SuppressLint("StaticFieldLeak")   // the application context
object CrashCheck {
    private const val TAG = "CrashCheck"

    /** Hard braking stays under 1 g and most potholes, felt through a pocket, under 3. */
    const val KNOCK_G = 4f
    /** Slower than this the bike was being walked or parked. */
    const val MIN_KMH = 15
    /** The speed "before it" is the fastest the bike read in this long up to the knock. */
    const val BEFORE_MS = 2_000L
    /** From the knock to a standstill. Braking for a light after a pothole takes longer from most speeds. */
    const val STOP_WITHIN_MS = 5_000L
    /** And it stays there this long before anything is asked. */
    const val STILL_MS = 5_000L
    /** Knocks this close together are one tumble. */
    private const val TUMBLE_MS = 2_000L
    /** Faster than being picked up and pushed. */
    private const val MOVING_KMH = 5
    /** Riding on for this long answers the question: a false alarm. */
    const val RODE_ON_MS = 60_000L
    /** A question older than this isn't answered by a later ride. */
    private const val OPEN_MS = 60 * 60_000L

    /** The question to show on screen. Collected only while the app is. */
    val open = MutableSharedFlow<String>(extraBufferCapacity = 1)
    private val watched get() = open.subscriptionCount.value > 0

    private class Knock(val atMs: Long, val speedKmh: Int, val gear: Int?, val rideId: Long?) { var stopAt = 0L }

    @Volatile private var app: Context? = null
    @Volatile private var settings: Settings? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var following: Job? = null
    private var thread: HandlerThread? = null

    /** Feeling for knocks right now. */
    @Volatile internal var armed = false
        private set
    @Volatile private var knock: Knock? = null

    // The last seconds of the bike's own speed and gear, oldest overwritten first.
    private const val KEPT = 256
    private val times = LongArray(KEPT)
    private val speeds = IntArray(KEPT)
    private val gears = IntArray(KEPT)
    private var pushed = 0

    // The question still open, and how long the bike has ridden since.
    private var asked: String? = null
    private var askedAt = 0L
    private var riddenMs = 0L
    private var frameAt = 0L

    fun start(context: Context) {
        app = context.applicationContext
        settings = Settings(context)
        CrashChecks.load(context)
        if (following == null) following = scope.launch { Recorder.recording.collect { refresh() } }
        refresh()
    }

    /** Feels for knocks while a ride records from the bike and the switch is on. Call it when the switch changes. */
    @Synchronized
    fun refresh() {
        val a = app ?: return
        val wanted = settings?.crashCheck == true
        val on = Recorder.recording.value == Source.Bike && wanted
        if (!wanted) knock = null
        if (on == armed) return
        armed = on
        // A crash can take the cluster, and with it the ride: a knock the bike has already stopped after waits on.
        val waits = knock?.takeIf { it.stopAt != 0L }
        knock = waits
        pushed = 0
        if (!on && waits != null) waitOn(a, waits)
        if (on) feel(a) else {
            sensors(a)?.unregisterListener(listener)
            thread?.quitSafely()
            thread = null
        }
    }

    private fun sensors(context: Context) = context.getSystemService(SensorManager::class.java)

    fun hasSensor(context: Context): Boolean = sensors(context)?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null

    private fun feel(context: Context) {
        val sensor = sensors(context)?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sensor == null) { BikeLog.w(TAG, "no accelerometer"); return }
        // A sensor that can't read that high tops out just short of its own limit.
        val limit = minOf(KNOCK_G * SensorManager.GRAVITY_EARTH, sensor.maximumRange * 0.9f)
        listener.limitSquared = limit * limit
        val t = HandlerThread("crash-check").also { it.start(); thread = it }
        // 50 readings a second, handed over up to a second at a time where the phone can hold them.
        sensors(context)?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME, 1_000_000, Handler(t.looper))
        BikeLog.i(TAG, "feeling for knocks over ${"%.1f".format(java.util.Locale.US, limit / SensorManager.GRAVITY_EARTH)} g")
    }

    private val listener = object : SensorEventListener {
        @Volatile var limitSquared = Float.MAX_VALUE

        override fun onSensorChanged(e: SensorEvent) {
            val x = e.values[0]; val y = e.values[1]; val z = e.values[2]
            if (x * x + y * y + z * z >= limitSquared) onKnock(wallTime(e.timestamp))
            else if (knock != null) onQuiet(System.currentTimeMillis())
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    /** When a reading was taken. It can be handed over a second late, and some phones count from another start. */
    private fun wallTime(sensorNs: Long): Long {
        val age = (SystemClock.elapsedRealtimeNanos() - sensorNs) / 1_000_000
        return System.currentTimeMillis() - if (age in 0..10_000) age else 0
    }

    /** Every frame from the bike: what it was doing before a knock, and whether it stopped after. */
    @Synchronized
    fun onFrame(source: Source, t: Telemetry, now: Long) {
        if (!armed || source != Source.Bike) return
        val speed = t[Field.SPEED_KMH]
        if (speed == Telemetry.UNKNOWN) return
        val i = pushed++ % KEPT
        times[i] = now; speeds[i] = speed; gears[i] = t[Field.GEAR]
        rideOn(speed, now)
        val k = knock ?: return
        when {
            k.stopAt == 0L && now - k.atMs > STOP_WITHIN_MS -> knock = null
            k.stopAt == 0L && speed == 0 && now >= k.atMs -> k.stopAt = now
            k.stopAt != 0L && speed > MOVING_KMH -> knock = null
        }
        if (knock != null) settle(now)
    }

    /** The phone felt a knock over the limit at [at]. */
    @Synchronized
    internal fun onKnock(at: Long) {
        if (!armed) return
        val before = knock
        if (before != null && at - before.atMs < TUMBLE_MS) return
        var top = 0
        var last = -1
        var stop = 0L
        for (n in maxOf(0, pushed - KEPT) until pushed) {
            val i = n % KEPT
            if (times[i] in (at - BEFORE_MS)..at) { top = maxOf(top, speeds[i]); last = i }
            if (stop == 0L && times[i] >= at && speeds[i] == 0) stop = times[i]
        }
        if (last < 0 || top < MIN_KMH) return
        BikeLog.i(TAG, "a hard knock at $top km/h")
        knock = Knock(at, top, gears[last].takeIf { it != Telemetry.UNKNOWN }, Recorder.currentRideId).apply { stopAt = stop }
    }

    /** Time passing without a knock. The cluster can go dark in a crash, so the wait can't depend on its frames. */
    @Synchronized
    internal fun onQuiet(now: Long) { if (armed) settle(now) }

    private fun settle(now: Long) {
        val k = knock ?: return
        if (k.stopAt == 0L || now - k.stopAt < STILL_MS) return
        knock = null
        ask(k, now)
    }

    /** No more frames or sensor readings to count the wait by. The alarm is for a phone that falls asleep meanwhile. */
    private fun waitOn(context: Context, k: Knock) {
        val left = (STILL_MS - (Recorder.clock() - k.stopAt)).coerceIn(0, STILL_MS)
        scope.launch { delay(left); over(k) }
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val at = SystemClock.elapsedRealtime() + left
        val main = Handler(Looper.getMainLooper())
        // Before Android 14 an exact one needs a permission, so a sleeping phone may ask some minutes late there.
        if (Build.VERSION.SDK_INT >= 34) am.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, TAG, { over(k) }, main)
        else am.setWindow(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, 1_000, TAG, { over(k) }, main)
    }

    /** The wait for [k] is over. Nothing to do when it was asked about, or the bike came back and rode on. */
    @Synchronized
    private fun over(k: Knock) {
        if (knock !== k) return
        knock = null
        ask(k, Recorder.clock())
    }

    /** A knock on the ride [rideId] is about to be asked about. */
    @Synchronized
    internal fun waitsOn(rideId: Long): Boolean = knock?.let { it.stopAt != 0L && it.rideId == rideId } == true

    private fun ask(k: Knock, now: Long) {
        val a = app ?: return
        // The cluster updates ten times a second, so a stop can't be timed closer than that.
        val r = CrashRecord(UUID.randomUUID().toString(), k.atMs, k.speedKmh, k.gear, (k.stopAt - k.atMs).coerceAtLeast(100))
        BikeLog.i(TAG, "stopped ${r.stopMs} ms after it: asking")
        CrashChecks.add(a, r, k.rideId)
        asked = r.uuid; askedAt = now; riddenMs = 0; frameAt = now
        if (watched) open.tryEmit(r.uuid) else CrashNotice.ask(a, r, quiet = Watch.muted)
    }

    /** With a question open, the bike moving again is worth saying, and a minute of riding is the answer. */
    private fun rideOn(speed: Int, now: Long) {
        val uuid = asked ?: return
        val a = app ?: return
        if (now - askedAt > OPEN_MS || CrashChecks.of(uuid)?.answer != CrashAnswer.Asked) { asked = null; return }
        val since = (now - frameAt).coerceIn(0, 1_000)
        frameAt = now
        if (speed <= MOVING_KMH) return
        if (riddenMs == 0L) CrashChecks.moved(a, uuid)
        riddenMs += since.coerceAtLeast(1)
        if (riddenMs < RODE_ON_MS) return
        asked = null
        BikeLog.i(TAG, "rode on for a minute: a false alarm")
        CrashChecks.answer(a, uuid, CrashAnswer.FalseAlarm)
    }

    /** Forgets a question or a knock in progress. */
    @Synchronized
    internal fun forget() { knock = null; pushed = 0; asked = null; riddenMs = 0 }
}
