package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The tyres: beside the wheels in the Garage and on Bike health, live with the bike on and as last read with it off.
 * Every frame is invented and goes through the real decoder.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TyresFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx ->
        runBlocking { Bikes.add(ctx, "02:00:00:31:00:01", "RTR310_0001", "My RTR 310", "rtr310") }
        Settings(ctx).bikeAddress = "02:00:00:31:00:01"
    }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val telemetry = Telemetry()
    private val bytes = ByteArray(Frame.SIZE)

    @After fun gone() = rule.runOnUiThread { Live.switchTo(Source.None) }

    private fun tyre(rear: Boolean, psi: Int) = rule.runOnUiThread {
        Live.switchTo(Source.Bike)
        FrameBuilder.tpms(bytes, byteArrayOf(1, 2, 3, 4, 5, 6), rear = rear, psi = psi, tempC = 31, battDeciV = 30)
        FrameDecoder.decode(bytes, telemetry, System.currentTimeMillis())
        Live.countFrame(Source.Bike)
        Live.publish(telemetry, Source.Bike)
    }

    @Test fun onTheBikeInTheGarageThenAsLastReadWithTheBikeOff() {
        // A bike that has sent none shows none.
        rule.onNodeWithTag("garage-tyre-front").assertDoesNotExist()
        tyre(rear = false, psi = 33)
        tyre(rear = true, psi = 21)
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Front tyre 33 psi")).assertExists()
        rule.onNode(hasContentDescription("Rear tyre 21 psi, low")).assertExists()

        rule.onNodeWithTag("garage-tyre-rear").scrollTap()
        rule.onNodeWithText("Rear tyre is low").performScrollTo().assertExists()
        rule.onNodeWithTag("tyres-when", useUnmergedTree = true).assertExists()

        // A rider who runs them softer: the level is theirs to set, and the card follows it.
        rule.onNodeWithTag("tyres-alert-level").scrollTap()
        rule.onNodeWithTag("threshold-tyre_low").performScrollTo().assertTextEquals("25 psi")
        repeat(4) { rule.onNodeWithTag("threshold-tyre_low").scrollTap() }   // 28, 30, 32, round to 20
        rule.onNodeWithTag("threshold-tyre_low").assertTextEquals("20 psi")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText("Both tyres fine").performScrollTo().assertExists()

        // Key off: the same figures, no longer as live ones, and the card says when they are from.
        rule.runOnUiThread { Live.switchTo(Source.None) }
        rule.waitForIdle()
        rule.onNodeWithText("Last reading").performScrollTo().assertExists()
        rule.onNode(hasContentDescription("Rear tyre, 21 psi, 31\u00A0°C")).assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNode(hasTestTag("garage-tyre-front").and(hasContentDescription("last read at", substring = true))).assertExists()
    }

    @Test fun keptForEachBikeAcrossARestart() {
        tyre(rear = false, psi = 33)
        rule.runOnUiThread { Live.switchTo(Source.None) }
        val first = runBlocking { Bikes.active(freshApp.context)!! }
        runBlocking { Bikes.add(freshApp.context, "02:00:00:31:00:02", "RTR310_0002", "The other one", "rtr310") }
        rule.runOnUiThread { LastKnown.follow(freshApp.context) }
        rule.waitForIdle()
        rule.onNodeWithTag("garage-tyre-front").assertDoesNotExist()

        runBlocking { Bikes.choose(freshApp.context, first) }
        rule.activityRule.scenario.recreate()
        rule.awaitNode(hasContentDescription("Front tyre 33 psi, last read", substring = true))
    }
}
