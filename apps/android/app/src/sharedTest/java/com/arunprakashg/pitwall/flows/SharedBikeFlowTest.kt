package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.bike3d.BikeGl
import com.arunprakashg.pitwall.bike3d.BikeLook
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.bikes.Bike
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.share.SharedBike
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import com.arunprakashg.pitwall.ui.logbook.RideFiles
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import javax.xml.parsers.DocumentBuilderFactory

/** What a rider shares carries the app's name and the bike the ride was on, as it is painted, and not whichever is connected now. */
@RunWith(AndroidJUnit4::class)
class SharedBikeFlowTest {
    private val painted = BikeLook.READY.last()
    private var mine = 0L
    private var scooter = 0L
    private var onMine = 0L
    private var onScooter = 0L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> runBlocking { seed(ctx) } }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private suspend fun seed(ctx: Context) {
        val db = PitwallDb.get(ctx)
        mine = db.bikes().insert(Bike(name = "Red one", modelId = "rtr310", addedMs = 1))
        scooter = db.bikes().insert(Bike(name = "Salt & pepper", modelId = "ntorq", addedMs = 2))
        Settings(ctx).bikeId = mine
        Settings(ctx).bikeLook = painted.json()
        val t = 1_700_000_000_000L
        suspend fun add(start: Long, bike: Long): Long {
            val s = (0 until 600).map { i ->
                Sample(rideId = 0, tMs = start + i * 1_000L, speedKmh = 40, rpm = 4_000, throttlePct = null, gear = 3, brake = false,
                    fuelPct = 50, odoKm = 100.0 + i * 0.011, lat = 0.5 + i * 1e-4, lon = 0.5 + i * 5e-5)
            }
            return db.rides().insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = start, endMs = start + 600_000, bikeId = bike), s), s)
        }
        onMine = add(t, mine)
        onScooter = add(t + 7_200_000, scooter)
    }

    private fun share(ride: Long, check: () -> Unit) =
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, DeepLink.ride(ride))).use {
            rule.awaitNode(hasContentDescription("Share this ride")).tap()
            rule.awaitNode(hasTestTag("share-ride"))
            check()
        }

    @Test fun theBikeIsOnThePictureUntilItIsTakenOff() {
        BikeGl.forced = true
        share(onMine) {
            rule.awaitNode(hasTestTag("ride-card-bike")).performScrollTo().assertIsOn()
            rule.onNodeWithText("In the paint and decals you gave it").assertExists()
            rule.onNodeWithTag("ride-card-bike").tap()
            rule.waitForIdle()
            rule.onNodeWithTag("ride-card-bike").assertIsOff()
        }
    }

    @Test fun aBikeThereIsNoModelOfHasNoSwitch() {
        BikeGl.forced = true
        share(onScooter) {
            rule.awaitNode(hasText("Hide start and finish"))
            rule.waitForIdle()
            rule.onNodeWithTag("ride-card-bike").assertDoesNotExist()
        }
    }

    @Test fun aRideKeepsItsOwnBike() = runBlocking {
        BikeGl.forced = true
        val ctx = freshApp.context
        Settings(ctx).bikeId = scooter
        val b = SharedBike.of(ctx, mine)
        assertEquals("Apache RTR 310", b.name)
        assertEquals(painted, b.look)
        val other = SharedBike.of(ctx, null)
        assertEquals("Ntorq", other.name)
        assertNull(other.look)
    }

    @Test fun theRouteFileNamesTheAppAndTheBike() = runBlocking {
        val rides = PitwallDb.get(freshApp.context).rides()
        val ride = rides.get(onMine)!!
        assertTrue(RideFiles.baseName(ride).matches(Regex("twistgrip-ride-\\d{8}-\\d{4}")))
        val out = ByteArrayOutputStream()
        RideFiles.writeGpx(ride, rides.samples(onMine), "Salt & <pepper>", out)
        // A name with an ampersand must not break the file for the app that opens it.
        val gpx = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(out.toByteArray().inputStream()).documentElement
        fun one(tag: String) = gpx.getElementsByTagName(tag).item(0)
        assertEquals("Twistgrip", gpx.getAttribute("creator"))
        assertEquals("https://twistgrip.arunprakashg.com", one("link").attributes.getNamedItem("href").nodeValue)
        assertEquals("Salt & <pepper>, logged with Twistgrip", one("desc").textContent)
        assertEquals(600, gpx.getElementsByTagName("trkpt").length)
    }
}
