package com.arunprakashg.pitwall.flows

import android.app.NotificationManager
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.alerts.RainCheck
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** The rain check (#219), against a weather service that runs in the test and notes what it was asked. Made-up places. */
@RunWith(AndroidJUnit4::class)
class RainCheckFlowTest {
    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private val context get() = freshApp.context
    private val asked = CopyOnWriteArrayList<List<String>>()
    private var chances: List<Int?> = listOf(90, 10, 20, 40, 70, 80, 60)
    private lateinit var server: ServerSocket

    /** Twenty to two in the afternoon, so the first whole hour left is the one from 1 PM. */
    private var now = LocalDate.now().atTime(13, 40).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val oneOClock get() = LocalDate.now().atTime(13, 0).atZone(ZoneId.systemDefault()).toEpochSecond()

    @Before fun aWeatherService() {
        server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (true) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                s.use {
                    val lines = it.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine() }.takeWhile(String::isNotEmpty).toList() }
                    asked += lines
                    val body = """{"hourly":{"time":[${chances.indices.joinToString(",") { i -> "${oneOClock + i * 3600L}" }}],"precipitation_probability":[${chances.joinToString(",")}]}}"""
                    it.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray()); flush() }
                }
            }
        }
        RainCheck.service = "http://127.0.0.1:${server.localPort}"
        RainCheck.clock = { now }
    }

    @After fun closed() = server.close()

    private fun aRide(route: Boolean = true): Unit = runBlocking {
        val bike = Bikes.add(context, "AA:BB:CC:00:0A:1B", "RTR310_0A1B", "My RTR 310", Models.RTR_310.id).id
        fun sample(t: Long, lat: Double, lon: Double) = Sample(0, t, 40, 5_000, 20, 4, false, 60, 5_000.0, if (route) lat else null, if (route) lon else null)
        val start = now - 7_200_000
        PitwallDb.get(context).rides().insertWithSamples(
            Ride(origin = RideOrigin.BIKE, startMs = start, endMs = start + 1_800_000, durationS = 1_800, distanceKm = 20.0, bikeId = bike, hasRoute = route),
            listOf(sample(start, 12.111111, 77.111111), sample(start + 1_800_000, 12.345678, 77.654321)),
        )
    }

    /** What the bike's service does when the link first goes live after the key is turned. */
    private fun switchOn() = RainCheck.onSwitchOn(context)
    private fun await(what: () -> Boolean) = rule.waitUntil(10_000) { what() }
    private fun last() = RainCheck.last(context)
    private fun notices() = context.getSystemService(NotificationManager::class.java).activeNotifications.filter { it.notification.channelId == "rain" }

    private fun open(route: String, block: () -> Unit) = ActivityScenario.launch<MainActivity>(DeepLink.intent(context, route)).use { block() }

    @Test fun offUntilAskedForThenSaysWhenRainIsLikely() {
        aRide()
        switchOn()
        open("AlertSettings") {
            rule.awaitNode(hasTestTag("open-rain-check")).scrollTap()
            rule.awaitNode(hasTestTag("rain-on")).assertIsOff().tap()
            // Nothing goes anywhere before a yes, and "Not now" leaves it off.
            rule.awaitNode(hasTestTag("rain-no")).tap()
            rule.onNodeWithTag("rain-on").assertIsOff()
            assertFalse(Settings(context).rainCheck)
            assertTrue(asked.isEmpty())

            rule.onNodeWithTag("rain-on").tap()
            rule.awaitNode(hasTestTag("rain-yes")).tap()
            rule.onNodeWithTag("rain-on").assertIsOn()
            rule.onNodeWithTag("rain-last").assertTextContains("Not yet. The first is when you next switch the bike on")

            switchOn()
            await { last().forecast != null }
            rule.awaitNode(hasTestTag("rain-last") and hasText("Today 1:40 PM. Rain likely from 4 PM"))
        }
        // The rounded area and the question, and nothing that says whose phone or bike it is.
        val request = asked.single()
        assertEquals(
            "GET /v1/forecast?latitude=12.3&longitude=77.7&hourly=precipitation_probability&forecast_hours=7&timeformat=unixtime&timezone=auto HTTP/1.1",
            request.first(),
        )
        assertEquals(setOf("host", "connection", "accept-encoding", "user-agent"), request.drop(1).map { it.substringBefore(":").lowercase() }.toSet())
        assertTrue(request.first { it.startsWith("User-Agent") }, request.first { it.startsWith("User-Agent") }.startsWith("User-Agent: okhttp/"))
        assertEquals("Rain likely from 4 PM", notices().single().notification.extras.getString("android.title"))

        open(DeepLink.GARAGE) {
            rule.awaitNode(hasTestTag("rain-heads-up")).assertTextContains("Rain likely from 4 PM").assertTextContains("70% · around where your last ride ended")
            // The hour that is over by now is left out: six bars, from this one on.
            rule.onNodeWithTag("rain-chart").assertContentDescriptionEquals("Chance of rain: 1 PM 10 percent, 2 PM 20 percent, 3 PM 40 percent, 4 PM 70 percent, 5 PM 80 percent, 6 PM 60 percent")
            rule.onNodeWithTag("rain-from").assertTextContains("Forecast from 1:40 PM")
            rule.onNodeWithTag("rain-credit").assertExists()
            rule.onNodeWithTag("rain-heads-up").tap()
            rule.onNodeWithTag("rain-hours").assertDoesNotExist()
        }

        // A petrol stop: on again within the hour asks nothing more. After an hour the old forecast is gone.
        now += 20 * 60_000
        switchOn()
        now += 41 * 60_000
        open(DeepLink.GARAGE) {
            rule.awaitNode(hasTestTag("garage-last-ride"))
            rule.onNodeWithTag("rain-heads-up").assertDoesNotExist()
        }
        assertEquals(1, asked.size)
    }

    @Test fun aDryForecastAndNoForecastSayNothingInGarage() {
        aRide()
        RainCheck.set(context, true)
        chances = listOf(90, 10, 20, 40, null, 49, 0)
        switchOn()
        await { last().forecast != null }
        assertTrue(notices().isEmpty())

        // The internet is gone at the next one. That question never left the phone, so it doesn't use up the hour.
        now += 3_600_000
        val address = RainCheck.service
        RainCheck.service = "http://127.0.0.1:9"
        switchOn()
        await { last().miss == RainCheck.Miss.NoInternet }
        open("RainCheck") { rule.awaitNode(hasTestTag("rain-last") and hasText("Today 1:40 PM. No internet since, so there's no forecast now")) }
        open(DeepLink.GARAGE) {
            rule.awaitNode(hasTestTag("garage-last-ride"))
            rule.onNodeWithTag("rain-heads-up").assertDoesNotExist()
        }
        chances = listOf(0, 0, 80, 0, 0, 0, 0, 0)
        RainCheck.service = address
        await { switchOn(); last().miss == null }
        assertEquals("Rain likely now", RainCheck.title(RainCheck.headsUp(context)!!))

        // Turned off, it forgets the forecast and asks nothing.
        open("RainCheck") {
            rule.awaitNode(hasTestTag("rain-on")).assertIsOn().tap()
            rule.onNodeWithTag("rain-on").assertIsOff()
        }
        assertEquals(RainCheck.Last(), last())
        assertTrue(notices().isEmpty())
        now += 7_200_000
        switchOn()
        assertEquals(2, asked.size)
    }

    @Test fun aRideWithNoRouteAsksNothing() {
        aRide(route = false)
        RainCheck.set(context, true)
        switchOn()
        await { last().miss == RainCheck.Miss.NoArea }
        open("RainCheck") { rule.awaitNode(hasTestTag("rain-last") and hasText("Today 1:40 PM. Your last ride has no route, so there was no area to check")) }
        assertTrue(asked.isEmpty())
    }
}
