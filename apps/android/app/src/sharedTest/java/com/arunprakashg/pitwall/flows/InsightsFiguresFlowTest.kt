package com.arunprakashg.pitwall.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.ui.insights.Figure
import com.arunprakashg.pitwall.ui.insights.InsightFigures
import com.arunprakashg.pitwall.ui.insights.InsightTrends
import com.arunprakashg.pitwall.ui.insights.Need
import com.arunprakashg.pitwall.ui.insights.NewRoads
import com.arunprakashg.pitwall.ui.insights.RideSumsStore
import com.arunprakashg.pitwall.ui.insights.Trend
import com.arunprakashg.pitwall.ui.insights.TrendTile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Random
import kotlin.math.cos

/**
 * The newer Insights figures, from half a year of made-up riding on a grid in the open sea. June has short, cold
 * morning rides through town with a red light every three minutes, three long afternoons (one over a hill, one with a
 * height the GPS got wrong, one on a road never ridden before) and an evening out after dark. January to May are the
 * same long road north, twice a month, but for March, when the bike hardly moved.
 */
@RunWith(AndroidJUnit4::class)
class InsightsFiguresFlowTest {
    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()

    private val zone = ZoneId.systemDefault()
    private val now = at(6, 28, 12)
    private val dao get() = PitwallDb.get(freshApp.context).rides()
    private val noise = Random(7)

    private fun at(month: Int, day: Int, hour: Int) = LocalDateTime.of(2026, month, day, hour, 0).atZone(zone).toInstant().toEpochMilli()

    /** One degree north of the equator, where the clock's noon is about the sun's, so 8 AM is light and 8 PM is dark in any time zone. */
    private val lat0 = 1.0
    private val lon0 = zone.rules.getOffset(java.time.Instant.ofEpochMilli(now)).totalSeconds / 240.0

    private enum class Way { NORTH, EAST }

    /**
     * A reading every 1.2 seconds for [minutes]. In [town], 150 seconds at 32 km/h and then 50 at a red light; on the
     * open road, [kmh] held steady in the first hour and less so later. The GPS is a few metres off, both ways and in height.
     */
    private fun ride(
        startMs: Long, minutes: Double, town: Boolean, kmh: Int = 64, points: Int?, way: Way? = Way.NORTH, turnAtKm: Double = 1e9,
        startRaw: Int = 55, shiftRpm: Int = 5_000, height: ((km: Double) -> Double)? = { 50.0 }, change: (i: Int, Sample) -> Sample = { _, s -> s },
    ): Ride = runBlocking {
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

    private fun halfAYear() {
        for (m in 1..5) if (m != 3) repeat(2) { ride(at(m, 5 + it * 9, 9), 104.0, town = false, points = 25) }
        ride(at(3, 5, 9), 5.5, town = true, points = 1)

        for (d in 1..6) ride(at(6, d, 8), 12.0, town = true, points = 2, shiftRpm = 7_000)
        // Home before the engine was warm, and once with a temperature byte that can't be right.
        for (d in 7..10) ride(at(6, d, 8), 5.5, town = true, points = 1, shiftRpm = 7_000) { i, s -> if (d == 8 && i == 100) s.copy(engineTempRaw = 250) else s }
        ride(at(6, 12, 14), 150.0, town = false, points = 34, height = { km -> 50 + 300 * ((km - 20) / 30).coerceIn(0.0, 1.0) - 300 * ((km - 100) / 30).coerceIn(0.0, 1.0) })
        ride(at(6, 13, 14), 150.0, town = false, points = 34) { i, s -> if (i in 2_000..2_030) s.copy(altM = 480.0) else s }
        ride(at(6, 14, 14), 150.0, town = false, points = 34, way = Way.EAST)
        // After dark: out along the same road and back, with twelve minutes at a stall, key on, and no heights or fuel.
        ride(at(6, 15, 20), 90.0, town = false, points = null, way = Way.EAST, turnAtKm = 50.0, height = null, startRaw = 100) { i, s -> if (i in 1_000..1_600) s.copy(speedKmh = 0) else s }
    }

    private fun all() = runBlocking { dao.allFinished() }
    private fun june() = all().filter { it.startMs >= at(6, 1, 0) }
    private fun figures(rides: List<Ride> = june(), earlier: List<Ride> = emptyList()) = runBlocking { InsightFigures.load(freshApp.context, rides, earlier) }
    private fun roads(month: List<Ride> = june()) = runBlocking { NewRoads.load(freshApp.context, month, all()) }
    private fun trends() = runBlocking { InsightTrends.load(freshApp.context, all(), now) }
    private fun <T> known(f: Figure<T>): T = (f as? Figure.Known)?.value ?: (f as Figure.NotYet).let { throw AssertionError("${it.needs}: ${it.have} of ${it.need}") }
    private fun waits(f: Figure<*>, needs: Need, have: Int) = (f as Figure.NotYet).let { assertEquals(needs, it.needs); assertEquals(have, it.have) }
    private fun near(want: Double, got: Double, by: Double, what: String) = assertTrue("$what: wanted $want, got $got", Math.abs(want - got) <= by)

    @Test fun eachFigureSaysWhatTheRidingWas() {
        halfAYear()
        val f = figures()

        // 22 red lights of 50 seconds. The stall isn't traffic, and neither is anything before setting off.
        val standing = known(f.standing)
        assertEquals(22, standing.stops)
        near(22 * 50.0, standing.standingS.toDouble(), 45.0, "standing")
        assertEquals(8, standing.worst?.hour)
        near(20.0, standing.worst!!.pct!!.toDouble(), 2.0, "standing at eight")
        assertNull("nobody rode at noon", standing.byHour[12].pct)

        // 55 at the start and 115 once settled, five a minute: warm, at 105, after ten minutes.
        val cold = known(f.cold)
        assertEquals("the six, the four and the three", 13, cold.starts)
        assertEquals(4, cold.endedCold)
        near(10.0, cold.minutesToWarm!!, 0.2, "minutes to warm")
        assertEquals(7_000, cold.topRpm)
        assertTrue("some of the cold time was over 5,000 rpm", cold.highRevS in 1..cold.coldS / 4)

        // One hill. The GPS wandering by its few metres climbs nothing, nor does the height it got wrong.
        val hills = known(f.hills)
        near(300.0, hills.climbM.toDouble(), 25.0, "climb")
        near(300.0, hills.descentM.toDouble(), 25.0, "descent")
        near(350.0, hills.highest!!.gpsM.toDouble(), 20.0, "highest")
        assertEquals(at(6, 12, 14), june().first { it.id == hills.highest!!.rideId }.startMs)
        near(june().filter { it.startMs != at(6, 15, 20) }.sumOf { it.distanceKm }, hills.km, 13.0, "kilometres with a height")

        // The later hours are rougher than the first at the same speed.
        val held = known(f.holding).hours
        assertEquals("the evening went half an hour into its second", listOf(2 to 4, 3 to 3), held.map { it.hour to it.rides })
        for (h in held) assertTrue("${h.smooth} against ${h.firstHour}", h.smooth < h.firstHour - 5)

        val fuel = known(f.fuel)
        near(118 * 0.11, fuel.litres, 0.01, "litres")
        near(fuel.litres, fuel.town.litres + fuel.open.litres, 0.01, "town and open road")
        assertTrue("town burns more for each kilometre", fuel.town.kmpl!! < fuel.open.kmpl!!)
        assertTrue("high revs cost more than their time", fuel.highRevFuelPct >= fuel.highRevTimePct)
        assertEquals(10, fuel.short!!.rides)
        near(fuel.short!!.km / (16 * 0.11), fuel.short!!.kmpl, 0.01, "short trips")

        // An hour and a half after dark; the last long ride home was at half past four.
        val night = known(f.night)
        near(90 * 60.0, night.darkS.toDouble(), 5.0, "after dark")
        near(night.darkS * 100.0 / night.placedS, night.pct.toDouble(), 0.5, "share after dark")

        // North as far as May went is known, the rest of it is new once, and so is the road east.
        val north = 160.0 - 111
        val roads = known(roads())
        near(north + 160, roads.newKm, 6.0, "new roads")
        near(june().sumOf { it.distanceKm }, roads.routedKm, 15.0, "kilometres with a route")
        assertEquals(setOf(at(6, 12, 14), at(6, 14, 14)), june().filter { it.id in roads.byRide }.map { it.startMs }.toSet())
    }

    @Test fun thisMonthAgainstTheUsual() {
        halfAYear()
        val trends = trends()
        val economy = known(trends.getValue(TrendTile.ECONOMY))
        assertEquals(13, economy.months.size)
        assertEquals("January, February, April and May", 4, economy.months.dropLast(1).count { it.value != null })
        near(40.0, economy.usual.middle, 1.0, "usual economy")
        assertEquals(Trend.Change.AS_USUAL, economy.change)
        val shift = known(trends.getValue(TrendTile.SHIFT_UP))
        near(5_000.0, shift.usual.middle, 1.0, "usual shift")
        assertEquals(Trend.Change.HIGHER, shift.change)
        waits(trends.getValue(TrendTile.STOP_FROM_50), Need.THIS_MONTH, 0)
        assertEquals(Trend.Change.LOWER, known(trends.getValue(TrendTile.BEFORE_TEN)).change)
    }

    @Test fun tooLittleRidingSaysWhatIsMissing() {
        val one = ride(at(6, 1, 8), 5.5, town = true, points = 1)
        figures().let { f ->
            waits(f.standing, Need.MINUTES, 5)
            waits(f.cold, Need.LONG_RIDES, 0)
            waits(f.hills, Need.KM_WITH_HEIGHT, 2)
            waits(f.holding, Need.RIDES_PAST_AN_HOUR, 0)
            waits(f.fuel, Need.GAUGE_POINTS, 1)
            waits(f.night, Need.MINUTES_PLACED, 5)
        }
        waits(roads(), Need.EARLIER_KM, 0)
        assertTrue(trends().values.all { it is Figure.NotYet })

        // Three hours of a bike that sends its speed and nothing else.
        runBlocking { dao.delete(one.id) }
        repeat(3) { d -> ride(at(6, 2 + d, 10), 65.0, town = false, points = null, way = null, height = null) { _, s -> s.copy(rpm = null, throttlePct = null, gear = null, brake = null, engineTempRaw = null, odoKm = null) } }
        figures().let { f ->
            assertEquals(0, known(f.standing).pct)
            waits(f.cold, Need.LONG_RIDES, 0)
            waits(f.hills, Need.KM_WITH_HEIGHT, 0)
            waits(f.fuel, Need.GAUGE_POINTS, 0)
            waits(f.night, Need.MINUTES_PLACED, 0)
        }
        assertEquals(Figure.NotYet::class, roads()::class)
    }

    @Test fun olderRidesSayWhatWarmIs() {
        repeat(3) { ride(at(5, 5 + it, 9), 40.0, town = false, points = 10) }
        for (d in 1..5) ride(at(6, d, 8), 5.5, town = true, points = 1)
        waits(figures().cold, Need.LONG_RIDES, 0)
        val cold = known(figures(earlier = all() - june().toSet()).cold)
        assertEquals(5, cold.endedCold)
        assertNull(cold.minutesToWarm)
    }

    @Test fun aRideIsReadOnceAndAnOldFileAgain() {
        halfAYear()
        val before = figures()
        val roads = known(roads())
        trends()
        val sums = File(freshApp.context.noBackupFilesDir, "insights")
        assertEquals(all().size, sums.listFiles()!!.size)

        // A file from the version before this one, which had no figures in it.
        val hilly = june().first { it.startMs == at(6, 12, 14) }
        val file = File(sums, "${hilly.id}")
        val (stamp, body) = DataInputStream(file.inputStream()).use { it.readUTF() to it.readBytes() }
        DataOutputStream(file.outputStream()).use { it.writeUTF("3" + stamp.substring(stamp.indexOf(':'))); it.write(body, 0, body.size / 2) }
        assertEquals(known(before.hills).climbM, known(figures().hills).climbM)
        assertEquals(stamp, DataInputStream(file.inputStream()).use { it.readUTF() })

        // With the samples gone, the figures can only come from what was kept.
        PitwallDb.get(freshApp.context).openHelper.writableDatabase.execSQL("DELETE FROM sample")
        val after = figures()
        assertEquals(known(before.standing).standingS, known(after.standing).standingS)
        assertEquals(known(before.cold).minutesToWarm!!, known(after.cold).minutesToWarm!!, 0.0)
        assertEquals(known(before.holding).hours.map { it.smooth }, known(after.holding).hours.map { it.smooth })
        assertEquals(known(before.fuel).town.litres, known(after.fuel).town.litres, 0.0)
        assertEquals(known(before.night).darkS, known(after.night).darkS)
        assertEquals(roads.newKm, known(roads()).newKm, 0.0)

        // Deleting a ride takes the roads it was on with it.
        val kept = File(freshApp.context.noBackupFilesDir, "insight_roads")
        assertTrue(kept.exists())
        RideSumsStore.rideDeleted(freshApp.context, hilly.id)
        assertFalse(kept.exists() || file.exists())
    }
}
