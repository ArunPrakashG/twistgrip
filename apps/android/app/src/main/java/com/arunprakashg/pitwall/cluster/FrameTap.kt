package com.arunprakashg.pitwall.cluster

import com.arunprakashg.pitwall.live.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The last few hundred plain frames in both directions, for the frame inspector. Written from the
 * link and demo threads; the screen polls [snapshot] a few times a second instead of observing
 * every frame.
 */
object FrameTap {
    /** One frame. [atMs] is wall time; [out] is phone to bike; [bytes] is plain (un-XORed). */
    class Tapped(val atMs: Long, val out: Boolean, val bytes: ByteArray, val source: Source)

    private const val MAX = 400

    private val ring = ArrayDeque<Tapped>(MAX)

    /** Bumped on every frame, so a poller can skip work when nothing arrived. */
    @Volatile var version = 0L
        private set

    private val inbound = CopyOnWriteArrayList<(ByteArray) -> Unit>()

    /** Calls [onFrame] with each plain frame from the bike, on the thread that received it. Returns the way to stop. */
    fun listen(onFrame: (ByteArray) -> Unit): () -> Unit {
        inbound.add(onFrame)
        return { inbound.remove(onFrame) }
    }

    fun add(out: Boolean, plain: ByteArray, source: Source) {
        val t = Tapped(System.currentTimeMillis(), out, plain.copyOf(), source)
        synchronized(ring) {
            if (ring.size >= MAX) ring.removeFirst()
            ring.addLast(t)
            version++
        }
        if (!out && source == Source.Bike) inbound.forEach { it(t.bytes) }
    }

    /** [version] sampled every [everyMs] of real time, only when it changed. */
    fun ticks(everyMs: Long = 250): Flow<Long> = flow {
        while (true) { emit(version); delay(everyMs) }
    }.flowOn(Dispatchers.Default).distinctUntilChanged()

    fun snapshot(): List<Tapped> = synchronized(ring) { ring.toList() }

    fun clear() = synchronized(ring) { ring.clear(); version++ }
}
