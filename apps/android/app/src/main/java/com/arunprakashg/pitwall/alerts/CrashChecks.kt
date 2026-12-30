package com.arunprakashg.pitwall.alerts

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.garage.AlertEvent
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.data.garage.AlertSource
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.RideOrigin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** What the rider said about a hard knock. Until they say so it is never a crash. */
enum class CrashAnswer(val title: String) {
    Asked("Hard knock, not answered"),
    FalseAlarm("Hard knock, false alarm"),
    CameOff("You came off"),
}

/** One hard knock followed by a sudden stop. The figures are the bike's own, from just before it. */
data class CrashRecord(
    /** The [AlertEvent] it is logged as. */
    val uuid: String,
    val atMs: Long,
    val speedKmh: Int,
    /** Null when the bike hadn't given one; 0 is neutral. */
    val gear: Int?,
    /** From the knock to the bike reading 0. */
    val stopMs: Long,
    /** The bike has moved since. */
    val moved: Boolean = false,
    val answer: CrashAnswer = CrashAnswer.Asked,
    val note: String = "",
) {
    /** "46 km/h", in the rider's unit. */
    val speed: String get() = "${Units.speed(speedKmh)} ${Units.speedUnit}"
    val time: String get() = Clock.time(atMs)
}

/**
 * The knocks [CrashCheck] asked about and what the rider answered, kept on this phone and in Android's own backup.
 * Each is also an alert, which is what ties it to its ride. Nobody is told about any of them.
 */
object CrashChecks {
    const val NOTE_MAX = 280
    private const val PREFS = "crash_checks"
    private const val LIST = "checks"

    var all by mutableStateOf<List<CrashRecord>>(emptyList()); private set
    @Volatile private var loaded = false
    /** The last alert being written, which a ride ending right then has to see. */
    @Volatile private var adding: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun of(uuid: String): CrashRecord? = all.firstOrNull { it.uuid == uuid }

    /** Reads what is kept. Cheap, and safe to call again. */
    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        all = runCatching {
            val a = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LIST, "[]"))
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                CrashRecord(
                    o.getString("id"), o.getLong("at"), o.getInt("kmh"), if (o.has("gear")) o.getInt("gear") else null, o.getLong("stop"),
                    o.optBoolean("moved"), runCatching { CrashAnswer.valueOf(o.getString("answer")) }.getOrDefault(CrashAnswer.Asked), o.optString("note"),
                )
            }
        }.getOrDefault(emptyList())
        loaded = true
    }

    @Synchronized
    private fun keep(context: Context, list: List<CrashRecord>) {
        all = list
        val a = JSONArray()
        list.forEach { r ->
            a.put(
                JSONObject().put("id", r.uuid).put("at", r.atMs).put("kmh", r.speedKmh).put("stop", r.stopMs)
                    .put("moved", r.moved).put("answer", r.answer.name).put("note", r.note).apply { if (r.gear != null) put("gear", r.gear) },
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(LIST, a.toString()).apply()
    }

    @Synchronized
    private fun change(context: Context, uuid: String, edit: (CrashRecord) -> CrashRecord): Boolean {
        load(context)
        val old = of(uuid) ?: return false
        val new = edit(old)
        if (new != old) keep(context, all.map { if (it.uuid == uuid) new else it })
        return true
    }

    /** Logs [r] as not answered, on the ride [rideId]. */
    fun add(context: Context, r: CrashRecord, rideId: Long?): Job {
        synchronized(this) { load(context); keep(context, all + r) }
        val job = scope.launch {
            PitwallDb.get(context).garage().insert(
                AlertEvent(
                    atMs = r.atMs, kind = AlertKind.CRASH, source = AlertSource.PITWALL, origin = RideOrigin.BIKE,
                    title = r.answer.title, detail = "From ${r.speed}", rideId = rideId, uuid = r.uuid,
                    bikeId = com.arunprakashg.pitwall.data.Bikes.current(context),
                ),
            )
            // Answered while the alert was still being written.
            of(r.uuid)?.let { if (it.answer != r.answer) PitwallDb.get(context).garage().setAlertTitle(it.uuid, it.answer.title) }
        }
        adding = job
        return job
    }

    /** What the rider said, or changed it to. The job ends once it is written. */
    fun answer(context: Context, uuid: String, answer: CrashAnswer): Job {
        val known = change(context, uuid) { it.copy(answer = answer) }
        CrashNotice.done(context, uuid)
        return scope.launch { if (known) PitwallDb.get(context).garage().setAlertTitle(uuid, answer.title) }
    }

    fun note(context: Context, uuid: String, text: String) { change(context, uuid) { it.copy(note = text.trim().take(NOTE_MAX)) } }

    fun moved(context: Context, uuid: String) { change(context, uuid) { it.copy(moved = true) } }

    /** Takes one off its ride and out of Alerts. */
    fun remove(context: Context, uuid: String): Job {
        forget(context, setOf(uuid))
        return scope.launch { PitwallDb.get(context).garage().deleteAlert(uuid) }
    }

    /** What was logged on a ride goes when the rider deletes the ride. */
    suspend fun rideDeleted(context: Context, rideId: Long) {
        val garage = PitwallDb.get(context).garage()
        val gone = garage.alertUuids(AlertKind.CRASH, rideId)
        gone.forEach { garage.deleteAlert(it) }
        forget(context, gone.toSet())
    }

    /** The whole history was deleted. One on a ride still recording stays with it. */
    suspend fun historyDeleted(context: Context) {
        val garage = PitwallDb.get(context).garage()
        garage.deleteAlertsWithoutRide(AlertKind.CRASH)
        val left = garage.alertUuids(AlertKind.CRASH).toSet()
        load(context)
        forget(context, all.map { it.uuid }.toSet() - left)
    }

    /** A ride too short for the logbook stays all the same when the rider came off on it, or hasn't said yet. */
    suspend fun keepsRide(context: Context, rideId: Long): Boolean {
        if (CrashCheck.waitsOn(rideId)) return true
        adding?.join()
        load(context)
        return PitwallDb.get(context).garage().alertUuids(AlertKind.CRASH, rideId).any { of(it)?.answer.let { a -> a != null && a != CrashAnswer.FalseAlarm } }
    }

    private fun forget(context: Context, uuids: Set<String>) {
        if (uuids.isEmpty()) return
        synchronized(this) { load(context); keep(context, all.filter { it.uuid !in uuids }) }
        uuids.forEach { CrashNotice.done(context, it) }
    }

    fun clear(context: Context) {
        synchronized(this) { all = emptyList(); loaded = false }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
