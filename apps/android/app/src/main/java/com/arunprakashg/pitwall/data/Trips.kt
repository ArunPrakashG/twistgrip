package com.arunprakashg.pitwall.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import com.arunprakashg.pitwall.live.Live
import org.json.JSONArray
import org.json.JSONObject

/** One rider-made trip meter. Distance is how far the bike's odometer has moved, fuel comes from the FuelFlow estimate. */
data class Trip(
    val id: Long,
    val name: String,
    val createdMs: Long,
    val running: Boolean = true,
    val km: Double = 0.0,
    val movingMs: Long = 0L,
    val litres: Double = 0.0,
    val topKmh: Int = 0,
    /** The part of [km] ridden while the phone heard nothing. The odometer tells the distance; nothing tells its time or fuel. */
    val unheardKm: Double = 0.0,
    /** Each bike's odometer (0.1 km) up to which this trip has counted, by bike id. */
    val marks: Map<Long, Int> = emptyMap(),
) {
    private val heardKm: Double get() = (km - unheardKm).coerceAtLeast(0.0)
    val avgKmh: Double get() = if (movingMs > 0) heardKm / (movingMs / 3_600_000.0) else 0.0
    /** Estimated km/l; null until there is distance and fuel to divide. */
    val kmpl: Double? get() = if (heardKm >= 0.2 && litres > 0.01) heardKm / litres else null

    fun toJson() = JSONObject()
        .put("id", id).put("name", name).put("created", createdMs).put("running", running)
        .put("km", km).put("moving", movingMs).put("litres", litres).put("top", topKmh)
        .put("unheard", unheardKm).put("marks", JSONObject().also { o -> marks.forEach { (bike, odo) -> o.put(bike.toString(), odo) } })

    companion object {
        fun from(o: JSONObject) = Trip(
            o.getLong("id"), o.getString("name"), o.getLong("created"), o.optBoolean("running", false),
            o.optDouble("km", 0.0), o.optLong("moving", 0L), o.optDouble("litres", 0.0), o.optInt("top", 0),
            o.optDouble("unheard", 0.0), o.optJSONObject("marks")?.let { m -> m.keys().asSequence().associate { it.toLong() to m.getInt(it) } } ?: emptyMap(),
        )
    }
}

/**
 * Any number of trip meters. Every running trip counts the same frames, so "Trip A" and "Tank"
 * can run side by side. A running trip keeps the odometer it has counted up to, so what the bike
 * covers with the phone away, or the app closed, is added when it is next heard. Persisted in
 * preferences; written at most every [WRITE_EVERY_MS] while counting, and at once on any rider action.
 */
object Trips {
    private const val PREFS = "trips"
    private const val WRITE_EVERY_MS = 10_000L
    /** After a longer gap between frames (link dropout), the distance counts but there is no time or fuel to go with it. */
    private const val MAX_GAP_MS = 1_500L

    val list = mutableStateListOf<Trip>()
    private var app: Context? = null
    private var prefs: SharedPreferences? = null
    private var lastLitres = 0.0
    private var lastMs = 0L
    private var wroteMs = 0L

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        app = context.applicationContext
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        val arr = runCatching { JSONArray(p.getString("trips", "[]")) }.getOrDefault(JSONArray())
        for (i in 0 until arr.length()) runCatching { Trip.from(arr.getJSONObject(i)) }.getOrNull()?.let { t ->
            // Trips from before marks were kept had counted up to the last reading.
            list.add(if (t.running && t.marks.isEmpty()) t.copy(marks = marksNow()) else t)
        }
    }

    private fun bike(): Long = app?.let { Bikes.current(it) } ?: 0L

    /** Counting starts from where the odometer stands now, or stood when the bike was last heard. */
    private fun marksNow(): Map<Long, Int> = Live.ownOdoDeciKm().takeIf { it > 0 }?.let { mapOf(bike() to it) } ?: emptyMap()

    @Synchronized
    fun create(name: String, now: Long = System.currentTimeMillis()): Trip {
        val n = name.trim().ifEmpty { "Trip ${list.size + 1}" }
        val t = Trip(id = now, name = n, createdMs = now, marks = marksNow())
        list.add(0, t)
        save()
        return t
    }

    @Synchronized
    private fun edit(id: Long, f: (Trip) -> Trip) {
        val i = list.indexOfFirst { it.id == id }
        if (i >= 0) { list[i] = f(list[i]); save() }
    }

    /** What the bike covers while a trip is paused isn't part of it. */
    fun setRunning(id: Long, running: Boolean) = edit(id) { it.copy(running = running, marks = if (running && !it.running) marksNow() else it.marks) }
    fun reset(id: Long) = edit(id) { it.copy(km = 0.0, movingMs = 0L, litres = 0.0, topKmh = 0, unheardKm = 0.0, marks = marksNow()) }
    fun rename(id: Long, name: String) = edit(id) { it.copy(name = name.trim().ifEmpty { it.name }) }
    @Synchronized
    fun delete(id: Long) { list.removeAll { it.id == id }; save() }

    /**
     * Called for every changed live frame. [sessionLitres] is the running FuelFlow total for the
     * session, so the trip gets the difference since the last frame.
     */
    @Synchronized
    fun onFrame(nowMs: Long, odoDeciKm: Int, speedKmh: Int, sessionLitres: Double) {
        val dLitres = (sessionLitres - lastLitres).coerceAtLeast(0.0)
        val dMs = nowMs - lastMs
        val heard = lastMs != 0L && dMs in 0..MAX_GAP_MS
        lastLitres = sessionLitres; lastMs = nowMs
        if (list.isEmpty()) return
        val dMoving = if (heard && speedKmh >= 3) dMs else 0L
        val bike = bike()
        for (i in list.indices) {
            val t = list[i]
            if (!t.running) continue
            val mark = t.marks[bike]
            // No mark: this bike's first reading on the trip. A lower one means its cluster was changed. Both count from here.
            val dKm = if (mark == null || odoDeciKm < mark) 0.0 else (odoDeciKm - mark) / 10.0
            val marks = if (odoDeciKm <= 0 || odoDeciKm == mark) t.marks else t.marks + (bike to odoDeciKm)
            if (dLitres == 0.0 && dMoving == 0L && marks === t.marks) continue
            list[i] = t.copy(
                km = t.km + dKm,
                unheardKm = t.unheardKm + if (heard) 0.0 else dKm,
                litres = t.litres + dLitres,
                movingMs = t.movingMs + dMoving,
                topKmh = maxOf(t.topKmh, speedKmh),
                marks = marks,
            )
        }
        if (nowMs - wroteMs >= WRITE_EVERY_MS) { wroteMs = nowMs; save() }
    }

    /** The bike came or went: its fuel count starts again from nothing, and the next frame follows a gap. */
    @Synchronized
    fun onSourceChanged() { lastLitres = 0.0; lastMs = 0L; save() }

    /** As when the app is closed: what was saved is read back by the next [init]. */
    @Synchronized
    internal fun close() { save(); prefs = null; list.clear(); lastLitres = 0.0; lastMs = 0L; wroteMs = 0L }

    private fun save() {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs?.edit()?.putString("trips", arr.toString())?.apply()
    }
}
