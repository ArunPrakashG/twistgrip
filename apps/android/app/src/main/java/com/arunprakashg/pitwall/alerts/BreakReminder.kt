package com.arunprakashg.pitwall.alerts

/**
 * How long the rider has gone without a real stop, for the break reminder. Lights and traffic don't count as
 * a stop, and neither does a quick fill-up: only [REST_MS] without moving does. Frames missing for that long
 * count as one too, since nobody knows what happened in between.
 */
internal class BreakReminder {
    private var since = 0L
    private var lastMoving = 0L
    private var steadySince = 0L
    private var reminded = false

    /** Minutes ridden without a stop when it is time to say so, once per stretch; null otherwise. */
    fun onFrame(speed: Int, now: Long, on: Boolean, afterMin: Int): Int? {
        if (speed >= MOVING_KMH) {
            if (lastMoving == 0L || now - lastMoving >= REST_MS) { since = now; reminded = false }
            lastMoving = now
        }
        if (speed >= STEADY_KMH) { if (steadySince == 0L) steadySince = now } else steadySince = 0L
        if (!on || reminded || since == 0L || now - since < afterMin * 60_000L) return null
        // Crawling along, there is nowhere to stop: wait until the road opens up.
        if (steadySince == 0L || now - steadySince < STEADY_MS) return null
        reminded = true
        return ((now - since) / 60_000).toInt()
    }

    fun reset() { since = 0L; lastMoving = 0L; steadySince = 0L; reminded = false }

    companion object {
        /** Standing still this long is a real stop. */
        const val REST_MS = 10 * 60_000L
        const val MOVING_KMH = 5
        const val STEADY_KMH = 30
        const val STEADY_MS = 15_000L
    }
}
