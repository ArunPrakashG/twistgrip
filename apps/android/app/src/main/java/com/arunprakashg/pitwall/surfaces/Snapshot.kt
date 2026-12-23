package com.arunprakashg.pitwall.surfaces

import android.content.Context
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.RideOrigin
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
    /** Whole rupees the last finished ride burned, at the rider's fuel price. */
    val lastRideRs: Int? = null,
    /** The rider shows times as 16:29, not 4:29 PM. In here so a change redraws the widgets. */
    val clock24: Boolean = false,
    /** The rider reads miles, not kilometres. In here for the same reason; every figure above stays metric. */
    val miles: Boolean = false,
) {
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
        val source = Live.source
        val liveFuel = Live.uprightFuelPct.intValue.known()
        val liveRange = Live.uprightRangeKm.intValue.known()
        // Remember the last upright reading, so a widget still has it when the bike is off.
        if (source != Source.None && liveFuel != null && Live.uprightSure &&
            (p.getInt("fuel", -1) != liveFuel || p.getInt("range", -1) != (liveRange ?: -1) || p.getBoolean("demo", false) != (source == Source.Demo))
        ) {
            p.edit().putInt("fuel", liveFuel).putInt("range", liveRange ?: -1).putBoolean("demo", source == Source.Demo).apply()
        }
        val riding = Recorder.recording.value != null
        val odo = Live.odoDeciKm.intValue
        val startOdo = Recorder.currentRideStartOdo
        val spot = withContext(Dispatchers.IO) { runCatching { PitwallDb.get(app).garage().latestSpot() }.getOrNull() }
        val lastRideRs = runCatching {
            val ride = withContext(Dispatchers.IO) { PitwallDb.get(app).rides().finished().first().firstOrNull { it.origin != RideOrigin.DEMO } }
            ride?.let { FuelCost.of(app, it).costRs?.roundToInt() }
        }.getOrNull()
        return Snapshot(
            paired = Settings(app).bikeAddress != null,
            link = BikeRepository.link.value,
            source = source,
            fuelPct = liveFuel ?: p.getInt("fuel", -1).takeIf { it >= 0 },
            rangeKm = liveRange ?: p.getInt("range", -1).takeIf { it >= 0 },
            fuelFromDemo = if (liveFuel != null) source == Source.Demo else p.getBoolean("demo", false),
            riding = riding,
            rideStartMs = if (riding) Recorder.currentRideStartMs else 0L,
            rideDeciKm = if (riding && odo != Telemetry.UNKNOWN && startOdo != Telemetry.UNKNOWN) (odo - startOdo).coerceAtLeast(0) else 0,
            muted = Watch.muted,
            spot = spot,
            lastRideRs = lastRideRs,
            clock24 = Clock.twentyFour,
            miles = Units.miles,
        )
    }

    private fun Int.known(): Int? = takeIf { it != Telemetry.UNKNOWN }
}

/** "12.4 km so far · fuel 37%, 125 km left" */
internal fun rideLine(s: Snapshot): String = buildString {
    append("${Units.distText(s.rideDeciKm / 10.0, " ")} so far")
    if (s.fuelPct != null) {
        append(" · fuel ${s.fuelPct}%")
        if (s.rangeKm != null) append(", ${Units.distText(s.rangeKm, " ")} left")
    }
}
