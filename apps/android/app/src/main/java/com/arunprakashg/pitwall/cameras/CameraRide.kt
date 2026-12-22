package com.arunprakashg.pitwall.cameras

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.arunprakashg.pitwall.alerts.BikeSignal
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.live.Source
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the camera does by itself next, at [atMs] on [CameraRide.clock]. */
sealed interface CameraPlan {
    val atMs: Long

    data class Start(override val atMs: Long, val why: Why) : CameraPlan

    /** The ride is over and the camera is still recording. */
    data class Stop(override val atMs: Long) : CameraPlan

    enum class Why { RideStarted, Cooldown, Heat }
}

/**
 * Ties the camera to the ride: recording starts when a ride on the bike starts and stops when it ends, each if the
 * rider left it on and after the wait the rider picked. It also stops at a low battery, starts again after overheating
 * if asked to, and says when the camera stopped by itself. Demo rides leave the camera alone. A camera that is off or
 * out of range never holds up the ride.
 *
 * Everything runs on the main thread. The waits are checked whenever the camera reports, which a DJI does twice a
 * second, with a timer and an alarm behind that for a sleeping phone: there is no wake lock.
 */
@SuppressLint("StaticFieldLeak")   // the application context
object CameraRide {
    private const val TAG = "CameraRide"
    private const val MIN_MS = 60_000L
    /** Time for the stop command to reach the camera before the link is let go. */
    private const val LET_GO_MS = 4_000L
    /** A stop that hasn't been sent by now won't be: two attempts to connect fit in it. */
    private const val GIVE_UP_MS = 60_000L
    /** How long to wait for the camera's battery level before starting without it. */
    private const val BATTERY_WAIT_MS = 3_000L
    /** A camera told to start that isn't recording by now didn't take it. */
    private const val START_CHECK_MS = 10_000L
    /** Time spent below too hot before it's asked to record again, so it doesn't stop again straight away. */
    private const val COOL_MS = 60_000L
    /** A stop this soon after a too hot reading is put down to the heat. */
    private const val HOT_STOP_MS = 10_000L
    /** How long a camera that has just connected gets to say it's recording. */
    private const val SETTLE_MS = 3_000L

    /** Keeps counting while the phone sleeps. Tests drive it so a wait can pass without waiting. */
    @Volatile var clock: () -> Long = SystemClock::elapsedRealtime

    /** Runs when a stop has been sent or given up on, so the bike's service needn't stay for it. */
    var onSettled: (() -> Unit)? = null

    private var app: Context? = null
    private val main = Handler(Looper.getMainLooper())
    private val tick = Runnable { step(clock()) }
    private val signal = BikeSignal()

    private val _plan = MutableStateFlow<CameraPlan?>(null)
    val plan: StateFlow<CameraPlan?> = _plan.asStateFlow()

    /** A ride on the bike is recording, so the camera link stays up whatever the app is doing. */
    var riding = false
        private set
    private var rideAtMs = 0L
    /** The camera has answered on this ride, so losing it is news. One left at home isn't. */
    private var reached = false

    /** Whether the camera was recording when it last said. */
    private var recording = false
    /** When this connection became ready, or 0 without one. */
    private var readyAtMs = 0L
    /** The camera is due to start, once it has said it has the charge for it. */
    private var dueAtMs = 0L
    /** Told to start, and not seen recording yet. */
    private var askedStart = false
    private var checkAtMs = 0L
    /** Told to stop, so the next stop isn't the camera's own doing. */
    private var askedStop = false
    /** The battery was above the rider's level during this recording. One started below it is left alone. */
    private var hadCharge = false
    private var hotAtMs = 0L
    /** It stopped because of the heat, and nobody has started or stopped it since. */
    private var overheated = false

    /** The stop is on its way: the link stays until [releaseAtMs]. */
    private var sending = false
    private var releaseAtMs = 0L
    private var retried = false
    /** The camera was recording when it went out of reach with a stop to come. */
    private var unreached = false

    /** A stop is still to come or on its way, so the camera's link, and the service that keeps it, have to stay. */
    val busy: Boolean get() = _plan.value is CameraPlan.Stop || sending

    /** Like [busy], and also while a ride records: it ends a moment after the bike's link does, and the camera's stop comes after that. */
    fun holds(context: Context): Boolean = busy || riding && CameraSettings(context).paired

    fun init(context: Context) { app = context.applicationContext }

    /** Called whenever what the recorder is recording changes. */
    fun onRecording(context: Context, source: Source?) {
        init(context)
        if (source == Source.Bike) started() else ended(atOnce = false)
    }

    /** The bike's service is going, and with it anything that would keep a wait: stop now if a stop is due at all. */
    fun onServiceGone(context: Context) {
        init(context)
        ended(atOnce = true)
    }

    private fun started() {
        val a = app ?: return
        if (riding) return
        val now = clock()
        riding = true
        rideAtMs = now
        reached = ActionCamera.ready
        overheated = false
        val s = CameraSettings(a)
        if (!s.paired) return
        if (_plan.value is CameraPlan.Stop) {
            BikeLog.i(TAG, "riding again: the camera carries on")
            setPlan(null)
            return
        }
        if (sending) { ActionCamera.forgetPending(); settle() }
        if (!s.startWithRide) return
        if (!ActionCamera.ready) ActionCamera.connect(a)
        else if (recording && !askedStop) return   // the rider started it
        val afterStart = now + s.startAfterMin * MIN_MS
        val afterStop = s.cooledAtMs(now)
        val at = maxOf(afterStart, afterStop)
        if (at > now) setPlan(CameraPlan.Start(at, if (afterStop > afterStart) CameraPlan.Why.Cooldown else CameraPlan.Why.RideStarted))
        else { dueAtMs = now; step(now) }
    }

    private fun ended(atOnce: Boolean) {
        val a = app ?: return
        if (!riding) {
            if (atOnce && _plan.value is CameraPlan.Stop) stop()
            return
        }
        riding = false
        val now = clock()
        val waiting = _plan.value is CameraPlan.Start || dueAtMs != 0L
        dueAtMs = 0L; checkAtMs = 0L; overheated = false
        if (_plan.value != null) setPlan(null)
        val s = CameraSettings(a)
        if (!s.paired) { onSettled?.invoke(); return }
        val idle = if (ActionCamera.ready) !recording && !askedStart else waiting && !recording
        askedStart = false
        if (!s.stopWithRide || idle) { releaseAtMs = now + LET_GO_MS; schedule(); return }
        if (!ActionCamera.ready) ActionCamera.connect(a)
        val wait = if (atOnce) 0L else s.stopAfterMin * MIN_MS
        if (wait == 0L) stop() else {
            BikeLog.i(TAG, "ride ended: camera stops in ${wait / 1000} s")
            signal.reset()
            setPlan(CameraPlan.Stop(now + wait))
        }
    }

    /** The rider started or stopped it from the app. That wins over the waits, until the next ride starts or ends. */
    fun byRider(on: Boolean) {
        dueAtMs = 0L; overheated = false
        when {
            on -> { if (_plan.value != null) setPlan(null); start(clock()) }
            _plan.value is CameraPlan.Stop -> stop()
            else -> {
                if (_plan.value != null) setPlan(null)
                askedStart = false; checkAtMs = 0L; askedStop = true
                ActionCamera.record(false)
            }
        }
    }

    /** "Stop now" while the camera waits to stop. */
    fun stopNow() { if (_plan.value is CameraPlan.Stop) stop() }

    /** "Keep recording": this stop is off. The camera runs until the next ride ends or someone stops it. */
    fun keepRecording() {
        if (_plan.value !is CameraPlan.Stop) return
        BikeLog.i(TAG, "keep recording")
        setPlan(null)
        release()
    }

    private fun start(now: Long) {
        BikeLog.i(TAG, "camera on")
        askedStart = true
        checkAtMs = if (ActionCamera.ready) now + START_CHECK_MS else 0L
        ActionCamera.record(true)
        schedule()
    }

    /** Sends the stop, then lets the link go once it has had time to arrive. */
    private fun stop() {
        val a = app ?: return
        BikeLog.i(TAG, "camera off")
        if (_plan.value != null) setPlan(null)
        val now = clock()
        sending = true
        askedStop = true
        if (recording && !ActionCamera.ready) unreached = true
        CameraSettings(a).stoppedAtMs = now
        ActionCamera.record(false)
        releaseAtMs = now + if (ActionCamera.ready) LET_GO_MS else GIVE_UP_MS
        schedule()
    }

    private fun settle() { sending = false; releaseAtMs = 0L; retried = false; unreached = false }

    private fun release() {
        settle()
        ActionCamera.letGo()
        schedule()
        onSettled?.invoke()
    }

    /** Every report from the camera, and every change in its link. */
    internal fun onCamera(state: CameraState) {
        val a = app ?: return
        val now = clock()
        when (state) {
            is CameraState.Ready -> onStatus(CameraSettings(a), state.status, now)
            is CameraState.Failed -> onLost(now)
            is CameraState.Idle -> {   // let go, or forgotten
                readyAtMs = 0L; recording = false; dueAtMs = 0L; askedStart = false; checkAtMs = 0L; askedStop = false
                if (_plan.value is CameraPlan.Stop || sending) { setPlan(null); release() }
                else if (_plan.value != null && !CameraSettings(a).paired) setPlan(null)
            }
            else -> readyAtMs = 0L
        }
        step(now)
    }

    private fun onStatus(s: CameraSettings, st: CameraStatus, now: Long) {
        if (readyAtMs == 0L) {   // just connected: what it says now is where we start from
            readyAtMs = now
            recording = false
            if (riding) reached = true
            if (sending) releaseAtMs = now + LET_GO_MS
            if (askedStart) checkAtMs = now + START_CHECK_MS
        }
        if (st.tooHot) {
            hotAtMs = now
            if ((_plan.value as? CameraPlan.Start)?.why == CameraPlan.Why.Heat) setPlan(null)
        }
        if (st.recording && !recording) {
            recording = true
            hadCharge = false; askedStart = false; checkAtMs = 0L; askedStop = sending; overheated = false; dueAtMs = 0L
            if (_plan.value is CameraPlan.Start) setPlan(null)   // started at the camera
        } else if (!st.recording && recording) {
            recording = false
            onStopped(s, st, now)
        } else if (!st.recording && _plan.value is CameraPlan.Stop && now - readyAtMs > SETTLE_MS) {
            setPlan(null); release()   // found it, and it isn't recording: nothing to stop
        }

        val low = s.lowBatteryPct
        val battery = st.batteryPct
        if (recording && low > 0 && battery != null) {
            if (battery > low) hadCharge = true
            else if (hadCharge) {
                hadCharge = false
                BikeLog.i(TAG, "camera battery $battery%")
                if (_plan.value is CameraPlan.Stop) stop() else { askedStop = true; ActionCamera.record(false) }
                tell("Your camera stopped recording", "${name(s)} is down to $battery%${intoRide(now)}." + facts(null, st.freeMb))
            }
        }
        if (overheated && riding && s.restartWhenCool && !st.tooHot && !recording && _plan.value == null && dueAtMs == 0L && !askedStart) {
            setPlan(CameraPlan.Start(maxOf(hotAtMs + COOL_MS, s.cooledAtMs(now)), CameraPlan.Why.Heat))
        }
    }

    private fun onStopped(s: CameraSettings, st: CameraStatus, now: Long) {
        s.stoppedAtMs = now
        val asked = askedStop
        askedStop = false
        if (_plan.value is CameraPlan.Stop) { setPlan(null); release(); return }
        if (asked || !riding) return
        overheated = hotAtMs != 0L && now - hotAtMs <= HOT_STOP_MS
        BikeLog.i(TAG, "camera stopped by itself${if (overheated) ", too hot" else ""}")
        tell(
            "Your camera stopped recording",
            if (overheated) "${name(s)} got too hot${intoRide(now)}." + if (s.restartWhenCool) " It starts again once it cools down." else ""
            else "${name(s)}${intoRide(now)}." + facts(st.batteryPct, st.freeMb),
        )
    }

    private fun onLost(now: Long) {
        val a = app ?: return
        readyAtMs = 0L; dueAtMs = 0L; askedStart = false; checkAtMs = 0L
        if (busy) {
            if (recording) unreached = true
            // Once more, and stop it straight away: the phone may be on its way out of reach.
            if (!retried) { retried = true; ActionCamera.connect(a); stop(); return }
            if (unreached) stillRecording()
            release()
        } else if (riding && reached && _plan.value == null) {   // with a start to come, it's tried again then
            reached = false
            overheated = false
            tell("Your camera dropped out", "${name(CameraSettings(a))}${intoRide(now)}." + if (recording) " It may still be recording." else "")
        }
    }

    private fun stillRecording() =
        tell("Your camera may still be recording", "It went out of reach before Twistgrip could stop it. Check it when you're back at the bike.")

    internal val wantsSignal: Boolean get() = _plan.value is CameraPlan.Stop

    /** One reading of the camera's signal while it waits to stop. Walking off with the phone stops it early, while it still hears us. */
    internal fun onSignal(rssi: Int) {
        if (!wantsSignal) return
        val now = clock()
        signal.add(rssi, now)
        if (signal.isFar(now)) {
            BikeLog.i(TAG, "camera signal ${signal.level} dBm, ${signal.near} at the end of the ride: stopping early")
            stop()
        }
    }

    /** The alarm behind the timer. */
    internal fun onAlarm() = step(clock())

    private fun step(now: Long) {
        val a = app ?: return
        when (val p = _plan.value) {
            is CameraPlan.Start -> if (now >= p.atMs) {
                setPlan(null)
                dueAtMs = now
                if (!ActionCamera.ready) ActionCamera.connect(a)
            }
            is CameraPlan.Stop -> if (now >= p.atMs) stop() else CameraNotices.waiting(a, p.atMs - now)
            null -> Unit
        }
        if (dueAtMs != 0L) startIfCharged(CameraSettings(a), now)
        if (checkAtMs != 0L && now >= checkAtMs) {
            checkAtMs = 0L; askedStart = false; overheated = false
            if (riding && !recording) {
                val st = status()
                tell("Your camera isn't recording", "${name(CameraSettings(a))} didn't start." + facts(st?.batteryPct, st?.freeMb))
            }
        }
        if (releaseAtMs != 0L && now >= releaseAtMs) {
            if (sending && unreached && readyAtMs == 0L) stillRecording()
            release()
        }
        schedule()
    }

    private fun startIfCharged(s: CameraSettings, now: Long) {
        val low = s.lowBatteryPct
        if (low > 0) {
            if (readyAtMs == 0L) return   // still connecting
            val battery = status()?.batteryPct
            if (battery == null && now - readyAtMs < BATTERY_WAIT_MS) return
            if (battery != null && battery <= low) {
                dueAtMs = 0L; overheated = false
                tell("Your camera isn't recording", "${name(s)} is at $battery%, and you set it to stop at $low%.")
                return
            }
        }
        dueAtMs = 0L
        start(now)
    }

    private fun setPlan(p: CameraPlan?) {
        val a = app ?: return
        _plan.value = p
        CameraNotices.alarm(a, p?.atMs)
        if (p is CameraPlan.Stop) CameraNotices.waiting(a, p.atMs - clock()) else CameraNotices.waitOver(a)
        schedule()
    }

    /** One timer, for whatever comes first. */
    private fun schedule() {
        main.removeCallbacks(tick)
        val now = clock()
        val next = listOfNotNull(
            _plan.value?.atMs,
            // The notification counts whole minutes.
            (_plan.value as? CameraPlan.Stop)?.let { now + (it.atMs - now - 1).coerceAtLeast(0) % MIN_MS + 1 },
            checkAtMs.takeIf { it != 0L },
            releaseAtMs.takeIf { it != 0L },
            if (dueAtMs != 0L && readyAtMs != 0L) readyAtMs + BATTERY_WAIT_MS else null,
        ).minOrNull() ?: return
        main.postDelayed(tick, (next - now).coerceAtLeast(0))
    }

    private fun status() = (ActionCamera.state.value as? CameraState.Ready)?.status

    private fun name(s: CameraSettings) = s.name ?: s.kind?.label ?: "Your camera"

    private fun intoRide(now: Long): String {
        if (!riding) return ""
        val min = (now - rideAtMs) / MIN_MS
        return if (min < 1) ", less than a minute into the ride" else ", ${com.arunprakashg.pitwall.ui.videoLeft(min)} into the ride"
    }

    private fun facts(batteryPct: Int?, freeMb: Long?): String = listOfNotNull(
        batteryPct?.let { "battery $it%" },
        freeMb?.let { "${com.arunprakashg.pitwall.ui.cardSpace(it)} free" },
    ).joinToString(", ").replaceFirstChar { it.uppercase() }.let { if (it.isEmpty()) "" else " $it." }

    private fun tell(title: String, text: String) {
        val a = app ?: return
        BikeLog.i(TAG, "$title: $text")
        if (CameraSettings(a).tellIfStops) CameraNotices.tell(a, title, text)
    }
}
