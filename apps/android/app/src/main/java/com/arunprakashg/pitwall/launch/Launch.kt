package com.arunprakashg.pitwall.launch

import android.content.Context
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Field
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.Telemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LaunchTarget(val key: String, val label: String, val from: Int, val to: Int) {
    ZeroTo60("0-60", "0–60", 0, 60),
    ZeroTo100("0-100", "0–100", 0, 100),
    SixtyTo100("60-100", "60–100", 60, 100),
}

/** A point on the speed-against-time trace, ms since the timer started. */
class TracePoint(val ms: Long, val kmh: Int)

sealed interface LaunchState {
    data object Idle : LaunchState
    /** Waiting to stand still (or, rolling, to drop under the start speed). */
    data class Armed(val target: LaunchTarget) : LaunchState
    /** Standing still, or below the start speed: the next move starts the clock. */
    data class Ready(val target: LaunchTarget) : LaunchState
    data class Running(val target: LaunchTarget, val startMs: Long) : LaunchState
    data class Done(
        val target: LaunchTarget, val ms: Long, val bestMs: Long, val newBest: Boolean,
        val trace: List<TracePoint>, val clusterZeroTo60Ms: Long?,
        /** Timed on the demo bike, so it was shown and not kept. */
        val demo: Boolean = false,
    ) : LaunchState
    data class Cancelled(val target: LaunchTarget, val reason: String) : LaunchState
}

/**
 * Times a launch from the bike's own speed frames, about ten a second, interpolating the
 * moment the target speed was crossed, which is good to about a tenth of a second. Braking a run over [MAX_RUN_MS] or
 * a second without speed cancels it: the crossing could be anywhere in that second.
 * Only the rider's own bike sets a best: the demo's run is invented.
 */
object Launch {
    private const val MAX_RUN_MS = 30_000L
    const val QUIET_MS = 1_000L

    private val _state = MutableStateFlow<LaunchState>(LaunchState.Idle)
    val state: StateFlow<LaunchState> = _state.asStateFlow()

    /** The trace of the run in progress, for the live chart. */
    private val _live = MutableStateFlow<List<TracePoint>>(emptyList())
    val live: StateFlow<List<TracePoint>> = _live.asStateFlow()

    @Volatile private var settings: Settings? = null
    private var trace = ArrayList<TracePoint>()
    private var prevMs = 0L
    private var prevKmh = -1

    @Synchronized
    fun arm(context: Context, target: LaunchTarget) {
        settings = Settings(context)
        prevKmh = -1
        _live.value = emptyList()
        _state.value = LaunchState.Armed(target)
    }

    @Synchronized
    fun cancel() {
        _state.value = LaunchState.Idle
        _live.value = emptyList()
    }

    /** The bike has gone quiet. A run ends; one still waiting to start waits for the bike to come back. */
    private fun lost() {
        prevKmh = -1
        when (val st = _state.value) {
            is LaunchState.Running -> _state.value = LaunchState.Cancelled(st.target, "The bike went quiet, so the run was cancelled")
            is LaunchState.Ready -> _state.value = LaunchState.Armed(st.target)
            else -> Unit
        }
    }

    /** Ends the run if the bike's last speed is over [QUIET_MS] old. False while speeds still come: only the phone was slow. */
    @Synchronized
    fun lostIfQuiet(now: Long): Boolean {
        if (_state.value is LaunchState.Running && now - prevMs <= QUIET_MS) return false
        lost()
        return true
    }

    @Synchronized
    fun onFrame(from: Source, frame: ByteArray, t: Telemetry, now: Long) {
        var st = _state.value
        if (st is LaunchState.Idle || st is LaunchState.Done || st is LaunchState.Cancelled) return
        if (st is LaunchState.Running && t[Field.BRAKE] == 1) { _state.value = LaunchState.Cancelled(st.target, "Braking cancelled the run"); return }
        // The other frames say nothing new about the speed, and would put an old one at a later time.
        if (!Frame.isLive(frame)) return
        // Every speed frame counts, not just changes: at rest the speed never changes, but the
        // last frame at rest is when a standing start begins.
        val kmh = t[Field.SPEED_KMH]
        if (kmh == Telemetry.UNKNOWN) return
        if (prevKmh >= 0 && now - prevMs > QUIET_MS) {
            lost()
            st = _state.value
        }
        val lastMs = prevMs
        val lastKmh = prevKmh
        prevMs = now
        prevKmh = kmh

        when (st) {
            is LaunchState.Armed -> if (below(st.target, kmh)) _state.value = LaunchState.Ready(st.target)
            is LaunchState.Ready -> {
                val target = st.target
                if (!below(target, kmh) && lastKmh >= 0) {
                    // Standing starts count from the last frame at rest; rolling ones from the crossing.
                    val start = if (target.from == 0) lastMs else cross(lastMs, lastKmh, now, kmh, target.from)
                    trace = arrayListOf(TracePoint(0, if (target.from == 0) 0 else target.from), TracePoint(now - start, kmh))
                    _live.value = trace.toList()
                    _state.value = LaunchState.Running(target, start)
                    if (kmh >= target.to) finish(target, start, cross(lastMs, lastKmh, now, kmh, target.to), t, from)
                }
            }
            is LaunchState.Running -> {
                val target = st.target
                if (now - st.startMs > MAX_RUN_MS) { _state.value = LaunchState.Cancelled(target, "Took longer than 30 s"); return }
                if (kmh < lastKmh - 5) { _state.value = LaunchState.Cancelled(target, "Speed dropped, so the run was cancelled"); return }
                trace.add(TracePoint(now - st.startMs, kmh))
                _live.value = trace.toList()
                if (kmh >= target.to) finish(target, st.startMs, cross(lastMs, lastKmh, now, kmh, target.to), t, from)
            }
            else -> Unit
        }
    }

    private fun below(target: LaunchTarget, kmh: Int) = if (target.from == 0) kmh == 0 else kmh < target.from

    /** When speed crossed [at] between two frames, by straight-line interpolation. */
    private fun cross(t0: Long, v0: Int, t1: Long, v1: Int, at: Int): Long =
        if (v1 <= v0) t1 else t0 + ((t1 - t0) * (at - v0).toDouble() / (v1 - v0)).toLong().coerceIn(0, t1 - t0)

    private fun finish(target: LaunchTarget, startMs: Long, endMs: Long, t: Telemetry, from: Source) {
        val ms = (endMs - startMs).coerceAtLeast(1)
        val s = settings
        val best = s?.launchBestMs(target.key) ?: 0L
        val own = from == Source.Bike
        val newBest = own && (best == 0L || ms < best)
        if (newBest) {
            s?.setLaunchBestMs(target.key, ms)
            s?.setLaunchBestTrace(target.key, trace.joinToString(",") { "${it.ms}:${it.kmh}" })
        }
        val cluster = t[Field.ZERO_TO_60_DECI_S].takeIf { it > 0 && target == LaunchTarget.ZeroTo60 }?.let { it * 100L }
        _state.value = LaunchState.Done(target, ms, if (newBest) ms else best, newBest, trace.toList(), cluster, demo = !own)
    }
}
