package com.arunprakashg.pitwall.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.garage.AlertEvent
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.data.garage.AlertSource
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Three weeks of invented demo rides, fill-ups, a parking spot and a few alerts, so store and
 * social screenshots show a lived-in app. Every row is marked demo; the routes wander around a
 * city centre and belong to no real rider. Debug builds only:
 *
 *     adb shell am broadcast -a com.arunprakashg.pitwall.debug.SHOWCASE -n com.arunprakashg.twistgrip.debug/com.arunprakashg.pitwall.debug.ShowcaseSeed
 */
class ShowcaseSeed : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val done = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try { seed(app) } finally { done.finish() }
        }
    }

    private class Plan(val daysAgo: Int, val hour: Int, val minute: Int, val km: Double, val open: Boolean)

    private suspend fun seed(context: Context) {
        val db = PitwallDb.get(context)
        db.clearAllTables()
        val rnd = Random(310)
        val plans = buildList {
            for (d in 40 downTo 1) {
                val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -d) }
                val weekend = cal.get(Calendar.DAY_OF_WEEK).let { it == Calendar.SATURDAY || it == Calendar.SUNDAY }
                if (weekend) { if (rnd.nextInt(3) != 0) add(Plan(d, 6, 20 + rnd.nextInt(30), 45.0 + rnd.nextInt(50), true)) }
                else if (rnd.nextInt(5) != 0) {
                    add(Plan(d, 8, 40 + rnd.nextInt(15), 9.0 + rnd.nextInt(5), false))
                    if (rnd.nextBoolean()) add(Plan(d, 18, 20 + rnd.nextInt(30), 9.0 + rnd.nextInt(6), false))
                }
            }
        }
        var odo = 11_640.0
        var fuel = 82.0
        val fills = mutableListOf<FillUp>()
        var lastId = 0L
        var lastEnd: Sample? = null
        for ((i, p) in plans.withIndex()) {
            val start = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, -p.daysAgo); set(Calendar.HOUR_OF_DAY, p.hour); set(Calendar.MINUTE, p.minute); set(Calendar.SECOND, 0)
            }.timeInMillis
            if (fuel < 45) {
                val litres = Math.round((100 - fuel) / 100 * 11 * 10) / 10.0
                fills += FillUp(atMs = start - 25 * 60_000L, odoKm = Math.round(odo * 10) / 10.0, litres = litres, pricePerLitre = if (fills.size < 2) 102.86 else 103.10)
                fuel = 100.0
            }
            // One ride recorded with location off, so the ride page without a route can be seen too.
            val noRoute = i == plans.size - 2
            val samples = ride(start, p, odo, fuel, Random(1_000 + i)).let { s -> if (noRoute) s.map { it.copy(lat = null, lon = null) } else s }
            val last = samples.last()
            odo = last.odoKm ?: odo
            fuel = (last.fuelPct ?: fuel.toInt()).toDouble() - (rnd.nextDouble() * 0.4)
            val ride = RideMath.summarise(Ride(origin = RideOrigin.DEMO, startMs = start), samples)
            lastId = db.rides().insertWithSamples(ride.copy(hasRoute = !noRoute), samples)
            lastEnd = last
            if (i == plans.size - 4) {
                db.garage().insert(AlertEvent(atMs = start + 14 * 60_000L, kind = AlertKind.INDICATOR, source = AlertSource.PITWALL, origin = RideOrigin.DEMO,
                    title = "Left indicator on for 25 s", detail = "Still blinking at 52 km/h, so Twistgrip pinged you.", rideId = lastId))
            }
        }
        fills.forEach { db.garage().insert(it) }
        lastEnd?.let { s ->
            db.garage().insert(ParkingSpot(atMs = s.tMs + 40_000, lat = s.lat ?: 0.0, lon = s.lon ?: 0.0, origin = RideOrigin.DEMO, odoKm = s.odoKm, rideId = lastId, accuracyM = 6f))
        }
        BikeLog.i("Showcase", "seeded ${plans.size} rides, ${fills.size} fill-ups, odo ${"%.1f".format(odo)}")
    }

    /** One ride a second at a time: traffic in town, an open road at the weekend. */
    private fun ride(start: Long, p: Plan, odo0: Double, fuel0: Double, rnd: Random): List<Sample> {
        val out = ArrayList<Sample>()
        var lat = 12.9716 + (rnd.nextDouble() - 0.5) * 0.02
        var lon = 77.5946 + (rnd.nextDouble() - 0.5) * 0.02
        var heading = rnd.nextDouble() * 2 * PI
        var turn = 0.0
        var v = 0.0                     // m/s
        var target = 0.0
        var dist = 0.0
        var t = 0L
        var hold = 0
        var stop = 0
        var cornerLeft = 0
        val mPerLat = 111_320.0
        val mPerLon = mPerLat * cos(lat * PI / 180)
        while (dist < p.km * 1000) {
            if (hold-- <= 0) {
                hold = 20 + rnd.nextInt(60)
                target = if (p.open) (55 + rnd.nextInt(55)) / 3.6 else (18 + rnd.nextInt(38)) / 3.6
                if (!p.open && rnd.nextInt(6) == 0) stop = 15 + rnd.nextInt(30)
                // Town: straight streets and the odd corner. Open road: long gentle bends.
                if (p.open) turn = (rnd.nextDouble() - 0.5) * 0.05
                else if (rnd.nextInt(3) == 0) { cornerLeft = 8; turn = (if (rnd.nextBoolean()) 1 else -1) * PI / 2 / 8 } else turn = 0.0
            }
            if (!p.open && cornerLeft-- <= 0) turn = 0.0
            val want = if (stop > 0) { stop--; 0.0 } else target
            val a = (want - v).coerceIn(-3.2, if (p.open) 2.4 else 1.8)
            v = max(0.0, v + a)
            heading += turn + (rnd.nextDouble() - 0.5) * 0.004
            dist += v
            lat += v * cos(heading) / mPerLat
            lon += v * sin(heading) / mPerLon
            val kmh = (v * 3.6).toInt()
            val gear = when { kmh == 0 -> 0; kmh < 16 -> 1; kmh < 28 -> 2; kmh < 42 -> 3; kmh < 58 -> 4; kmh < 76 -> 5; else -> 6 }
            val k = intArrayOf(0, 400, 240, 175, 138, 114, 99)[gear]
            val rpm = if (gear == 0) 1_350 + rnd.nextInt(60) else min(11_400, 1_500 + kmh * k + (if (a > 1) 900 else 0))
            val km = dist / 1000
            out += Sample(
                rideId = 0, tMs = start + t * 1000, speedKmh = kmh, rpm = rpm,
                throttlePct = if (a > 0.3) (35 + a * 25).toInt().coerceAtMost(100) else if (v > 1) 12 else 0,
                gear = gear, brake = a < -1.5, fuelPct = (fuel0 - km / 36.0 / 11 * 100).toInt(),
                odoKm = Math.round((odo0 + km) * 10) / 10.0, lat = lat, lon = lon, altM = 920.0,
                batteryV = 14, engineTempRaw = null,
            )
            t++
        }
        // Idle a few seconds at the end, as the bike stops.
        repeat(6) { out += out.last().copy(tMs = start + (t + it) * 1000, speedKmh = 0, rpm = 1_350, gear = 0, throttlePct = 0, brake = false) }
        return out
    }
}
