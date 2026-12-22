package com.arunprakashg.pitwall.data

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arunprakashg.pitwall.alerts.FuelJump
import com.arunprakashg.pitwall.data.bikes.Bike
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.protocol.Models
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * How much fuel 1% of a bike's gauge holds, measured from the rider's own fill-ups: the pump's litres over how far
 * the gauge rose. The tank's size would say 0.11 L on an 11 L tank, but a gauge promises no such thing. Until a bike
 * has [MIN_FILLS] fill-ups that agree, or while the rider has it switched off, 1% is the tank's size over a hundred.
 *
 * It is worked out again from the fill-ups whenever they change, so correcting one corrects every ride. The state is
 * Compose's, so a page showing litres follows it; anything kept with `remember` or an effect needs [points] as a key.
 */
object GaugePoint {
    private const val TAG = "GaugePoint"
    const val MIN_FILLS = 3
    /** The gauge has to rise this far: it reads in whole points, and over 20 of them that is 5% at the most. */
    const val MIN_RISE = 20
    /** Only the latest this many, so a gauge or a sender that changes is followed. */
    const val FOLLOWS = 8
    /** How far from the middle one a fill-up may be and still agree with it. */
    private const val NEAR = 0.15

    /** Stands for a ride or a fill-up with no bike on it yet. */
    const val NO_BIKE = 0L

    /** What 1% holds, and from how many fill-ups. */
    data class Point(val litres: Double, val fillUps: Int)

    /** Why a fill-up isn't counted. */
    enum class LeftOut { NOT_READ, GUESS, BRIM, SMALL_RISE, OLDER }

    /** A fill-up that counts, and what it says 1% holds. */
    class Reading(val fill: FillUp, val litres: Double)

    /** What one bike's fill-ups say, newest first. */
    class Learned(val used: List<Reading>, val leftOut: List<Pair<FillUp, LeftOut>>) {
        private val sorted = used.map { it.litres }.sorted()
        /** The middle value, so one wrong receipt doesn't move it much. */
        private val middle = if (sorted.isEmpty()) 0.0 else (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
        val lowest: Double get() = sorted.first()
        val highest: Double get() = sorted.last()
        val enough = used.size >= MIN_FILLS
        /** Null until there are enough, and at least two in three of them are near the middle one. */
        val point: Point? = if (enough && sorted.count { abs(it - middle) <= middle * NEAR } * 3 >= sorted.size * 2) Point(middle, used.size) else null
    }

    /** The gauges in use, by bike. */
    var points: Map<Long, Point> by mutableStateOf(emptyMap())
        private set

    /** Everything learned, in use or not, by bike; empty until the fill-ups are first read. */
    var learned: Map<Long, Learned> by mutableStateOf(emptyMap())
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val off = MutableStateFlow<Set<Long>>(emptySet())

    /** Once per process. What was in use last time counts from the first frame, so no figure jumps as the fill-ups are read. */
    fun start(context: Context) {
        val app = context.applicationContext
        val settings = Settings(app)
        off.value = settings.gaugeOff
        points = settings.gaugePoints
        val db = PitwallDb.get(app)
        scope.launch {
            combine(db.garage().fillUps(), db.bikes().all(), off, ::Triple).collect { (fills, bikes, off) ->
                runCatching {
                    // With one bike, a fill-up that names none is its own. With more, nobody knows whose it is.
                    val only = bikes.singleOrNull()?.takeIf { it.paired || it.address == null }
                    val all = bikes.associate { b -> b.id to learn(fills.filter { it.bikeId == b.id || (b == only && it.bikeId == null) }) }
                    val none = only?.let { all[it.id] } ?: learn(fills.filter { it.bikeId == null })
                    learned = all + (NO_BIKE to none)
                    val used = learned.filterKeys { (if (it == NO_BIKE && only != null) only.id else it) !in off }.mapNotNull { (id, l) -> l.point?.let { id to it } }.toMap()
                    if (used != points) { points = used; settings.gaugePoints = used }
                }.onFailure { Log.w(TAG, "not worked out", it) }
            }
        }
    }

    /** The rider's "Use my gauge" for one bike. */
    fun use(context: Context, bikeId: Long, on: Boolean) {
        val now = if (on) off.value - bikeId else off.value + bikeId
        Settings(context).gaugeOff = now
        off.value = now
    }

    fun isOff(bikeId: Long): Boolean = learned[bikeId]?.point != null && bikeId !in points

    /** [fills] are one bike's. */
    fun learn(fills: List<FillUp>): Learned {
        val used = ArrayList<Reading>()
        val leftOut = ArrayList<Pair<FillUp, LeftOut>>()
        for (f in fills.sortedByDescending { it.atMs }) {
            val from = f.fromPct
            val to = f.toPct
            when {
                from == null || to == null -> leftOut += f to LeftOut.NOT_READ
                f.auto -> leftOut += f to LeftOut.GUESS
                // At the top of its travel the float stops, while the pump goes on.
                to >= FuelJump.FULL_PCT -> leftOut += f to LeftOut.BRIM
                to - from < MIN_RISE -> leftOut += f to LeftOut.SMALL_RISE
                used.size == FOLLOWS -> leftOut += f to LeftOut.OLDER
                else -> used += Reading(f, f.litres / (to - from))
            }
        }
        return Learned(used, leftOut)
    }

    /** The measured gauge [r] is worked out with, or null when it goes by the tank's size. The demo bike has no fill-ups to learn from. */
    fun of(r: Ride): Point? = if (r.origin == RideOrigin.DEMO) null else points[r.bikeId ?: NO_BIKE]

    fun litres(r: Ride): Double = of(r)?.litres ?: fromTank(r.modelId)

    /** For the active bike: [Settings.bikeId] and [Settings.modelId]. */
    fun litres(s: Settings): Double = points[s.bikeId]?.litres ?: fromTank(s.modelId)

    fun fromTank(modelId: String?): Double = Models.byId(modelId).tankLitres / 100.0

    /** Back to nothing learned, as on a fresh install. */
    internal fun clear() { off.value = emptySet(); points = emptyMap(); learned = emptyMap() }
}
