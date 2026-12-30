package com.arunprakashg.pitwall.cluster

import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.CallStatus
import com.arunprakashg.pitwall.protocol.ClusterFrames
import com.arunprakashg.pitwall.protocol.Frame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDateTime

/**
 * Everything the phone tells the cluster. Features hand plain frames to [send]; the link drains
 * them one at a time between keep-alives (the cluster takes one write-with-response in flight).
 *
 * Frames reach the queue only while the real bike is the live source. With the demo running they
 * are logged and dropped, which is what lets Diagnostics and the flows exercise every feature
 * without a bike.
 */
object Cluster {
    /** One outbound frame, for Diagnostics. [toBike] is false when nothing was linked to receive it. */
    data class Sent(val atMs: Long, val text: String, val toBike: Boolean)

    private const val QUEUE_MAX = 16
    private const val LOG_MAX = 30
    private val LATEST_ONLY = listOf(ClusterFrames.ID_NAV, ClusterFrames.ID_MUSIC_TITLE, ClusterFrames.ID_MUSIC_ARTIST, ClusterFrames.ID_MUSIC_ALBUM).map { it.toByte() }

    private val queue = ArrayDeque<ByteArray>()
    private val _sent = MutableStateFlow<List<Sent>>(emptyList())
    val sent: StateFlow<List<Sent>> = _sent.asStateFlow()

    /** 5B 4A byte 15, carried by every keep-alive. */
    @Volatile var callStatus = CallStatus.IDLE
        private set

    /** 5B 4A byte 10. */
    @Volatile var missedCalls = 0
        private set

    /** The phone's signal bars, 0 to 4, and battery, set by [PhoneStatus] and carried by every keep-alive. */
    @Volatile var phoneSignal = 0
    @Volatile var phoneBatteryPct = 100

    /**
     * False for a model whose outbound frames haven't been captured on that bike ([com.arunprakashg.pitwall.protocol.ModelProfile.clusterFeatures]).
     * The keep-alive still goes; everything else is logged and dropped. Set by the link when it starts.
     */
    @Volatile var featuresEnabled = true

    /** The model's 5B 4A layout, set by the link when it starts. */
    @Volatile var statusLayout = com.arunprakashg.pitwall.protocol.ModelProfile.StatusLayout.CALL_STATE_AT_15

    /** Set by the link: called after a frame is queued, from any thread. */
    @Volatile var pump: (() -> Unit)? = null

    /** Queue a plain frame for the bike (or only log it when no bike is live). */
    fun send(frame: ByteArray) {
        val toBike = Live.source == Source.Bike && featuresEnabled
        log(Sent(System.currentTimeMillis(), ClusterFrames.describe(frame), toBike))
        if (toBike) enqueue(frame)
    }

    /** Send a frame the cluster has already been told, to keep it on show. Not logged, or it would fill the log. */
    fun repeat(frame: ByteArray) {
        if (Live.source == Source.Bike && featuresEnabled) enqueue(frame)
    }

    private fun enqueue(frame: ByteArray) {
        synchronized(queue) {
            // Only the latest step and song matter, and on a slow link repeats must not push a caller out.
            if (frame[1] in LATEST_ONLY) queue.removeAll { it[1] == frame[1] }
            if (queue.size >= QUEUE_MAX) queue.removeFirst()   // stale nav or caller frames, newest wins
            queue.addLast(frame.copyOf())
        }
        pump?.invoke()
    }

    /** Next queued plain frame, or null. Called by the link on its own thread. */
    fun poll(): ByteArray? = synchronized(queue) { queue.removeFirstOrNull() }

    /** Drop anything not yet written, when the link goes down. */
    fun clearQueue() = synchronized(queue) { queue.clear() }

    /** Change what the keep-alive says about calls, and say it now rather than in up to 2 s. */
    fun setCall(status: Int, missed: Int = missedCalls) {
        if (status == callStatus && missed == missedCalls) return
        callStatus = status
        missedCalls = missed.coerceIn(0, 99)
        send(statusFrame())
    }

    /** Plain 5B 4A for [now] with the current call state. A fresh array: the GATT stack keeps it. */
    fun statusFrame(now: LocalDateTime = LocalDateTime.now()): ByteArray = ByteArray(Frame.SIZE).also {
        Frame.writePhoneStatus(
            it, now.hour, now.minute, now.second, now.dayOfMonth, now.monthValue, now.year,
            callStatus, missedCalls, statusLayout, phoneSignal, phoneBatteryPct,
        )
    }

    fun clearLog() { _sent.value = emptyList() }

    private fun log(s: Sent) {
        _sent.update { (it + s).takeLast(LOG_MAX) }
    }
}
