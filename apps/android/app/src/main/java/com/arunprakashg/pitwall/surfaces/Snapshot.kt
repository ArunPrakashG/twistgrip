package com.arunprakashg.pitwall.surfaces

import android.content.Context
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.PerBike
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.rides.Recorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Everything the surfaces outside the app show: widgets, the ride notification, the tile and the watch. */
data class Snapshot(
    val paired: Boolean,
    val link: LinkState,
    val source: Source,
    /** Last reading with the bike upright, kept across restarts. */
    val fuelPct: Int?,
    val rangeKm: Int?,
    /** The fuel and range came from the demo bike. */
    val fuelFromDemo: Boolean,
    val riding: Boolean,
    val rideStartMs: Long,
    /** Distance this ride, in 0.1 km. */
    val rideDeciKm: Int,
    val muted: Boolean,
    val spot: ParkingSpot?,
    /** Whole rupees the active bike's last finished ride burned, at the rider's fuel price. */
    val lastRideRs: Int? = null,
    /** The rider shows times as 16:29, not 4:29 PM. In here so a change redraws the widgets. */
    val clock24: Boolean = false,
    /** The rider reads miles, not kilometres. In here for the same reason; every figure above stays metric. */
    val miles: Boolean = false,
    /** A scooter's fuel: how many of [barsOf] bars. 0 of them when the bike sends a percentage. */
    val fuelBars: Int? = null,
    val barsOf: Int = 0,
) {
    /** The fuel as this bike sends it: "37%", or "4 of 6" on a scooter. */
    val fuelShort: String? get() = if (barsOf > 0) fuelBars?.let { "$it of $barsOf" } else fuelPct?.let { "$it%" }

    val demo: Boolean get() = source == Source.Demo

    companion object {
        /** What the widget picker shows. */
        val preview = Snapshot(
            paired = true, link = LinkState.WAITING_FOR_BIKE, source = Source.None, fuelPct = 36, rangeKm = 122, fuelFromDemo = false,
            riding = false, rideStartMs = 0L, rideDeciKm = 0, muted = false,
            spot = ParkingSpot(atMs = System.currentTimeMillis() - 40 * 60_000L, lat = 12.9716, lon = 77.5946, origin = "bike"),
        )
    }
}

object Snapshots {
    private const val PREFS = "surfaces"

    suspend fun read(context: Context): Snapshot {
        val app = context.applicationContext
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        Clock.load(app)   // a widget can update in a process the app's screen never started
        Units.load(app)
        // All of it is the active bike's, kept for each so a switch shows that bike's own.
        val bike = Settings(app).bikeId
        PerBike.give(p, bike) { true }
        val fuelKey = PerBike.key("fuel", bike)
        val rangeKey = PerBike.key("range", bike)
        val demoKey = PerBike.key("demo", bike)
        val source = Live.source
        val liveFuel = Live.uprightFuelPct.intValue.known()
        val liveRange = Live.uprightRangeKm.intValue.known()
        val scope = runCatching { Bikes.scope(app).first() }.getOrNull()
        // The demo's reading shows while it plays. Once it stops, a rider with a bike wants their own bike's back.
        val ownBike = scope == null || scope.active != null
        // Remember the last upright reading, so a widget still has it when the bike is off.
        if (source != Source.None && !(source == Source.Demo && ownBike) && liveFuel != null && Live.uprightSure &&
            (p.getInt(fuelKey, -1) != liveFuel || p.getInt(rangeKey, -1) != (liveRange ?: -1) || p.getBoolean(demoKey, false) != (source == Source.Demo))
        ) {
            p.edit().putInt(fuelKey, liveFuel).putInt(rangeKey, liveRange ?: -1).putBoolean(demoKey, source == Source.Demo).apply()
        }
        val riding = Recorder.recording.value != null
        val odo = Live.odoDeciKm.intValue
        val startOdo = Recorder.currentRideStartOdo
        val db = PitwallDb.get(app)
        val rides = withContext(Dispatchers.IO) { runCatching { db.rides().finished().first() }.getOrDefault(emptyList()) }
        val spot = withContext(Dispatchers.IO) {
            runCatching {
                val rideBikes = rides.associate { it.id to it.bikeId }
                scope?.let { s -> db.garage().spots(s.active).first().firstOrNull { s.keeps(it, rideBikes) } }
            }.getOrNull()
        }
        val lastRideRs = runCatching {
            val ride = rides.firstOrNull { it.origin != RideOrigin.DEMO && scope?.own(it.bikeId) == true }
            ride?.let { FuelCost.of(app, it).costRs?.roundToInt() }
        }.getOrNull()
        // Up to 0.22 the demo's was kept over the bike's; what the bike last said is still in LastKnown.
        val keptDemo = p.getBoolean(demoKey, false)
        val (keptFuel, keptRange) = if (keptDemo && ownBike) LastKnown.savedFuel(app, bike)
            else p.getInt(fuelKey, -1).takeIf { it >= 0 } to p.getInt(rangeKey, -1).takeIf { it >= 0 }
        // The demo is an Apache, whatever the rider's own bike is.
        val barsOf = if (source == Source.Demo) 0 else Settings(app).model.fuelBars
        return Snapshot(
            paired = Settings(app).bikeAddress != null,
            link = BikeRepository.link.value,
            source = source,
            fuelPct = if (barsOf > 0) null else liveFuel ?: keptFuel,
            rangeKm = if (barsOf > 0) null else if (liveFuel != null) liveRange else keptRange,
            fuelFromDemo = if (liveFuel != null) source == Source.Demo else keptDemo && !ownBike,
            riding = riding,
            rideStartMs = if (riding) Recorder.currentRideStartMs else 0L,
            rideDeciKm = if (riding && odo != Telemetry.UNKNOWN && startOdo != Telemetry.UNKNOWN) (odo - startOdo).coerceAtLeast(0) else 0,
            muted = Watch.muted,
            spot = spot,
            lastRideRs = lastRideRs,
            clock24 = Clock.twentyFour,
            miles = Units.miles,
            fuelBars = if (barsOf > 0) Live.fuelBars.intValue.known() ?: LastKnown.savedBars(app, bike) else null,
            barsOf = barsOf,
        )
    }

    private fun Int.known(): Int? = takeIf { it != Telemetry.UNKNOWN }
}

/** "12.4 km so far · fuel 37%, 125 km left" */
internal fun rideLine(s: Snapshot): String = buildString {
    append("${Units.distText(s.rideDeciKm / 10.0, " ")} so far")
    if (s.barsOf > 0) s.fuelShort?.let { append(" · fuel $it bars") }
    if (s.fuelPct != null) {
        append(" · fuel ${s.fuelPct}%")
        if (s.rangeKm != null) append(", ${Units.distText(s.rangeKm, " ")} left")
    }
}
