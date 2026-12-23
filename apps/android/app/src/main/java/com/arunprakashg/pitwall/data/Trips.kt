package com.arunprakashg.pitwall.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject

/** One rider-made trip meter. Distance comes from the bike's odometer, fuel from the FuelFlow estimate. */
data class Trip(
    val id: Long,
    val name: String,
    val createdMs: Long,
    val running: Boolean = true,
    val km: Double = 0.0,
    val movingMs: Long = 0L,
    val litres: Double = 0.0,
    val topKmh: Int = 0,
) {
    val avgKmh: Double get() = if (movingMs > 0) km / (movingMs / 3_600_000.0) else 0.0
    /** Estimated km/l; null until there is distance and fuel to divide. */
    val kmpl: Double? get() = if (km >= 0.2 && litres > 0.01) km / litres else null

    fun toJson() = JSONObject()
        .put("id", id).put("name", name).put("created", createdMs).put("running", running)
        .put("km", km).put("moving", movingMs).put("litres", litres).put("top", topKmh)

    companion object {
        fun from(o: JSONObject) = Trip(
            o.getLong("id"), o.getString("name"), o.getLong("created"), o.optBoolean("running", false),
            o.optDouble("km", 0.0), o.optLong("moving", 0L), o.optDouble("litres", 0.0), o.optInt("top", 0),
        )
    }
}

/**
 * Any number of trip meters. Every running trip counts the same frames, so "Trip A" and "Tank"
 * can run side by side. Persisted in preferences; written at most every [WRITE_EVERY_MS] while
 * counting, and at once on any rider action.
 */
object Trips {
    private const val PREFS = "trips"
    private const val WRITE_EVERY_MS = 10_000L
    /** A gap longer than this between frames (link dropout) is not counted as moving time. */
    private const val MAX_GAP_MS = 1_500L

    val list = mutableStateListOf<Trip>()
    private var prefs: SharedPreferences? = null
    private var lastOdoDeci = -1
    private var lastLitres = 0.0
    private var lastMs = 0L
    private var wroteMs = 0L

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        val arr = runCatching { JSONArray(p.getString("trips", "[]")) }.getOrDefault(JSONArray())
        // Anything that was running when the app died starts paused, so it cannot count a gap.
        for (i in 0 until arr.length()) runCatching { Trip.from(arr.getJSONObject(i)) }.getOrNull()?.let { list.add(it.copy(running = it.running)) }
    }

    fun create(name: String, now: Long = System.currentTimeMillis()): Trip {
        val n = name.trim().ifEmpty { "Trip ${list.size + 1}" }
        val t = Trip(id = now, name = n, createdMs = now)
        list.add(0, t)
        save()
        return t
    }

    private fun edit(id: Long, f: (Trip) -> Trip) {
        val i = list.indexOfFirst { it.id == id }
        if (i >= 0) { list[i] = f(list[i]); save() }
    }

    fun setRunning(id: Long, running: Boolean) = edit(id) { it.copy(running = running) }
    fun reset(id: Long) = edit(id) { it.copy(km = 0.0, movingMs = 0L, litres = 0.0, topKmh = 0) }
    fun rename(id: Long, name: String) = edit(id) { it.copy(name = name.trim().ifEmpty { it.name }) }
    fun delete(id: Long) { list.removeAll { it.id == id }; save() }

    /**
     * Called for every changed live frame. [sessionLitres] is the running FuelFlow total for the
     * session, so the trip gets the difference since the last frame.
     */
    fun onFrame(nowMs: Long, odoDeciKm: Int, speedKmh: Int, sessionLitres: Double) {
        if (list.isEmpty() || odoDeciKm < 0) { lastOdoDeci = odoDeciKm; lastLitres = sessionLitres; lastMs = nowMs; return }
        val dOdo = if (lastOdoDeci >= 0 && odoDeciKm >= lastOdoDeci) (odoDeciKm - lastOdoDeci) / 10.0 else 0.0
        val dLitres = (sessionLitres - lastLitres).coerceAtLeast(0.0)
        val dMs = nowMs - lastMs
        val moving = speedKmh >= 3 && lastMs != 0L && dMs in 1..MAX_GAP_MS
        lastOdoDeci = odoDeciKm; lastLitres = sessionLitres; lastMs = nowMs
        if (dOdo == 0.0 && dLitres == 0.0 && !moving) return
        for (i in list.indices) {
            val t = list[i]
            if (!t.running) continue
            list[i] = t.copy(
                km = t.km + dOdo,
                litres = t.litres + dLitres,
                movingMs = t.movingMs + if (moving) dMs else 0L,
                topKmh = maxOf(t.topKmh, speedKmh),
            )
        }
        if (nowMs - wroteMs >= WRITE_EVERY_MS) { wroteMs = nowMs; save() }
    }

    /** The bike came or went: the fuel count starts again from nothing. The odometer carries on, so the distance ridden without the phone still counts. */
    fun onSourceChanged() { lastLitres = 0.0; lastMs = 0L; save() }

    private fun save() {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs?.edit()?.putString("trips", arr.toString())?.apply()
    }
}
