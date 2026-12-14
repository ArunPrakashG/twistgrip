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
 * strands you. The cluster sends whole volts, so this is coarse: it looks for a drop of about a volt.
 * Resting means the engine off and the bike still; running means revs over 2,000.
 */
object BatteryLog {
    class Day(val day: String, val restMin: Int?, val runAvg: Double?, val runFrames: Int)

    private const val PREFS = "battery_log"
    private const val KEEP_DAYS = 120
    private const val MIN_REST_MS = 30_000L
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private var prefs: SharedPreferences? = null
    private val days = LinkedHashMap<String, Day>()
    private var restSince = 0L
    private var wroteMs = 0L
    /** Bumped on every change so screens re-read. */
    val changes = mutableLongStateOf(0L)

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        runCatching {
            val a = JSONArray(p.getString("days", "[]"))
            for (i in 0 until a.length()) a.getJSONObject(i).let {
                days[it.getString("d")] = Day(it.getString("d"), if (it.isNull("rest")) null else it.getInt("rest"), if (it.isNull("run")) null else it.getDouble("run"), it.optInt("n", 0))
            }
        }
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
        while (days.size > KEEP_DAYS) days.remove(days.keys.first())
        val a = JSONArray()
        days.values.forEach { a.put(JSONObject().put("d", it.day).put("rest", it.restMin ?: JSONObject.NULL).put("run", it.runAvg ?: JSONObject.NULL).put("n", it.runFrames)) }
        prefs?.edit()?.putString("days", a.toString())?.apply()
        changes.longValue = now
    }
}

/** Hours the engine has run (revs above zero), counted while connected and kept across restarts. */
object EngineHours {
    private const val PREFS = "engine_hours"
    private const val MAX_GAP_MS = 1_500L
    private var prefs: SharedPreferences? = null
    private var lastMs = 0L
    private var wroteMs = 0L
    val totalMs = mutableLongStateOf(0L)

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        totalMs.longValue = p.getLong("total", 0L)
    }

    @Synchronized
    fun onFrame(now: Long, rpm: Int) {
        val dt = now - lastMs
        lastMs = now
        if (rpm <= 0 || dt !in 1..MAX_GAP_MS) return
        totalMs.longValue += dt
        if (now - wroteMs >= 15_000L) { wroteMs = now; prefs?.edit()?.putLong("total", totalMs.longValue)?.apply() }
    }

    val hours: Double get() = totalMs.longValue / 3_600_000.0
}
