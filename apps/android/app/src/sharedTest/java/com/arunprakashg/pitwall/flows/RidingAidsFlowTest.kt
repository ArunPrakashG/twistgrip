package com.arunprakashg.pitwall.flows

import kotlinx.coroutines.flow.first
import com.arunprakashg.pitwall.protocol.Indicator
import com.arunprakashg.pitwall.live.Live
import android.content.Context
import android.os.SystemClock
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.view.WindowCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.alerts.SpeedAlert
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.Appearance
import com.arunprakashg.pitwall.ui.MainActivity
import com.arunprakashg.pitwall.ui.cockpit.AutoTheme
import com.arunprakashg.pitwall.ui.common.EconomyUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Settings' speed alert, economy unit and Auto cockpit theme, from the setting to where the rider sees it. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RidingAidsFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(seed = ::seedRide)
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val settings get() = Settings(freshApp.context)
    private val telemetry = Telemetry()
    private val frame = ByteArray(Frame.SIZE)

    private fun openSettings() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("settings").assertExists()
    }

    /** One live frame at [speed] through the decoder and the alert rules, as the link thread would hand it over. */
    private fun ride(speed: Int, from: Source = Source.Demo) = rule.runOnUiThread {
        FrameBuilder.live(frame, speed, 120_000, fuelPct = 60, topSpeedKmh = 120, throttlePct = 40, zeroTo60DeciS = 48, avgKmpl = 34, rpm = 6_000)
        FrameDecoder.decode(frame, telemetry, System.currentTimeMillis())
        Watch.onFrame(from, telemetry, System.currentTimeMillis())
    }

    @Test fun speedAlertStepsShowsTheBikesLimitAndFlashesTheCockpit() {
        // The bike reports its own over-speed limit, 110 km/h; Pitwall keeps it for Settings.
        rule.runOnUiThread {
            FrameBuilder.trip(frame, rangeKm = 200, tripDeciKm = 0, tripHours = 0, tripMinutes = 0, tripKmpl = 34, overspeedLimit = 110)
            FrameDecoder.decode(frame, telemetry, System.currentTimeMillis())
            Watch.onFrame(Source.Bike, telemetry, System.currentTimeMillis())
        }
        assertEquals(110, settings.clusterSpeedLimit)

        // Settings has one Alerts row, which names the speed alert; its controls sit behind the gear on Alerts.
        openSettings()
        rule.onNodeWithText("Speed alert at 100\u00A0km/h · indicator, fuel, battery and more").performScrollTo().assertExists()
        rule.onNodeWithTag("open-alerts").scrollTap()
        rule.onNodeWithTag("alerts").assertExists()
        rule.onNodeWithContentDescription("Alert settings").tap()
        rule.onNodeWithTag("alert-settings-page").assertExists()
        rule.onNodeWithTag("speed-alert").performScrollTo()
        rule.onNodeWithTag("speed-alert-value").assertTextEquals("100")
        rule.onNodeWithText("Chime and flash at 100\u00A0km/h").assertExists()
        rule.onNodeWithText("The bike's own warning stays at 110 km/h. Only the bike can change that.").assertExists()

        // Above the bike's limit, the note says the bike warns first.
        repeat(3) { rule.onNodeWithTag("speed-alert-raise").tap() }
        rule.onNodeWithTag("speed-alert-value").assertTextEquals("115")
        rule.onNodeWithText("Your bike warns first, at 110 km/h. Only the bike can change that.").assertExists()
        assertEquals(115, settings.speedAlertKmh)

        // Down in fives to 60, then off; off can only go back up, to 60.
        repeat(11) { rule.onNodeWithTag("speed-alert-lower").tap() }
        rule.onNodeWithTag("speed-alert-value").assertTextEquals("60")
        rule.onNodeWithTag("speed-alert-lower").tap()
        rule.onNodeWithTag("speed-alert-value").assertTextEquals("OFF")
        rule.onNode(hasText("Off") and hasTestTag("open-spoken-alerts").not() and hasTestTag("open-rain-check").not()).assertExists()
        rule.onNodeWithTag("speed-alert-lower").assertIsNotEnabled()
        assertEquals(0, settings.speedAlertKmh)
        rule.onNodeWithTag("speed-alert-raise").tap()
        rule.onNodeWithTag("speed-alert-value").assertTextEquals("60")
        assertEquals(60, settings.speedAlertKmh)

        // Switching it off and on again returns to the last speed, and a preset jumps straight there.
        rule.onNodeWithTag("speed-alert-toggle").tap()
        assertEquals(0, settings.speedAlertKmh)
        rule.onNodeWithTag("speed-alert-toggle").tap()
        rule.onNodeWithTag("speed-alert-value").assertTextEquals("60")
        rule.onNodeWithTag("speed-alert-preset-80").tap()
        rule.onNodeWithTag("speed-alert-value").assertTextEquals("80")
        rule.onNodeWithTag("speed-alert-preset-60").tap()
        assertEquals(60, settings.speedAlertKmh)

        // Riding with the cockpit open: crossing 60 flashes the screen edge.
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithTag("alerts").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.tab("Cockpit").performClick()
        rule.onNodeWithTag("cockpit").assertExists()
        rule.mainClock.autoAdvance = false
        ride(50)
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("speed-alert-flash").assertDoesNotExist()
        ride(65)
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithContentDescription("Speed alert, 65 km/h").assertExists()
        rule.mainClock.advanceTimeBy(2_000)
        rule.onNodeWithTag("speed-alert-flash").assertDoesNotExist()

        // Hovering around the limit doesn't fire again; easing off 5 km/h below re-arms it.
        ride(57); ride(64)
        assertEquals(65, SpeedAlert.firedAtKmh.intValue)
        ride(50); ride(61)
        assertEquals(61, SpeedAlert.firedAtKmh.intValue)
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithContentDescription("Speed alert, 61 km/h").assertExists()
        rule.mainClock.autoAdvance = true
    }

    @Test fun economyUnitChangesEveryReadout() {
        val month = SimpleDateFormat("MMMM", Locale.UK).format(Date())
        openSettings()
        // 33 km on 10% of the 11 l tank: 30.0 km/l, or 3.3 L/100 km.
        rule.onNodeWithTag("economy-sub").performScrollTo().assertTextEquals("$month: 30.0 km/l")
        rule.onNodeWithTag("economy-L/100 km").scrollTap()   // under the label now, so scroll to it
        rule.onNodeWithTag("economy-sub").assertTextEquals("$month: 3.3 L/100 km")
        assertEquals(EconomyUnit.LitresPer100Km.name, settings.economyUnit)

        rule.tab("Insights").performClick()   // the month's economy moved here from the Garage's Fuel card (#54)
        // The month is added up off the main thread, so the figure comes a moment after the screen.
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("insight-economy") and hasContentDescription("3.3 litres per 100 kilometres", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasTestTag("insight-economy") and hasContentDescription("3.3 litres per 100 kilometres", substring = true)).performScrollTo().assertExists()

        // It sticks across a restart, and km/l comes back the same way.
        rule.activityRule.scenario.recreate()
        assertEquals(EconomyUnit.LitresPer100Km, Appearance.economy)
        openSettings()
        rule.onNodeWithTag("economy-km/l").scrollTap()
        rule.onNodeWithTag("economy-sub").assertTextEquals("$month: 30.0 km/l")
        rule.tab("Insights").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("insight-economy") and hasContentDescription("30.0 kilometres per litre", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasTestTag("insight-economy") and hasContentDescription("30.0 kilometres per litre", substring = true)).performScrollTo().assertExists()
    }

    @Test fun autoThemeFollowsTheLightOnlyInTheCockpit() {
        openSettings()
        rule.onNodeWithTag("open-personalize").scrollTap()
        rule.onNodeWithText("Auto switches to Sunlight in bright light.").performScrollTo().assertExists()
        rule.onNodeWithTag("theme-Auto").scrollTap()
        assertEquals("Auto", settings.cockpitTheme)
        rule.onNodeWithTag("personalize-done").performClick()

        rule.tab("Cockpit").performClick()
        rule.onNodeWithTag("cockpit").assertExists()
        rule.onNodeWithContentDescription("Sunlight colours").assertExists()   // Night until it's bright
        // The system's own icons go with the background: white on Night, ink on Sunlight.
        fun inkIcons() = rule.runOnUiThread {
            WindowCompat.getInsetsController(rule.activity.window, rule.activity.window.decorView).let { listOf(it.isAppearanceLightStatusBars, it.isAppearanceLightNavigationBars) }
        }
        assertEquals(listOf(false, false), inkIcons())

        // Bright sun on the phone, held: Sunlight.
        val t0 = SystemClock.elapsedRealtime()
        rule.runOnUiThread { AutoTheme.onLux(20_000f, t0); AutoTheme.onLux(20_000f, t0 + AutoTheme.HOLD_MS) }
        rule.onNodeWithContentDescription("Night colours").assertExists()
        assertEquals(listOf(true, true), inkIcons())

        // Shade and a brief dark patch don't flip it back; staying dark does.
        rule.runOnUiThread { AutoTheme.onLux(4_000f, t0 + 4_000); AutoTheme.onLux(500f, t0 + 5_000); AutoTheme.onLux(20_000f, t0 + 6_000) }
        rule.onNodeWithContentDescription("Night colours").assertExists()
        rule.runOnUiThread { AutoTheme.onLux(500f, t0 + 7_000); AutoTheme.onLux(500f, t0 + 7_000 + AutoTheme.HOLD_MS) }
        rule.onNodeWithContentDescription("Sunlight colours").assertExists()

        // Leaving the cockpit (back, here) stops listening; Settings still says Auto.
        rule.runOnUiThread { AutoTheme.onLux(20_000f, t0 + 11_000); AutoTheme.onLux(20_000f, t0 + 11_000 + AutoTheme.HOLD_MS) }
        rule.onNodeWithContentDescription("Night colours").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithTag("cockpit").assertDoesNotExist()
        assertEquals(false, AutoTheme.sunlight)
        assertEquals(listOf(false, false), inkIcons())
        assertEquals("Auto", settings.cockpitTheme)

        // The cockpit's own button picks a theme outright.
        rule.tab("Cockpit").performClick()
        rule.onNodeWithContentDescription("Sunlight colours").performClick()
        rule.onNodeWithContentDescription("Night colours").assertExists()
        assertEquals("Sunlight", settings.cockpitTheme)
        assertNotEquals("Auto", settings.cockpitTheme)
    }

    @Test fun alertThresholdsStepAndTheRulesFollowThemWithTheSideStand() {
        // Fuel 60% with 200 km of range, upright, from the demo: 20% of the tank is about 66 km.
        rule.runOnUiThread {
            Live.switchTo(Source.Demo)
            val now = System.currentTimeMillis()
            FrameBuilder.status(frame, gear = 3, engineTempC = 80, batteryV = 13, sideStandDown = false)
            FrameDecoder.decode(frame, telemetry, now)
            FrameBuilder.trip(frame, rangeKm = 200, tripDeciKm = 0, tripHours = 0, tripMinutes = 0, tripKmpl = 34)
            FrameDecoder.decode(frame, telemetry, now)
            FrameBuilder.live(frame, 30, 120_000, fuelPct = 60, topSpeedKmh = 80, throttlePct = 20, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 4_000)
            FrameDecoder.decode(frame, telemetry, now)
            Live.publish(telemetry, Source.Demo)
        }

        rule.onNodeWithTag("garage-alerts").scrollTap()
        rule.onNodeWithTag("alerts-settings").tap()
        rule.onNodeWithTag("threshold-indicator").performScrollTo().assertTextEquals("25 s")
        rule.onNodeWithTag("threshold-indicator").performClick()
        rule.onNodeWithTag("threshold-indicator").assertTextEquals("30 s")
        rule.onNodeWithTag("threshold-indicator").performClick()   // round to the first
        rule.onNodeWithTag("threshold-indicator").assertTextEquals("15 s")
        assertEquals(15, settings.indicatorAlertS)

        rule.onNodeWithTag("threshold-fuel_low").performScrollTo().assertTextEquals("10%")
        rule.onNodeWithText("Tank below this level, read upright · ≈ 33\u00A0km of range").assertExists()
        repeat(2) { rule.onNodeWithTag("threshold-fuel_low").performClick() }
        rule.onNodeWithTag("threshold-fuel_low").assertTextEquals("20%")
        rule.onNodeWithText("Tank below this level, read upright · ≈ 66\u00A0km of range").assertExists()
        assertEquals(20, settings.lowFuelAlertPct)
        // The rider's own choices are still switched on.
        assertEquals(true, settings.alertIndicator)
        assertEquals(true, settings.alertFuel)

        // Left indicator blinking at 30 km/h: 15 s is now enough.
        val t0 = System.currentTimeMillis() - 20_000
        rule.runOnUiThread {
            FrameBuilder.status(frame, gear = 3, engineTempC = 80, batteryV = 13, sideStandDown = false, indicator = Indicator.LEFT)
            FrameDecoder.decode(frame, telemetry, t0)
            Watch.onFrame(Source.Demo, telemetry, t0)
            Watch.onFrame(Source.Demo, telemetry, t0 + 15_000)
            // 18% of fuel, moving and upright, is under the new 20% line.
            FrameBuilder.live(frame, 30, 120_010, fuelPct = 18, topSpeedKmh = 80, throttlePct = 20, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 4_000)
            FrameDecoder.decode(frame, telemetry, t0 + 16_000)
            Watch.onFrame(Source.Demo, telemetry, t0 + 16_000)
            // And the side stand drops at 30 km/h.
            FrameBuilder.status(frame, gear = 3, engineTempC = 80, batteryV = 13, sideStandDown = true)
            FrameDecoder.decode(frame, telemetry, t0 + 17_000)
            Watch.onFrame(Source.Demo, telemetry, t0 + 17_000)
        }
        val dao = PitwallDb.get(freshApp.context).garage()
        rule.waitUntil(5_000) {
            val titles = runBlocking { dao.alerts().first() }.map { it.title }
            "Left indicator on for 15 s" in titles && "Fuel at 18%" in titles && "Side stand down" in titles
        }
    }

    /** The cluster sends its limit and whether its alert is on, both settings. Only riding past the limit is over speed. */
    @Test fun overSpeedIsLoggedFromTheSpeedNotFromTheClustersSetting() {
        val dao = PitwallDb.get(freshApp.context).garage()
        fun logged() = runBlocking { dao.alerts().first() }.filter { it.kind == AlertKind.OVERSPEED }
        fun limit(on: Boolean, at: Long) = rule.runOnUiThread {
            FrameBuilder.trip(frame, rangeKm = 200, tripDeciKm = 0, tripHours = 0, tripMinutes = 0, tripKmpl = 34, overspeedLimit = 110, overspeedOn = on)
            FrameDecoder.decode(frame, telemetry, at)
            Watch.onFrame(Source.Bike, telemetry, at)
        }
        fun ride(kmh: Int, fromS: Int, toS: Int, t0: Long) = rule.runOnUiThread {
            for (s in fromS until toS) {
                FrameBuilder.live(frame, kmh, 120_000, fuelPct = 60, topSpeedKmh = 142, throttlePct = 40, zeroTo60DeciS = 48, avgKmpl = 34, rpm = 6_000)
                FrameDecoder.decode(frame, telemetry, t0 + s * 1_000L)
                Watch.onFrame(Source.Bike, telemetry, t0 + s * 1_000L)
            }
        }
        val t0 = System.currentTimeMillis() - 600_000
        // The setting is on at a standstill and in town, and then off again: nothing to log.
        limit(on = true, at = t0)
        ride(0, 0, 60, t0)
        ride(70, 60, 120, t0)
        limit(on = false, at = t0 + 120_000)
        ride(130, 121, 140, t0)
        ride(60, 140, 150, t0)
        // On, and past it: 20 s with a dip to right at the limit, 142 at most. A second blip of 3 s is too short.
        limit(on = true, at = t0 + 150_000)
        ride(125, 151, 160, t0)
        ride(110, 160, 162, t0)
        ride(142, 162, 172, t0)
        ride(90, 172, 180, t0)
        ride(115, 180, 183, t0)
        ride(90, 183, 190, t0)
        rule.waitUntil(5_000) { logged().isNotEmpty() }
        Thread.sleep(500)
        assertEquals(listOf("Over 110 km/h for 20 s"), logged().map { it.title })
        assertEquals("Peak 142 km/h. The limit is the one set on the cluster.", logged().single().detail)
        // It is history, not news: the cluster already warned, so no notification follows it.
        val shade = freshApp.context.getSystemService(android.app.NotificationManager::class.java)
        assertEquals(false, shade.activeNotifications.any { it.notification.extras.getString("android.title").orEmpty().startsWith("Over 110") })
    }

    /** The MIL is lit at key-on as a bulb check. Only a light that stays on with the engine running is an alert. */
    @Test fun engineLightAlertsOnlyOnceTheEngineIsRunning() {
        val dao = PitwallDb.get(freshApp.context).garage()
        fun milAlerts() = runBlocking { dao.alerts().first() }.count { it.title == "Engine warning light" }
        fun frames(at: Long, rpm: Int, mil: Boolean) = rule.runOnUiThread {
            FrameBuilder.status(frame, gear = 0, engineTempC = 40, batteryV = 12, sideStandDown = true, mil = mil)
            FrameDecoder.decode(frame, telemetry, at)
            Watch.onFrame(Source.Bike, telemetry, at)
            FrameBuilder.live(frame, 0, 120_000, fuelPct = 60, topSpeedKmh = 120, throttlePct = 0, zeroTo60DeciS = -1, avgKmpl = 34, rpm = rpm)
            FrameDecoder.decode(frame, telemetry, at)
            Watch.onFrame(Source.Bike, telemetry, at)
        }
        val t0 = System.currentTimeMillis() - 120_000
        // Key on, engine off: the light is on for a minute, and nothing fires.
        for (s in 0..60 step 5) frames(t0 + s * 1_000L, rpm = 0, mil = true)
        // Started: the bulb check clears within a few seconds, still nothing.
        frames(t0 + 61_000, rpm = 1_400, mil = true)
        frames(t0 + 64_000, rpm = 1_400, mil = false)
        frames(t0 + 70_000, rpm = 1_400, mil = false)
        Thread.sleep(1_000)
        assertEquals(0, milAlerts())
        // Now it comes on with the engine running, and stays on: that's a real warning.
        frames(t0 + 80_000, rpm = 1_400, mil = true)
        frames(t0 + 92_000, rpm = 1_400, mil = true)
        rule.waitUntil(5_000) { milAlerts() == 1 }
    }

    /** Off until asked for. It counts from the last real stop, waits out slow traffic, and speaks once per stretch. */
    @Test fun breakReminderCountsFromTheLastRealStop() {
        val shade = freshApp.context.getSystemService(android.app.NotificationManager::class.java)
        fun said() = shade.activeNotifications.map { it.notification.extras }
            .firstOrNull { it.getString("android.title") == "Time for a break?" }?.getString("android.text")
        val t0 = System.currentTimeMillis() - 6 * 3_600_000L
        /** A frame every 5 s at [kmh], from minute [from] until minute [to]. */
        fun ride(kmh: Int, from: Int, to: Int) = rule.runOnUiThread {
            for (at in t0 + from * 60_000L until t0 + to * 60_000L step 5_000L) {
                FrameBuilder.live(frame, kmh, 120_000, fuelPct = 60, topSpeedKmh = 90, throttlePct = 20, zeroTo60DeciS = 48, avgKmpl = 34, rpm = 4_000)
                FrameDecoder.decode(frame, telemetry, at)
                Watch.onFrame(Source.Bike, telemetry, at)
            }
        }

        // Off to start with: over an hour of riding says nothing.
        assertEquals(false, settings.alertBreak)
        ride(60, 0, 65)
        assertEquals(null, said())

        // On, and stepped from 90 round to 60 min, on the alert settings page.
        openSettings()
        rule.onNodeWithTag("open-alerts").scrollTap()
        rule.onNodeWithContentDescription("Alert settings").tap()
        rule.onNodeWithText("Break reminder").scrollTap()
        assertEquals(true, settings.alertBreak)
        rule.onNodeWithTag("threshold-break_reminder").scrollTap()
        rule.onNodeWithTag("threshold-break_reminder").scrollTap()
        assertEquals(60, settings.breakReminderMin)

        // A 12 min stop starts the count again. A 4 min one, for fuel, doesn't.
        ride(0, 65, 77)
        ride(60, 77, 107)
        ride(0, 107, 111)
        ride(60, 111, 136)
        assertEquals(null, said())
        // The hour runs out while crawling in traffic, so it waits for the road to open.
        ride(12, 136, 145)
        assertEquals(null, said())
        ride(60, 145, 146)
        assertEquals("68 min of riding since your last stop.", said())

        // Once per stretch, and it is about the rider, so it isn't in the bike's alert history.
        shade.cancelAll()
        ride(60, 146, 200)
        assertEquals(null, said())
        assertEquals(0, runBlocking { PitwallDb.get(freshApp.context).garage().alerts().first() }.count { it.kind == AlertKind.BREAK_REMINDER })
    }

    private companion object {
        fun seedRide(context: Context) = runBlocking(Dispatchers.IO) {
            val start = System.currentTimeMillis() - 60_000
            PitwallDb.get(context).rides().insert(
                Ride(origin = RideOrigin.DEMO, startMs = start - 600_000, endMs = start, durationS = 600, distanceKm = 33.0, avgSpeedKmh = 40, fuelUsedPct = 10),
            )
            Unit
        }
    }
}
