package com.arunprakashg.pitwall.flows

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.surfaces.RideNotification
import com.arunprakashg.pitwall.ui.RideExport
import com.arunprakashg.pitwall.ui.MainActivity
import com.arunprakashg.pitwall.ui.logbook.VideoExport
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/**
 * A ride with red lights: 20 minutes at 36 km/h and 10 minutes standing with the key on, so 12 km in 30 minutes. The
 * average shown beside those two is 24 km/h, and the export for video says apart how long the bike was moving.
 */
@RunWith(AndroidJUnit4::class)
class AverageSpeedFlowTest {

    private val start = System.currentTimeMillis() - 26 * 3_600_000L
    private var rideId = 0L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> runBlocking { seed(ctx) } }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private suspend fun seed(ctx: Context) {
        // Four minutes riding, two at a light, five times over.
        var odo = 12_000.0
        val samples = (0..1_800).map { s ->
            val rolling = s % 360 < 240 && s < 1_800
            Sample(0, start + s * 1_000L, speedKmh = if (rolling) 36 else 0, rpm = if (rolling) 4_000 else 1_500, throttlePct = 20, gear = 3,
                brake = false, fuelPct = 50, odoKm = odo).also { if (rolling) odo += 0.01 }
        }
        rideId = PitwallDb.get(ctx).rides().insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = start), samples), samples)
    }

    @Test fun theAverageAgreesWithTheDistanceAndTimeBesideIt() {
        val context = freshApp.context
        runBlocking { RideNotification.saved(context, rideId) }
        val said = context.getSystemService(NotificationManager::class.java).activeNotifications
            .first { it.id == RideNotification.SAVED_ID }.notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(said, said.startsWith("12.0 km in 30 min · average 24 km/h"))

        // The spreadsheet from Your data.
        val lines = RideExport.summary(context).readLines()
        val row = lines[0].split(",").zip(lines[1].split(",")).toMap()
        assertEquals("12.0", row["distance_km"])
        assertEquals("30", row["riding_min"])
        assertEquals("24", row["avg_kmh"])

        // The longest ride, in the record book.
        ActivityScenario.launch<MainActivity>(DeepLink.intent(context, "Logbook")).use {
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("records-grid").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("record-longest"))
            rule.onNodeWithTag("record-longest").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("record-how").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("record-how").assert(hasText("30 min on", substring = true) and hasText("at 24 km/h on average", substring = true))
        }
    }

    @Test fun theVideoExportSaysHowLongTheBikeWasMoving() {
        val context = freshApp.context
        val ride = runBlocking { PitwallDb.get(context).rides().get(rideId)!! }
        val out = ByteArrayOutputStream()
        VideoExport.write(runBlocking { VideoExport.load(context, ride) }, out)
        val j = JSONObject(out.toString(Charsets.UTF_8.name()))
        val r = j.getJSONObject("ride")
        assertEquals(1_800, r.getInt("riding_s"))
        assertEquals(1_200, r.getInt("moving_s"))
        assertEquals(36, r.getInt("avg_moving_speed_kmh"))
        assertTrue(j.getString("summary"), j.getString("summary").contains("12.0 km in 30 min of riding, 20 min of it moving at 36 km/h on average"))
    }
}
