package com.arunprakashg.pitwall.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableLongStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Battery voltage kept over weeks, a day at a time, so a slowly dying battery shows before it
 * strands you. Each of the rider's bikes has its own; this is the active one's.
 * The cluster sends whole volts, so this is coarse: it looks for a drop of about a volt.
 * Resting means the engine off and the bike still; running means revs over 2,000.
 */
object BatteryLog {
    class Day(val day: String, val restMin: Int?, val runAvg: Double?, val runFrames: Int)

    private const val PREFS = "battery_log"
    private const val KEEP_DAYS = 120
    private const val MIN_REST_MS = 30_000L
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private var prefs: SharedPreferences? = null
    /** Whose battery this is: [Settings.bikeId]. */
    private var bike = 0L
    private var dirty = false
    private val days = LinkedHashMap<String, Day>()
    private var restSince = 0L
    private var wroteMs = 0L
    /** Bumped on every change so screens re-read. */
    val changes = mutableLongStateOf(0L)

    /** Reads the active bike's days, first keeping what the one before it had. Safe to call again. */
    @Synchronized
    fun follow(context: Context) {
        val now = Settings(context).bikeId
        if (prefs != null && now == bike) return
        if (dirty) save(System.currentTimeMillis())
        val p = prefs ?: context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs = it }
        PerBike.give(p, now) { it == "days" }
        bike = now
        restSince = 0L
        wroteMs = 0L
        days.clear()
        runCatching {
            val a = JSONArray(p.getString(PerBike.key("days", now), "[]"))
            for (i in 0 until a.length()) a.getJSONObject(i).let {
                days[it.getString("d")] = Day(it.getString("d"), if (it.isNull("rest")) null else it.getInt("rest"), if (it.isNull("run")) null else it.getDouble("run"), it.optInt("n", 0))
            }
        }
        changes.longValue++
    }

    /** Nothing kept and nothing loaded, for a fresh start in tests. */
    @Synchronized
    internal fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        prefs = null; bike = 0L; dirty = false; restSince = 0L; wroteMs = 0L
        days.clear()
    }

    /** Called per frame from the real bike. */
    @Synchronized
    fun onFrame(now: Long, volts: Int, rpm: Int, speed: Int) {
        if (volts <= 0) return
        val key = dayFmt.format(Date(now))
        val d = days[key] ?: Day(key, null, null, 0)
        var next = d
        if (rpm > 2_000) {
            restSince = 0
            val n = d.runFrames + 1
            next = Day(key, d.restMin, ((d.runAvg ?: 0.0) * d.runFrames + volts) / n, n)
        } else if (rpm == 0 && speed == 0) {
            if (restSince == 0L) restSince = now
            if (now - restSince >= MIN_REST_MS) next = Day(key, minOf(d.restMin ?: volts, volts), d.runAvg, d.runFrames)
        } else restSince = 0
        if (next !== d) {
            days[key] = next
            dirty = true
            if (now - wroteMs >= 30_000L) save(now)
        }
    }

    @Synchronized
    fun all(): List<Day> = days.values.sortedBy { it.day }

    /** Resting volts: the average of the last week against the average of the weeks before it; null without enough days. */
    @Synchronized
    fun restingDrop(): Pair<Double, Double>? {
        val rest = all().filter { it.restMin != null }
        if (rest.size < 6) return null
        val recent = rest.takeLast(3).map { it.restMin!!.toDouble() }.average()
        val before = rest.dropLast(3).takeLast(14).map { it.restMin!!.toDouble() }.average()
        return before to recent
    }

    private fun save(now: Long) {
        wroteMs = now
        dirty = false
        while (days.size > KEEP_DAYS) days.remove(days.keys.first())
        val a = JSONArray()
        days.values.forEach { a.put(JSONObject().put("d", it.day).put("rest", it.restMin ?: JSONObject.NULL).put("run", it.runAvg ?: JSONObject.NULL).put("n", it.runFrames)) }
        prefs?.edit()?.putString(PerBike.key("days", bike), a.toString())?.apply()
        changes.longValue++
    }
}

/** Hours the active bike's engine has run (revs above zero), counted while connected and kept across restarts. */
object EngineHours {
    private const val PREFS = "engine_hours"
    private const val MAX_GAP_MS = 1_500L
    private var prefs: SharedPreferences? = null
    /** Whose engine this is: [Settings.bikeId]. */
    private var bike = 0L
    private var lastMs = 0L
    private var wroteMs = 0L
    val totalMs = mutableLongStateOf(0L)

    /** Counts on the active bike's hours, first keeping the one before it's. Safe to call again. */
    @Synchronized
    fun follow(context: Context) {
        val now = Settings(context).bikeId
        if (prefs != null && now == bike) return
        if (wroteMs > 0L) save()
        val p = prefs ?: context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs = it }
        PerBike.give(p, now) { it == "total" }
        bike = now
        lastMs = 0L
        wroteMs = 0L
        totalMs.longValue = p.getLong(PerBike.key("total", now), 0L)
    }

    /** Nothing kept and nothing loaded, for a fresh start in tests. */
    @Synchronized
    internal fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        prefs = null; bike = 0L; lastMs = 0L; wroteMs = 0L
        totalMs.longValue = 0L
    }

    @Synchronized
    fun onFrame(now: Long, rpm: Int) {
        val dt = now - lastMs
        lastMs = now
        if (rpm <= 0 || dt !in 1..MAX_GAP_MS) return
        totalMs.longValue += dt
        if (now - wroteMs >= 15_000L) { wroteMs = now; save() }
    }

    private fun save() { prefs?.edit()?.putLong(PerBike.key("total", bike), totalMs.longValue)?.apply() }

    val hours: Double get() = totalMs.longValue / 3_600_000.0
}
