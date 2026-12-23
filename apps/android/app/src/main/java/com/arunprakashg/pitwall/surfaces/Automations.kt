package com.arunprakashg.pitwall.surfaces

import android.content.Context
import android.content.Intent
import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import kotlin.math.roundToInt

/**
 * Ride events for automation apps (Tasker, MacroDroid, Automate, Samsung Routines via Tasker),
 * sent as plain broadcasts while the rider has switched them on in Settings. Each carries what a
 * routine would want, so "ride ended" can log the trip or "parked" can turn Do Not Disturb off.
 * Nothing leaves the phone, and no event carries a location.
 *
 * Every event has [EXTRA_DEMO] and [EXTRA_AT_MS]. The rest:
 * - [BIKE_CONNECTED], [BIKE_DISCONNECTED]: no more.
 * - [RIDE_STARTED]: [EXTRA_FUEL_PCT], [EXTRA_RANGE_KM] when known.
 * - [RIDE_ENDED]: [EXTRA_RIDE_ID], [EXTRA_DISTANCE_KM], [EXTRA_DURATION_MIN], [EXTRA_TOP_SPEED_KMH],
 *   [EXTRA_AVG_SPEED_KMH] (the distance over the duration), [EXTRA_FUEL_LITRES] and [EXTRA_FUEL_COST_RS] when they can be worked out.
 * - [PARKED]: [EXTRA_ODO_KM] when known.
 * - [ALERT]: [EXTRA_KIND] (fuel_low, indicator, stand, …), [EXTRA_TITLE], [EXTRA_DETAIL].
 */
object Automations {
    private const val P = "com.arunprakashg.pitwall.action."
    const val BIKE_CONNECTED = P + "BIKE_CONNECTED"
    const val BIKE_DISCONNECTED = P + "BIKE_DISCONNECTED"
    const val RIDE_STARTED = P + "RIDE_STARTED"
    const val RIDE_ENDED = P + "RIDE_ENDED"
    const val PARKED = P + "PARKED"
    const val ALERT = P + "ALERT"
    val ALL = listOf(BIKE_CONNECTED, BIKE_DISCONNECTED, RIDE_STARTED, RIDE_ENDED, PARKED, ALERT)

    const val EXTRA_DEMO = "demo"
    const val EXTRA_AT_MS = "at_ms"
    const val EXTRA_FUEL_PCT = "fuel_pct"
    const val EXTRA_RANGE_KM = "range_km"
    const val EXTRA_RIDE_ID = "ride_id"
    const val EXTRA_DISTANCE_KM = "distance_km"
    const val EXTRA_DURATION_MIN = "duration_min"
    const val EXTRA_TOP_SPEED_KMH = "top_speed_kmh"
    const val EXTRA_AVG_SPEED_KMH = "avg_speed_kmh"
    const val EXTRA_FUEL_LITRES = "fuel_litres"
    const val EXTRA_FUEL_COST_RS = "fuel_cost_rs"
    const val EXTRA_ODO_KM = "odo_km"
    const val EXTRA_KIND = "kind"
    const val EXTRA_TITLE = "title"
    const val EXTRA_DETAIL = "detail"

    /** The last event sent, for the Settings preview and the flows. */
    @Volatile var last: Intent? = null
        private set

    fun send(context: Context, action: String, demo: Boolean, fill: Intent.() -> Unit = {}) {
        if (!Settings(context).automationEvents) return
        val i = Intent(action).putExtra(EXTRA_DEMO, demo).putExtra(EXTRA_AT_MS, System.currentTimeMillis()).apply(fill)
        last = i
        context.applicationContext.sendBroadcast(i)
    }

    fun alert(context: Context, demo: Boolean, kind: String, title: String, detail: String) =
        send(context, ALERT, demo) { putExtra(EXTRA_KIND, kind).putExtra(EXTRA_TITLE, title).putExtra(EXTRA_DETAIL, detail) }

    suspend fun rideEnded(context: Context, rideId: Long) {
        if (!Settings(context).automationEvents) return
        val db = PitwallDb.get(context)
        val r = db.rides().get(rideId) ?: return
        val fuel = FuelCost.of(context, r)
        send(context, RIDE_ENDED, r.origin == RideOrigin.DEMO) {
            putExtra(EXTRA_RIDE_ID, r.id)
            putExtra(EXTRA_DISTANCE_KM, (r.distanceKm * 10).roundToInt() / 10.0)
            putExtra(EXTRA_DURATION_MIN, (r.durationS / 60).toInt())
            putExtra(EXTRA_TOP_SPEED_KMH, r.maxSpeedKmh)
            putExtra(EXTRA_AVG_SPEED_KMH, RideMath.averageKmh(r))
            fuel.litres?.let { putExtra(EXTRA_FUEL_LITRES, (it * 100).roundToInt() / 100.0) }
            fuel.costRs?.let { putExtra(EXTRA_FUEL_COST_RS, it.roundToInt()) }
        }
    }
}
