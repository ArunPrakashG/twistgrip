package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameFile
import com.arunprakashg.pitwall.protocol.Indicator
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.ui.MainActivity
import com.arunprakashg.pitwall.ui.logbook.VideoExport
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The export for an AI video editor: one JSON file with a summary, sync marks, events and the bike's readings. */
@RunWith(AndroidJUnit4::class)
class VideoExportFlowTest {

    // Invented: yesterday from 07:00, two legs either side of a 15 minute fuel stop; the hazards go on 30 s in, and the
    // engine is held past the shift light from 100 s to 103 s. In the evening, a ride imported from a CSV.
    private val t0 = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, -1); set(Calendar.HOUR_OF_DAY, 7); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private val evening = t0 + 12 * 3_600_000L
    private val moving = (0..600) + (1_500..1_980)

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(seed = { ctx: Context -> runBlocking { seed(ctx) } })
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private fun kmh(s: Int) = if (s <= 600) 60 else 45
    private fun rpm(s: Int) = if (s in 100..102) 9_500 else 5_000
    private fun odo(s: Int) = 5_000.0 + if (s <= 600) s * 60 / 3600.0 else 10.0 + (s - 1_500) * 45 / 3600.0

    private suspend fun seed(ctx: Context) {
        val db = PitwallDb.get(ctx)
        val samples = moving.map { s ->
            Sample(0, t0 + s * 1_000L, speedKmh = kmh(s), rpm = rpm(s), throttlePct = 30, gear = if (s < 300) 3 else 4, brake = false,
                fuelPct = if (s <= 600) 30 else 70, odoKm = odo(s), lat = 12.9 + s * 1e-5, lon = 77.6 + s * 1e-5, altM = 900.0)
        }
        val id = db.rides().insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = t0), samples), samples)
        // The bike's messages, ten a second: a live one and a status one together.
        val live = ByteArray(Frame.SIZE); val status = ByteArray(Frame.SIZE)
        FrameFile.Writer(File(Recorder.ridesDir(ctx), "$id.pwf"), t0).use { w ->
            for (s in moving) for (d in 0 until 10) {
                val at = t0 + s * 1_000L + d * 100L
                FrameBuilder.live(live, kmh(s), (odo(s) * 10).toInt(), if (s <= 600) 30 else 70, 60, 30, -1, 30, rpm(s))
                FrameBuilder.status(status, gear = if (s < 300) 3 else 4, engineTempC = 80, batteryV = 13, indicator = if (s in 30..32) Indicator.HAZARD else Indicator.OFF)
                w.write(at, live); w.write(at + 10, status)
            }
        }
        db.rides().update(db.rides().get(id)!!.copy(framesFile = "$id.pwf"))
        db.garage().insert(FillUp(atMs = t0 + 900_000L, odoKm = 5_010.0, litres = 4.0, pricePerLitre = 118.0, full = false, auto = true, fromPct = 30, toPct = 70))

        val imported = (0..600).map { s ->
            Sample(0, evening + s * 1_000L, speedKmh = 40, rpm = 4_000, throttlePct = 20, gear = 3, brake = false, fuelPct = 60, odoKm = 6_000.0 + s * 40 / 3600.0)
        }
        db.rides().insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.IMPORT, startMs = evening), imported), imported)
    }

    private fun export(startMs: Long): JSONObject {
        val ctx = rule.activity.applicationContext
        val ride = runBlocking { PitwallDb.get(ctx).rides().allFinished().first { it.startMs == startMs } }
        val out = ByteArrayOutputStream()
        VideoExport.write(runBlocking { VideoExport.load(ctx, ride) }, out)
        return JSONObject(out.toString(Charsets.UTF_8.name()))
    }

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

    @Test fun aRideWithTheBikesMessagesExportsAtTheirRate() {
        val j = export(t0)
        assertEquals(VideoExport.FORMAT, j.getString("format"))
        assertEquals(1, j.getInt("version"))
        val summary = j.getString("summary")
        assertTrue(summary, summary.contains("2 legs with 1 stop off the bike, 1 of them for fuel."))
        assertTrue(summary, summary.contains("1 run past the shift light"))

        // Times in UTC, and the phone's offset.
        val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        assertEquals(utc.format(Date(t0)), j.getJSONObject("ride").getString("start_utc"))
        assertEquals(TimeZone.getDefault().id, j.getJSONObject("clock").getString("time_zone"))

        // Ten readings a second while riding, one row for each live and status pair.
        val readings = j.getJSONObject("readings")
        assertEquals(10.0, readings.getDouble("per_second"), 0.01)
        val end = runBlocking { PitwallDb.get(rule.activity).rides().allFinished().first { it.startMs == t0 }.endMs!! }
        val expected = moving.sumOf { s -> (0 until 10).count { d -> t0 + s * 1_000L + d * 100L <= end } }
        assertEquals(expected, readings.getInt("count"))
        val names = readings.getJSONArray("columns").objects().map { it.getString("name") }
        assertEquals(listOf("t_ms", "speed_kmh", "rpm", "throttle_pct", "gear", "brake", "indicator", "fuel_pct", "odo_km", "lat", "lon", "alt_m"), names)
        val rows = readings.getJSONArray("rows")
        // 30.5 s in: the hazards are on, and the position is filled in halfway between the fixes at 30 s and 31 s.
        val row = (0 until rows.length()).map { rows.getJSONArray(it) }.first { it.getLong(0) == 30_500L }
        assertEquals(60, row.getInt(1))
        assertEquals("hazard", row.getString(6))
        assertEquals(12.9 + 30.5e-5, row.getDouble(9), 1e-6)

        // The hazards are the sync mark.
        val mark = j.getJSONArray("sync_marks").objects().single()
        assertEquals("indicator_hazard", mark.getString("kind"))
        assertEquals(30_000L, mark.getLong("t_ms"))

        // The fuel stop, the run past the shift light and the top speed, by time.
        val events = j.getJSONArray("events").objects()
        val fuel = events.single { it.getString("type") == "fuel_stop" }
        assertEquals(600_000L, fuel.getLong("t_ms"))
        assertEquals(900, fuel.getInt("seconds"))
        assertEquals(472, fuel.getInt("paid_rs"))
        assertEquals("E20 petrol", fuel.getString("fuel"))
        val revs = events.single { it.getString("type") == "high_revs" }
        assertEquals(100_000L, revs.getLong("t_ms"))
        assertEquals(9_500, revs.getInt("peak_rpm"))
        assertEquals(60, events.single { it.getString("type") == "top_speed" }.getInt("speed_kmh"))
        assertNotNull(events.firstOrNull { it.getString("type") == "fastest_minute" })
        assertEquals(events.map { it.getLong("t_ms") }.sorted(), events.map { it.getLong("t_ms") })

        val stop = j.getJSONArray("stops").getJSONObject(0)
        assertEquals(4.0, stop.getJSONObject("fuel").getDouble("litres"), 0.01)
        assertEquals(2, j.getJSONArray("legs").length())
        // 3rd to 4th at 300 s.
        val shifts = j.getJSONObject("gear_changes").getJSONArray("rows")
        assertEquals(1, shifts.length())
        assertEquals(300_000L, shifts.getJSONArray(0).getLong(0))
    }

    @Test fun anImportedRideFallsBackToItsSamples() {
        val j = export(evening)
        val readings = j.getJSONObject("readings")
        assertTrue(readings.getString("source").contains("imported"))
        assertEquals(1.0, readings.getDouble("per_second"), 0.01)
        assertEquals(601, readings.getInt("count"))
        assertTrue(readings.getJSONArray("rows").getJSONArray(0).isNull(6))
        assertEquals(0, j.getJSONArray("sync_marks").length())
        assertTrue(j.getString("summary").contains("Ridden in one go"))
    }

    @Test fun theRidePageOffersIt() {
        rule.tab("Logbook").performClick()
        rule.waitUntil(10_000) {
            runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasText("2 LEGS", substring = true)) }.isSuccess
        }
        rule.onNode(hasText("2 LEGS", substring = true)).tap()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("ride-detail").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasContentDescription("Export the ride")).performClick()
        rule.onNodeWithText("Export for video editing").assertExists()
    }
}
