package com.arunprakashg.pitwall.groups

import java.nio.ByteBuffer

/** The live room's wire format; see `services/api/spec/live.md`. */
object Frames {
    const val STATE = 0x02
    const val TRAIL = 0x03
    const val SIGNAL = 0x04
    const val GOT = 0x05
    const val WELCOME = 0x10
    const val ACK = 0x11
    const val ROSTER = 0x12
    const val ROOM = 0x13
    const val ENDED = 0x14
    const val SIGNALS = 0x15
    const val MAX_TRAIL_BATCH = 64

    const val STATUS_MOVING = 0
    const val STATUS_STOPPED = 1
    const val STATUS_ENGINE_OFF = 2
    const val STATUS_NO_SIGNAL = 3

    private const val FLAG_FUEL_LOW = 1
    private const val FLAG_OTHER_ROAD = 2
    private const val HAS_FIX = 0x80
    private const val ROLE_LEAD = 1
    private const val ROLE_SWEEP = 2
    private const val GAP_UNKNOWN = Int.MAX_VALUE
    private const val AGE_NEVER = 0xFFFF

    private fun e7(deg: Double) = Math.round(deg * 1e7).toInt()

    fun state(speedKmh: Int, status: Int, fuelLow: Boolean, fix: Pair<Double, Double>?): ByteArray {
        val b = ByteBuffer.allocate(if (fix != null) 12 else 4)
        b.put(STATE.toByte()).put(speedKmh.coerceIn(0, 255).toByte()).put(status.toByte())
        b.put(((if (fuelLow) FLAG_FUEL_LOW else 0) or (if (fix != null) HAS_FIX else 0)).toByte())
        fix?.let { b.putInt(e7(it.first)).putInt(e7(it.second)) }
        return b.array()
    }

    class Point(val seq: Long, val lat: Double, val lon: Double)

    fun trail(points: List<Point>): ByteArray {
        val b = ByteBuffer.allocate(2 + points.size * 12)
        b.put(TRAIL.toByte()).put(points.size.toByte())
        for (p in points) b.putInt(p.seq.toInt()).putInt(e7(p.lat)).putInt(e7(p.lon))
        return b.array()
    }

    /** What the rider tells the group. A null [kind] takes the signal with this id back. */
    fun signal(kind: SignalKind?, id: Int, ageS: Int): ByteArray =
        ByteBuffer.allocate(8).put(SIGNAL.toByte()).put((kind?.code ?: 0).toByte()).putInt(id).putShort(ageS.coerceIn(0, 0xFFFF).toShort()).array()

    /** This phone has the signals up to this number. */
    fun got(upto: Long): ByteArray = ByteBuffer.allocate(5).put(GOT.toByte()).putInt(upto.toInt()).array()

    /** A rider's standing signal. [gotBy] and [outOf] count phones, and are only sent about the viewer's own. */
    class Signal(val short: Int, val kind: SignalKind, val id: Int, val ageS: Int, val gotBy: Int, val outOf: Int)
    class Signals(val upto: Long, val list: List<Signal>)

    fun signals(f: ByteBuffer): Signals {
        val upto = f.int.toLong() and 0xFFFFFFFFL
        val list = List(f.get().toInt() and 0xFF) {
            val short = f.get().toInt() and 0xFF
            val kind = SignalKind.of(f.get().toInt() and 0xFF)
            val id = f.int
            val age = f.short.toInt() and 0xFFFF
            val gotBy = f.get().toInt() and 0xFF
            val outOf = f.get().toInt() and 0xFF
            // A kind from a newer server is one this version has no words for.
            kind?.let { Signal(short, it, id, age, gotBy, outOf) }
        }
        return Signals(upto, list.filterNotNull())
    }

    class Welcome(val acked: Long, val you: Int)
    fun welcome(f: ByteBuffer) = Welcome(f.int.toLong() and 0xFFFFFFFFL, f.get().toInt() and 0xFF)
    fun ack(f: ByteBuffer) = f.int.toLong() and 0xFFFFFFFFL

    class Member(val short: Int, val user: String, val name: String, val lead: Boolean, val sweep: Boolean)

    fun roster(f: ByteBuffer): List<Member> = List(f.get().toInt() and 0xFF) {
        val short = f.get().toInt() and 0xFF
        val role = f.get().toInt()
        val user = java.util.UUID(f.long, f.long).toString()
        val name = ByteArray(f.get().toInt() and 0xFF).also { f.get(it) }
        Member(short, user, String(name), role and ROLE_LEAD != 0, role and ROLE_SWEEP != 0)
    }

    class Live(val short: Int, val speedKmh: Int, val status: Int, val fuelLow: Boolean, val otherRoad: Boolean, val ageS: Int?, val gapM: Int?)

    fun room(f: ByteBuffer): List<Live> = List(f.get().toInt() and 0xFF) {
        val short = f.get().toInt() and 0xFF
        val speed = f.get().toInt() and 0xFF
        val status = f.get().toInt() and 0xFF
        val flags = f.get().toInt()
        val age = f.short.toInt() and 0xFFFF
        val gap = f.int
        Live(short, speed, status, flags and FLAG_FUEL_LOW != 0, flags and FLAG_OTHER_ROAD != 0, age.takeIf { it != AGE_NEVER }, gap.takeIf { it != GAP_UNKNOWN })
    }
}
