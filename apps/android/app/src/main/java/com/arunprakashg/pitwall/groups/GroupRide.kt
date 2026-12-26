package com.arunprakashg.pitwall.groups

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.arunprakashg.pitwall.account.Account
import com.arunprakashg.pitwall.account.Accounts
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.cluster.Cluster
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.live.LiveSession
import com.arunprakashg.pitwall.data.live.LiveTrailPoint
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.ClusterFrames
import com.arunprakashg.pitwall.protocol.Telemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.random.Random

/** Everything the live screen shows. A null gap means there's nothing to measure yet. */
data class RiderView(
    val short: Int, val user: String, val name: String, val lead: Boolean, val sweep: Boolean, val me: Boolean,
    val speedKmh: Int, val status: Int, val fuelLow: Boolean, val otherRoad: Boolean, val ageS: Int?, val gapM: Int?,
)

data class GroupRideView(val session: String, val groupId: String, val title: String, val connected: Boolean, val riders: List<RiderView>, val ended: Boolean)

/**
 * The phone's side of a live group ride. Everything here is offline first: positions go to a queue in the database,
 * the socket drains it when it can, and when the room comes back it says what it already has. The ride itself is
 * recorded as normal and syncs afterwards, so nothing here can lose a ride.
 */
object GroupRide {
    private const val TAG = "GroupRide"
    private const val TRAIL_SPACING_M = 100.0
    private const val MAX_ACCURACY_M = 50f
    private const val FIX_FRESH_MS = 10_000L
    private const val TICK_MS = 2_000L
    /** The server sends a room frame every 2 s; this long with nothing means the connection is dead. */
    private const val SILENT_MS = 15_000L
    private const val BACKOFF_MIN_MS = 1_000L
    private const val BACKOFF_MAX_MS = 30_000L
    private const val KEEP_SESSIONS_MS = 60L * 86_400_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Positions are taken one at a time, in the order the GPS gave them: their numbers are the order of the road. */
    private val positions = Mutex()
    private val inOrder = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val lock = Mutex()
    private val _state = MutableStateFlow<GroupRideView?>(null)
    val state: StateFlow<GroupRideView?> = _state.asStateFlow()

    /** What crossed the socket this run, to check the plan's estimate of under 1 MB an hour. */
    @Volatile internal var bytesSent = 0L
    @Volatile internal var bytesReceived = 0L

    private val client by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).build() }

    private var app: Context? = null
    private var session: LiveSession? = null
    private var runner: Job? = null
    private var socket: WebSocket? = null
    private var alerts = RideAlerts()
    private var wake = Channel<Unit>(Channel.CONFLATED)
    private var network: ConnectivityManager.NetworkCallback? = null

    private var you = -1
    private var acked = 0L
    private var inFlight = false
    private var lastTrail: Pair<Double, Double>? = null
    private var lastSeq = 0L
    private var fix: Pair<Double, Double>? = null
    private var fixAtMs = 0L
    private var roster: List<Frames.Member> = emptyList()
    private var heardMs = 0L

    /** Starts feeding a ride the rider has already joined over HTTP. */
    suspend fun begin(context: Context, sessionId: String, groupId: String, title: String) {
        val a = context.applicationContext
        val dao = PitwallDb.get(a).live()
        val now = System.currentTimeMillis()
        dao.forgetBefore(now - KEEP_SESSIONS_MS)
        val existing = dao.current()?.takeIf { it.id == sessionId }
        val s = existing ?: LiveSession(sessionId, groupId, title, now).also { dao.put(it) }
        run(a, s)
    }

    /** Picks a ride back up after the process was killed. */
    fun resume(context: Context) {
        val a = context.applicationContext
        if (!Account(a).exists) return
        scope.launch {
            val s = PitwallDb.get(a).live().current() ?: return@launch
            if (session?.id != s.id) run(a, s)
        }
    }

    private suspend fun run(a: Context, s: LiveSession) {
        stopSocket()
        val dao = PitwallDb.get(a).live()
        val last = dao.lastPoint(s.id)
        lock.withLock {
            app = a
            session = s
            alerts = RideAlerts()
            you = -1
            acked = 0
            inFlight = false
            roster = emptyList()
            lastSeq = last?.seq ?: 0
            lastTrail = last?.let { it.lat to it.lon }
            bytesSent = 0
            bytesReceived = 0
        }
        _state.value = GroupRideView(s.id, s.groupId, s.title, connected = false, riders = emptyList(), ended = false)
        wake = Channel(Channel.CONFLATED)
        watchNetwork(a)
        runner = scope.launch { connectLoop(this, a, s) }
    }

    /** The rider has left, or the ride is over: stop, and clear the queue. */
    suspend fun finish() {
        val a = app
        val s = session
        stopSocket()
        session = null
        _state.value = null
        if (a != null && s != null) {
            val dao = PitwallDb.get(a).live()
            dao.left(s.id, System.currentTimeMillis())
            dao.clearTrail(s.id)
        }
    }

    private suspend fun stopSocket() {
        runner?.cancelAndJoin()
        runner = null
        socket?.cancel()
        socket = null
        network?.let { n -> app?.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(n) }
        network = null
    }

    private fun watchNetwork(a: Context) {
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) { wake.trySend(Unit) }
        }
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        runCatching { a.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(request, cb) }.onSuccess { network = cb }
    }

    private suspend fun connectLoop(run: CoroutineScope, a: Context, s: LiveSession) {
        var backoff = BACKOFF_MIN_MS
        var renewed = false
        while (run.isActive) {
            val closed = Channel<Int>(Channel.CONFLATED)
            // A phone restored from backup has the account but no session yet.
            val token = Account(a).token ?: if (Accounts.renew(a)) Account(a).token ?: return else return
            val req = Request.Builder().url("${Accounts.base}/live/${s.id}").header("Authorization", "Bearer $token").build()
            val ws = client.newWebSocket(req, Listener(s, closed))
            socket = ws
            val tick = run.launch { ticker(ws) }
            val code = closed.receive()
            tick.cancel()
            ws.cancel()
            socket = null
            setConnected(false)
            when (code) {
                // Not riding any more, or the ride is over. Nothing to retry.
                403, 404, 409 -> {
                    _state.value = _state.value?.copy(ended = true)
                    PitwallDb.get(a).live().let { it.left(s.id, System.currentTimeMillis()); it.clearTrail(s.id) }
                    return
                }
                // The session lapsed: a new one from the account secret, then straight back in. Once only:
                // refused again with a fresh session means something else is wrong.
                401 -> if (renewed || !Accounts.renew(a)) return else { renewed = true; continue }
                CONNECTED -> { backoff = BACKOFF_MIN_MS; renewed = false }
            }
            // Backoff with jitter so a whole group doesn't return at once, but straight away when the network does.
            withTimeoutOrNull(backoff / 2 + Random.nextLong(backoff / 2 + 1)) { wake.receive() }
            backoff = (backoff * 2).coerceAtMost(BACKOFF_MAX_MS)
        }
    }

    private suspend fun ticker(ws: WebSocket) {
        heardMs = System.currentTimeMillis()
        while (true) {
            delay(TICK_MS)
            if (System.currentTimeMillis() - heardMs > SILENT_MS) {
                BikeLog.i(TAG, "nothing from the room; reconnecting")
                ws.cancel()
                return
            }
            sendState(ws)
        }
    }

    private suspend fun sendState(ws: WebSocket) {
        val s = session ?: return
        // Not knowing is not standing still: say nothing, and the others see "No signal", as when the phone drops out.
        if (Live.lostWhileMoving()) { pump(s); return }
        // A fix only once the queue is empty: the line needs positions in order.
        val queueEmpty = lock.withLock { !inFlight && acked >= lastSeq }
        val fresh = fix?.takeIf { queueEmpty && System.currentTimeMillis() - fixAtMs < FIX_FRESH_MS }
        val onBike = Live.source != Source.None
        val status = when {
            !onBike || Live.rpm.intValue == 0 -> Frames.STATUS_ENGINE_OFF
            Live.speed.intValue >= 3 -> Frames.STATUS_MOVING
            else -> Frames.STATUS_STOPPED
        }
        val fuel = Live.uprightFuelPct.intValue
        val frame = Frames.state(Live.speed.intValue, status, fuel != Telemetry.UNKNOWN && fuel <= FUEL_LOW_PCT, fresh)
        if (ws.send(frame.toByteString())) bytesSent += frame.size + WS_OVERHEAD
        pump(s)
    }

    /** A position from the ride's GPS. */
    fun onLocation(lat: Double, lon: Double, accuracyM: Float?) {
        val s = session ?: return
        val a = app ?: return
        if (_state.value?.ended == true) return
        if (accuracyM != null && accuracyM > MAX_ACCURACY_M) return
        fix = lat to lon
        fixAtMs = System.currentTimeMillis()
        inOrder.launch {
            positions.withLock {
                val seq = lock.withLock {
                    val last = lastTrail
                    if (last != null && metres(last, lat to lon) < TRAIL_SPACING_M) return@launch
                    lastTrail = lat to lon
                    ++lastSeq
                }
                PitwallDb.get(a).live().add(LiveTrailPoint(s.id, seq, lat, lon))
            }
            pump(s)
        }
    }

    private fun metres(a: Pair<Double, Double>, b: Pair<Double, Double>): Double =
        hypot((a.first - b.first) * 110_540.0, (a.second - b.second) * 111_320.0 * cos(Math.toRadians(a.first)))

    /** Sends the next batch of the queue, one frame at a time, each after the last was acknowledged. */
    private suspend fun pump(s: LiveSession) {
        val a = app ?: return
        val ws = socket ?: return
        lock.withLock {
            if (inFlight || you < 0) return
            val points = PitwallDb.get(a).live().trailAfter(s.id, acked, Frames.MAX_TRAIL_BATCH)
            if (points.isEmpty()) return
            inFlight = true
            val frame = Frames.trail(points.map { Frames.Point(it.seq, it.lat, it.lon) })
            if (ws.send(frame.toByteString())) bytesSent += frame.size + WS_OVERHEAD else inFlight = false
        }
    }

    private fun setConnected(on: Boolean) {
        _state.value = _state.value?.let { if (it.connected != on) it.copy(connected = on) else it }
    }

    private class Listener(val s: LiveSession, val closed: Channel<Int>) : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            if (webSocket !== socket && socket != null) return
            heardMs = System.currentTimeMillis()
            bytesReceived += bytes.size + WS_OVERHEAD
            val f = ByteBuffer.wrap(bytes.toByteArray())
            scope.launch {
                when (f.get().toInt() and 0xFF) {
                    Frames.WELCOME -> {
                        val w = Frames.welcome(f)
                        lock.withLock { you = w.you; acked = w.acked; inFlight = false }
                        setConnected(true)
                        pump(s)
                    }
                    Frames.ACK -> {
                        val seq = Frames.ack(f)
                        lock.withLock { acked = seq; inFlight = false }
                        pump(s)
                    }
                    Frames.ROSTER -> lock.withLock { roster = Frames.roster(f) }
                    Frames.ROOM -> show(Frames.room(f))
                    Frames.ENDED -> {
                        _state.value = _state.value?.copy(ended = true)
                        closed.trySend(409)
                    }
                }
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { closed.trySend(CONNECTED) }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { closed.trySend(response?.code ?: FAILED) }
    }

    private suspend fun show(room: List<Frames.Live>) {
        val (names, me) = lock.withLock { roster to you }
        val riders = room.mapNotNull { r ->
            val m = names.firstOrNull { it.short == r.short } ?: return@mapNotNull null
            RiderView(r.short, m.user, m.name, m.lead, m.sweep, r.short == me, r.speedKmh, r.status, r.fuelLow, r.otherRoad, r.ageS, r.gapM)
        }
        _state.value = _state.value?.copy(riders = riders, connected = true)
        val alert = alerts.onRoom(riders, System.currentTimeMillis()) ?: return
        val a = app ?: return
        Watch.groupAlert(a, alert)
        if (Cluster.featuresEnabled && Live.source == Source.Bike) Cluster.send(ClusterFrames.customMessage(ClusterFrames.clusterText(alert)))
    }

    /** For tests: cuts the connection as lost signal would. */
    internal fun dropConnection() { socket?.cancel() }
    internal suspend fun waitUntilAcked(atLeast: Long, timeoutMs: Long = 10_000): Boolean = withTimeoutOrNull(timeoutMs) {
        while (lock.withLock { acked } < atLeast) delay(50)
        true
    } ?: false

    private const val CONNECTED = 1000
    private const val FAILED = 0
    private const val WS_OVERHEAD = 6
    private const val FUEL_LOW_PCT = 15
}

/**
 * The few things worth saying to a rider while riding: someone has stopped for a while, fallen well behind, or is low
 * on fuel. One at a time, and never about no signal, which usually means a tunnel or a dead zone.
 */
class RideAlerts {
    private val stoppedSince = HashMap<Int, Long>()
    private val saidStopped = HashSet<Int>()
    private val saidBehind = HashSet<Int>()
    private val saidFuel = HashSet<Int>()

    fun onRoom(riders: List<RiderView>, now: Long): String? {
        var out: String? = null
        for (r in riders) {
            if (r.me) continue
            if (r.status == Frames.STATUS_STOPPED || r.status == Frames.STATUS_ENGINE_OFF) {
                val since = stoppedSince.getOrPut(r.short) { now }
                if (now - since >= STOPPED_MS && saidStopped.add(r.short)) out = out ?: "${r.name} stopped"
            } else if (r.status == Frames.STATUS_MOVING) {
                stoppedSince.remove(r.short)
                saidStopped.remove(r.short)
            }
            val gap = r.gapM
            if (gap != null && !r.otherRoad) {
                if (gap <= -BEHIND_M && saidBehind.add(r.short)) out = out ?: "${r.name} fell behind"
                else if (abs(gap) < BEHIND_M / 2) saidBehind.remove(r.short)
            }
            if (r.fuelLow && saidFuel.add(r.short)) out = out ?: "${r.name} low fuel"
        }
        return out
    }

    private companion object {
        const val STOPPED_MS = 120_000L
        const val BEHIND_M = 2_000
    }
}
