package com.arunprakashg.pitwall.flows

import android.content.Context
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.ZoneId
import java.util.Random
import kotlin.math.cos

enum class Way { NORTH, EAST }

/** Made-up riding on a grid in the open sea, the same every time, saved as the recorder would. */
class SeaRides(ctx: Context, now: Long) {
    private val dao = PitwallDb.get(ctx).rides()
    private val noise = Random(7)

    /** One degree north of the equator, where the clock's noon is about the sun's, so 8 AM is light and 8 PM is dark in any time zone. */
    private val lat0 = 1.0
    private val lon0 = ZoneId.systemDefault().rules.getOffset(Instant.ofEpochMilli(now)).totalSeconds / 240.0

    /**
     * A reading every 1.2 seconds for [minutes]. In [town], 150 seconds at 32 km/h and then 50 at a red light; on the
     * open road, 64 km/h held steady in the first hour and less so later. The GPS is a few metres off, both ways and in height.
     */
    fun ride(
        startMs: Long, minutes: Double, town: Boolean, points: Int?, way: Way? = Way.NORTH, turnAtKm: Double = 1e9,
        startRaw: Int = 55, shiftRpm: Int = 5_000, height: ((km: Double) -> Double)? = { 50.0 }, change: (i: Int, Sample) -> Sample = { _, s -> s },
    ): Ride = runBlocking {
        val kmh = 64
        val n = (minutes * 50).toInt()
        var km = 0.0
        var drift = 0.0
        val samples = (0..n).map { i ->
            val s = i * 1.2
            val k = (s % 200).toInt()
            val v = when {
                town -> when { k < 10 -> 3 * k + 2; k < 145 -> 32; k < 150 -> 6 * (150 - k); else -> 0 }
                s % 300 in 150.0..180.0 && s < 3_600 -> 60          // a gear down for half a minute, and back up
                s >= 3_600 && i % 4 == 0 -> kmh + 2
                else -> kmh
            }
            val gear = when { v == 0 -> 0; town && k < 4 -> 1; town && k < 8 -> 2; town -> 3; v == 60 -> 5; else -> 6 }
            val rpm = when { v == 0 -> 1_500; town && (k in 2..3 || k in 6..7) -> shiftRpm; town -> 3_500; v == 60 -> shiftRpm; else -> 4_500 }
            val along = if (km <= turnAtKm) km else 2 * turnAtKm - km
            drift = drift * 0.97 + noise.nextGaussian()     // wanders by four metres or so, slowly, as a GPS height does
            val off = noise.nextGaussian() * 5 / 111_320
            Sample(
                0, startMs + i * 1_200L, v, rpm, if (v == 0 || (town && k in 145..150)) 0 else if (town) 10 else 15, gear, town && k in 146..149,
                points?.let { 90 - it * i / n }, 20_000.0 + km,
                lat = way?.let { lat0 + off + if (it == Way.NORTH) along / 111.32 else 0.0 },
                lon = way?.let { lon0 + off + if (it == Way.EAST) along / 111.32 / cos(Math.toRadians(lat0)) else 0.0 },
                altM = height?.let { it(km) + drift }, engineTempRaw = minOf(115, startRaw + (s / 12).toInt()),
            ).let { change(i, it) }.also { km += v * 1.2 / 3_600 }
        }
        val r = RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = startMs), samples)
        r.copy(id = dao.insertWithSamples(r, samples))
    }
}
