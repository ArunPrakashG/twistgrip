package com.arunprakashg.pitwall.flows

import android.app.Application
import android.app.NotificationManager
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.ChainCare
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.Lube
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.documents.BikeDocument
import com.arunprakashg.pitwall.documents.DocKind
import com.arunprakashg.pitwall.documents.DocumentReminders
import com.arunprakashg.pitwall.documents.Documents
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The chain (#264): the rider logs a lube with the bike off, sets how far apart they should be, is told when the
 * distance is up, and sees how well the bike is kept. A made-up bike that last stood at 8,412 km.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)   // real text widths
class ChainCareFlowTest {
    private var bikeId = 0L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(seed = { ctx ->
        ctx.getSystemService(NotificationManager::class.java).cancelAll()
        runBlocking { bikeId = Bikes.add(ctx, "02:00:00:31:00:01", "RTR310_0001", Bikes.defaultName(Models.RTR_310.id), Models.RTR_310.id).id }
        LastKnown.offer(84_120, 60, 200, 12, 0)
    })
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val app get() = freshApp.context.applicationContext as Application
    private val settings get() = Settings(app)
    private fun daysAgo(n: Int) = System.currentTimeMillis() - n * 86_400_000L
    private fun count(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().size
    private fun notices() = app.getSystemService(NotificationManager::class.java).activeNotifications.map { it.notification }
        .filter { it.extras.getCharSequence("android.title").toString() == "Chain lube due" }

    /** Seven lubes, one of them late, the last at 8,092 km two weeks ago. */
    private fun sevenLubes() = rule.runOnUiThread {
        val km = listOf(5_037, 5_504, 5_992, 6_682, 7_123, 7_618, 8_092)
        settings.chainLubes = km.mapIndexed { i, k -> Lube(daysAgo(14 + 17 * (km.size - 1 - i)), k.toDouble()) }
        ChainCare.changes.intValue++
    }

    /** The bike rides past with [km] on its clock. */
    private fun ride(km: Int) = rule.runOnUiThread {
        val t = Telemetry()
        val frame = ByteArray(Frame.SIZE)
        Live.switchTo(Source.Bike)
        FrameBuilder.live(frame, 40, km * 10, fuelPct = 60, topSpeedKmh = 120, throttlePct = 20, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 4_000)
        FrameDecoder.decode(frame, t, System.currentTimeMillis())
        Live.countFrame(Source.Bike)
        Live.publish(t, Source.Bike)
        Watch.onFrame(Source.Bike, t, System.currentTimeMillis())
    }

    private fun openHealth() {
        rule.onNodeWithTag("chip-battery").scrollTap()
        rule.waitUntil(5_000) { count("chain-card") == 1 }
    }

    @Test fun aLubeIsLoggedWithTheBikeOff() {
        openHealth()
        rule.onNodeWithText("NOT SET").performScrollTo().assertExists()
        rule.onNodeWithTag("chain-past").assertDoesNotExist()
        rule.onNodeWithTag("chain-log").scrollTap()
        rule.waitUntil(5_000) { count("lube-sheet") == 1 }
        rule.onNodeWithTag("lube-odo").assertTextContains("8412 km")
        rule.onNodeWithTag("lube-odo-note").assertTextContains("Last read today at", substring = true)
        // Emptied, there is nothing to save; more than the bike showed is pointed out.
        rule.onNodeWithTag("lube-odo").performTextReplacement("")
        rule.onNodeWithTag("lube-save").assertIsNotEnabled()
        rule.onNodeWithTag("lube-odo").performTextReplacement("84120")
        rule.onNodeWithTag("lube-odo-note").assertTextContains("more than the 8,412\u00A0km", substring = true)
        rule.onNodeWithTag("lube-odo").performTextReplacement("8400")
        rule.onNodeWithTag("every-400").scrollTap()
        rule.onNodeWithTag("lube-save").scrollTap()
        rule.waitUntil(5_000) { count("lube-sheet") == 0 }
        assertEquals(8_400.0, settings.chainLubes.single().km, 0.01)
        assertEquals(400, settings.chainLubeIntervalKm)

        rule.onNode(hasContentDescription("388 kilometres to the next lube")).performScrollTo().assertExists()
        rule.onNodeWithText("12\u00A0km since today").assertExists()
        rule.onNodeWithText("With the bike switched off, the distance is from the last time it was connected: today", substring = true).performScrollTo().assertExists()

        // A distance of the rider's own; one that makes no sense is not taken.
        rule.onNodeWithTag("chain-every").scrollTap()
        rule.waitUntil(5_000) { count("every-sheet") == 1 }
        rule.onNodeWithTag("every-other").scrollTap()
        rule.onNodeWithTag("every-done").assertIsNotEnabled()
        rule.onNodeWithTag("every-own").performTextInput("45")
        rule.onNodeWithTag("every-range").assertExists()
        rule.onNodeWithTag("every-own").performTextReplacement("450")
        rule.onNodeWithTag("every-done").scrollTap()
        rule.waitUntil(5_000) { settings.chainLubeIntervalKm == 450 }
        rule.onNode(hasContentDescription("438 kilometres to the next lube")).performScrollTo().assertExists()
    }

    @Test fun theAlertTakesTheRidersAnswer() {
        val on = daysAgo(14)
        settings.chainLubes = listOf(Lube(on, 8_000.0))
        ride(8_499)
        assertTrue(notices().isEmpty())
        ride(8_500)
        rule.waitUntil(5_000) { notices().size == 1 }
        val n = notices().single()
        assertEquals("500 km since the last one on ${Clock.format("d MMM", on)}.", n.extras.getCharSequence("android.text").toString())
        assertEquals(listOf("Lubed it", "Remind me in 50\u00A0km"), n.actions.map { it.title.toString() })

        // Not now: it goes, and comes back 50 km on, once.
        n.actions[1].actionIntent.send()
        rule.waitUntil(5_000) { rule.waitForIdle(); settings.chainRemindAtKm > 0 && notices().isEmpty() }
        ride(8_549)
        assertTrue(notices().isEmpty())
        ride(8_551)
        rule.waitUntil(5_000) { notices().size == 1 }

        // Done: logged where the bike stands, and quiet for another 500 km.
        notices().single().actions[0].actionIntent.send()
        rule.waitUntil(5_000) { rule.waitForIdle(); settings.chainLubes.size == 2 && notices().isEmpty() }
        assertEquals(8_551.0, settings.chainLubes.first().km, 0.01)
        ride(9_050)
        assertTrue(notices().isEmpty())
        ride(9_051)
        rule.waitUntil(5_000) { notices().size == 1 }

        // Due, the chain is the first card on Bike health.
        rule.waitForIdle()
        openHealth()
        rule.onNode(hasContentDescription("0 kilometres past the lube")).performScrollTo().assertExists()
    }

    @Test fun aPastLubeIsChangedAndRemoved() {
        sevenLubes()
        openHealth()
        rule.onNodeWithText("5 of the last 6 on time").performScrollTo().assertExists()
        rule.onNodeWithTag("chain-past").scrollTap()
        rule.waitUntil(5_000) { count("past-lubes") == 1 }
        rule.onNodeWithText("Every 509\u00A0km on average since ${Clock.day(daysAgo(14 + 17 * 6))}.").assertExists()
        rule.onNodeWithTag("lube-3").assertTextContains("690")
        rule.onNodeWithTag("lube-6").assertTextContains("First one")

        // The late one was typed wrong.
        rule.onNodeWithTag("lube-3").scrollTap()
        rule.waitUntil(5_000) { count("lube-sheet") == 1 }
        rule.onNodeWithTag("lube-odo").performTextReplacement("6482")
        rule.onNodeWithTag("lube-save").scrollTap()
        rule.waitUntil(5_000) { count("lube-sheet") == 0 }
        rule.onNodeWithTag("lube-3").assertTextContains("490")
        assertEquals(7, settings.chainLubes.size)

        rule.onNodeWithTag("lube-0").scrollTap()
        rule.waitUntil(5_000) { count("lube-sheet") == 1 }
        rule.hold(rule.onNodeWithTag("lube-remove").performScrollTo())
        rule.waitUntil(5_000) { settings.chainLubes.size == 6 }
        assertEquals(7_618f, settings.chainLubeKm)
    }

    @Test fun insightsSaysHowWellTheBikeIsKept() {
        rule.tab("Insights").performClick()
        rule.waitUntil(10_000) { count("upkeep-start") == 1 }
        rule.onNodeWithTag("upkeep-papers").performScrollTo().assertTextContains("None added")

        sevenLubes()
        val ends = DocumentReminders.today().plusDays(12)
        rule.runOnUiThread { settings.serviceLastKm = 6_020f; com.arunprakashg.pitwall.data.ServicePlan.changes.intValue++ }
        runBlocking { Documents.save(app, BikeDocument(kind = DocKind.Insurance, bikeId = bikeId, until = ends)) }
        rule.waitUntil(5_000) { count("upkeep-headline") == 1 }
        rule.onNodeWithTag("upkeep-headline").assertTextEquals("Well looked after")
        rule.onNodeWithTag("upkeep-line").assertTextEquals("Chain lubed on time 5 of the last 6 times. Next up: chain in 180\u00A0km.")
        rule.onNode(hasContentDescription("Kilometres between the last lubes: 467, 488, 690, 441, 495, 474. 320 since the last one.")).assertExists()
        rule.onNodeWithTag("upkeep-chain").assertTextContains("On track")
        rule.onNodeWithTag("upkeep-service").assertTextContains("2,608\u00A0km to go")
        rule.onNodeWithTag("upkeep-battery").assertTextContains("Not enough days yet")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("12 days left")).fetchSemanticsNodes().isNotEmpty() }

        // Its rows open Bike health, which has the papers too.
        rule.onNodeWithTag("upkeep-papers").scrollTap()
        rule.waitUntil(5_000) { count("health") == 1 && count("documents") == 1 }
        rule.onNodeWithTag("document-row-Insurance").performScrollTo().assertTextContains("12 DAYS")
        rule.onNodeWithTag("document-row-Insurance").scrollTap()
        rule.waitUntil(5_000) { count("health") == 0 }
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithContentDescription("Back").performClick()

        // Forgotten for 600 km.
        ride(8_700)
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Needs a look")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("upkeep-line").assertTextEquals("Chain lubed on time 5 of the last 6 times. The chain lube is 108\u00A0km past.")
    }

    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi")
    fun everyPageFitsANarrowPhoneWithLargeText() {
        RuntimeEnvironment.setFontScale(1.5f)
        sevenLubes()
        openHealth()
        // The tyres sit above it, so bring all of it on screen first.
        rule.onNodeWithTag("chain-past").performScrollTo()
        rule.assertTextFits("chain-card", atLeast = 8)
        rule.onNodeWithTag("chain-past").scrollTap()
        rule.waitUntil(5_000) { count("past-lubes") == 1 && count("health") == 0 }
        rule.assertTextFits("past-lubes", atLeast = 15)
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitUntil(5_000) { count("past-lubes") == 0 && count("health") == 1 }
        // The page comes back where it was left, scrolled down to the chain, with its Back above the screen.
        rule.onNodeWithContentDescription("Back").scrollTap()
        rule.waitUntil(5_000) { count("health") == 0 }
        rule.tab("Insights").performClick()
        rule.waitUntil(10_000) { count("upkeep-headline") == 1 }
        rule.assertTextFits("insight-upkeep", atLeast = 2)
        rule.onNodeWithTag("upkeep-papers").performScrollTo()
        rule.assertTextFits("upkeep-rows", atLeast = 10)
    }
}
