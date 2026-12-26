package com.arunprakashg.pitwall.groups

import android.os.SystemClock

/** What a rider can tell the group with one tap. [says] follows the rider's name. */
enum class SignalKind(val code: Int, val says: String) {
    Fuel(1, "needs fuel"), Break(2, "wants a break"), Wait(3, "says wait"), Help(4, "needs help");

    companion object { fun of(code: Int) = entries.firstOrNull { it.code == code } }
}

/** Whether a signal sent at [atMs] (elapsed time) still counts: five minutes, or for a call for help until it's taken back. */
private fun stands(kind: SignalKind, atMs: Long, now: Long) = kind == SignalKind.Help || now - atMs < SIGNAL_STANDS_MS

internal const val SIGNAL_STANDS_MS = 300_000L

/** Another rider's signal. */
data class RiderSignal(val kind: SignalKind, val id: Int, val atMs: Long) {
    fun stands(now: Long = SystemClock.elapsedRealtime()) = stands(kind, atMs, now)
}

/** This rider's own signal. [sent] once the room has it; [gotBy] of [outOf] other phones have it too. */
data class MySignal(val kind: SignalKind, val id: Int, val atMs: Long, val sent: Boolean = false, val gotBy: Int = 0, val outOf: Int = 0) {
    fun stands(now: Long = SystemClock.elapsedRealtime()) = stands(kind, atMs, now)
}

/** A signal that has just come in, for the cockpit to show for a while. */
data class SignalNews(val short: Int, val name: String, val kind: SignalKind, val id: Int, val atMs: Long) {
    fun fresh(now: Long = SystemClock.elapsedRealtime()) = now - atMs < SHOWN_MS

    companion object { const val SHOWN_MS = 12_000L }
}
