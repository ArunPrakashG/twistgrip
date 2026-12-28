package com.arunprakashg.pitwall.cluster

import android.content.Context
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.ClusterFrames
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * What the cluster is told once per switch-on (the rider name, the rider's own message and the playing track), plus the
 * link figures the Cluster screen shows. The stock app sends the name five times, 400 ms apart,
 * right after linking; the cluster draws it under WELCOME at the next switch-on.
 */
object ClusterSetup {
    private const val TAG = "ClusterSetup"
    private const val NAME_REPEATS = 5
    private const val NAME_GAP_MS = 400L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Bumped when the bike confirms a switch-on or the link figures change, so screens re-read [Settings]. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    @Volatile private var day = ""
    @Volatile private var sentToday = 0

    /** Changes the bike hasn't been sent yet. They go at the next switch-on. */
    fun pending(s: Settings): Int {
        var n = 0
        if (ClusterFrames.clusterText(s.riderName) != (s.sentRiderName ?: "")) n++
        if (s.labsMessage && ClusterFrames.clusterText(s.customMessage) != (s.sentMessage ?: "")) n++
        return n
    }

    /** The bike started talking: a new link, or the cluster waking on an old one. */
    fun onSwitchOn(context: Context) {
        val s = Settings(context)
        s.linkStartMs = System.currentTimeMillis()
        val name = ClusterFrames.clusterText(s.riderName)
        val message = if (s.labsMessage) ClusterFrames.clusterText(s.customMessage) else ""
        scope.launch {
            if (name.isNotEmpty()) {
                repeat(NAME_REPEATS) {
                    Cluster.send(ClusterFrames.riderName(name))
                    delay(NAME_GAP_MS)
                }
            }
            if (message.isNotEmpty()) Cluster.send(ClusterFrames.customMessage(message))
            withContext(Dispatchers.Main) { Labs.resend() }
            if (Live.source == Source.Bike) {   // with the demo the frames are only logged
                s.sentRiderName = name
                if (s.labsMessage) s.sentMessage = message
            }
            BikeLog.i(TAG, "switch-on: name ${if (name.isEmpty()) "none" else "sent"}${if (message.isNotEmpty()) ", message sent" else ""}")
            _version.value++
        }
    }

    /** The bike went quiet (asleep or out of range). */
    fun onSleep(context: Context, lastFrameMs: Long) {
        if (lastFrameMs == 0L) return
        val s = Settings(context)
        s.linkEndMs = lastFrameMs
        saveCount(s)
        _version.value++
    }

    /** One frame written to the bike, keep-alives included. Called on the link thread. */
    fun countSent(context: Context) {
        val today = LocalDate.now().toString()
        if (today != day) {
            val s = Settings(context)
            day = today
            sentToday = if (s.sentDay == today) s.sentCount else 0
        }
        sentToday++
        if (sentToday % 50 == 0) saveCount(Settings(context))
    }

    fun sentToday(context: Context): Int {
        val today = LocalDate.now().toString()
        if (day == today) return sentToday
        val s = Settings(context)
        return if (s.sentDay == today) s.sentCount else 0
    }

    /** Settings changed on the Cluster screen. */
    fun changed() { _version.value++ }

    private fun saveCount(s: Settings) {
        if (day.isEmpty()) return
        s.sentDay = day
        s.sentCount = sentToday
    }
}
