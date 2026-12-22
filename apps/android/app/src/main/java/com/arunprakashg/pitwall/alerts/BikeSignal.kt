package com.arunprakashg.pitwall.alerts

/**
 * How the link's signal compares with what it was beside the parked bike. It never claims metres: a body
 * or a wall between the phone and the bike moves one reading by 10 dB or more, so this works on the median
 * of the last few and only says "well below where it started".
 *
 * The levels come from how Bluetooth fades in general, about 20 dB for ten times the distance. They haven't
 * been tuned on a real walk away from the bike yet; the log shows the readings so they can be.
 */
internal class BikeSignal {
    private val window = ArrayDeque<Int>(WINDOW)
    private var lastMs = 0L
    private var farSince = 0L

    /** The strongest level since the bike stopped, in dBm: the rider beside it. 0 until there are enough readings. */
    var near = 0
        private set
    /** The level now, in dBm; 0 until there are enough readings. */
    var level = 0
        private set

    val known get() = near != 0
    /** On the way out: not far yet, but if the link dies now, distance is the likely reason. */
    val fading get() = known && near - level >= FADING_DB
    /** Back beside the bike, whatever pocket the phone is in now. */
    val isNear get() = known && (near - level <= BACK_DB || level >= BACK_DBM)

    fun isFar(now: Long) = farSince != 0L && now - farSince >= FAR_MS

    fun add(rssi: Int, now: Long) {
        if (rssi !in -126..-1) return   // 127 is "not available"
        if (now - lastMs > GAP_MS) window.clear()   // the link was away; don't mix then with now
        lastMs = now
        if (window.size == WINDOW) window.removeFirst()
        window.addLast(rssi)
        if (window.size < WINDOW) return
        level = window.sorted()[WINDOW / 2]
        if (near == 0 || level > near) near = level
        val far = near - level >= FAR_DB && level <= FAR_DBM
        farSince = if (!far) 0L else if (farSince == 0L) now else farSince
    }

    fun reset() {
        window.clear(); lastMs = 0L; farSince = 0L; near = 0; level = 0
    }

    companion object {
        private const val WINDOW = 3
        private const val GAP_MS = 15_000L
        /** Far: this much below the level beside the bike, and weak in its own right, for [FAR_MS]. */
        const val FAR_DB = 18
        const val FAR_DBM = -82
        const val FAR_MS = 4_000L
        const val FADING_DB = 10
        private const val BACK_DB = 8
        private const val BACK_DBM = -72
    }
}
