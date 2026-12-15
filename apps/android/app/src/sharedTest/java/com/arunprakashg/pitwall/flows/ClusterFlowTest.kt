package com.arunprakashg.pitwall.flows

import android.Manifest
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.arunprakashg.pitwall.cluster.Cluster
import com.arunprakashg.pitwall.cluster.ClusterSetup
import com.arunprakashg.pitwall.cluster.FrameTap
import com.arunprakashg.pitwall.cluster.Labs
import com.arunprakashg.pitwall.cluster.PhoneStateReceiver
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.protocol.CallStatus
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The cluster link without a bike. Every frame the app would send is logged with "toBike" false,
 * so these flows check exactly what the cluster would have been told.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ClusterFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val phone: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.ANSWER_PHONE_CALLS,
    )
    @get:Rule(order = 2) val freshApp = FreshApp()
    @get:Rule(order = 3) val rule = createAndroidComposeRule<MainActivity>()

    private val context: Context get() = freshApp.context

    private fun sent() = Cluster.sent.value.map { it.text }
    private fun waitForSent(text: String, timeoutMs: Long = 15_000) =
        rule.waitUntil(timeoutMs) { sent().any { it.startsWith(text) } }

    @Before fun quietCluster() {
        Cluster.setCall(CallStatus.IDLE, 0)
        Cluster.clearLog()
    }

    private fun openDiagnostics() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-diagnostics").scrollTap()
        rule.onNodeWithTag("diagnostics").assertExists()
    }

    @Test fun diagnosticsTestButtonsDescribeEveryFrame() {
        openDiagnostics()
        rule.onNodeWithText("No bike linked: test frames are only logged").assertExists()
        // The live fuel burn's calibration to the gauge is reported here, not on Fuel.
        rule.onNodeWithTag("fuel-calibration").performScrollTo().assert(hasText("Live fuel burn is a model", substring = true))

        // Arrow codes step up one per tap, so the rider can map them on the bike.
        rule.onNodeWithTag("diag-arrow").scrollTap()
        rule.onNodeWithTag("diag-arrow").performClick()
        waitForSent("Nav · 150 m · arrow 1")
        assertTrue(sent().toString(), "Nav · 150 m · arrow 0" in sent())

        rule.onNodeWithTag("diag-track").scrollTap()
        waitForSent("Music · playing")
        assertTrue(sent().toString(), "Title · Twistgrip test" in sent() && "Artist · RTR 310" in sent())

        // A test call rings for 3 s, with the caller repeated, then counts as missed and settles to idle.
        rule.onNodeWithTag("diag-test-call").scrollTap()
        waitForSent("Caller · Twistgrip test")
        waitForSent("Status · call rejected · missed 1")
        assertTrue(sent().count { it == "Caller · Twistgrip test" } >= 3)
        waitForSent("Status · call idle · missed 1")

        assertFalse("nothing reached a bike", Cluster.sent.value.any { it.toBike })
        rule.onNodeWithTag("diag-sent").assertExists()
        rule.onNodeWithTag("diag-clear-sent").scrollTap()
        rule.waitUntil(5_000) { Cluster.sent.value.isEmpty() }
    }

    private fun openCluster() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-integrations").scrollTap()
        rule.onNodeWithTag("open-cluster").scrollTap()
        rule.onNodeWithTag("cluster").assertExists()
    }

    private fun phone(state: String) = PhoneStateReceiver().onReceive(
        context,
        Intent(TelephonyManager.ACTION_PHONE_STATE_CHANGED).putExtra(TelephonyManager.EXTRA_STATE, state),
    )

    @Test fun callsOnTheClusterFollowAnAnsweredCall() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-calls-music").scrollTap()
        // The phone permissions are already granted, so the switch turns on without a dialog.
        rule.onNodeWithTag("calls-toggle").scrollTap()
        rule.waitUntil(5_000) { Settings(context).callsOnCluster }

        // The number is never read, so the cluster says "Call" rather than who is calling.
        phone(TelephonyManager.EXTRA_STATE_RINGING)
        waitForSent("Caller · Call")
        phone(TelephonyManager.EXTRA_STATE_OFFHOOK)
        waitForSent("Status · call in call · missed 0")
        phone(TelephonyManager.EXTRA_STATE_IDLE)
        waitForSent("Status · call ended · missed 0")
        waitForSent("Status · call idle · missed 0")

        // Missed calls off: an unanswered call is still rejected on the cluster but not counted.
        Cluster.clearLog()
        phone(TelephonyManager.EXTRA_STATE_RINGING)
        waitForSent("Caller · Call")
        phone(TelephonyManager.EXTRA_STATE_IDLE)
        waitForSent("Status · call rejected · missed 0")
        waitForSent("Status · call idle · missed 0")

        // Missed calls on: the count goes up.
        rule.onNodeWithTag("missed-toggle").scrollTap()
        rule.waitUntil(5_000) { Settings(context).clusterMissed }
        phone(TelephonyManager.EXTRA_STATE_RINGING)
        waitForSent("Caller · Call")
        phone(TelephonyManager.EXTRA_STATE_IDLE)
        waitForSent("Status · call rejected · missed 1")
        waitForSent("Status · call idle · missed 1")

        // Both off again: broadcasts are ignored.
        rule.onNodeWithTag("calls-toggle").scrollTap()
        rule.onNodeWithTag("missed-toggle").scrollTap()
        rule.waitUntil(5_000) { !Settings(context).callsOnCluster && !Settings(context).clusterMissed }
        Cluster.clearLog()
        phone(TelephonyManager.EXTRA_STATE_RINGING)
        Thread.sleep(1_500)
        assertTrue(sent().toString(), sent().none { it.startsWith("Caller") })
        phone(TelephonyManager.EXTRA_STATE_IDLE)
    }

    @Test fun aMissingPermissionStaysVisibleInsteadOfSwitchingOff() {
        Settings(context).callsOnCluster = true
        org.robolectric.Shadows.shadowOf(context.applicationContext as android.app.Application)
            .denyPermissions(Manifest.permission.READ_PHONE_STATE)
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-calls-music").scrollTap()
        rule.onNodeWithTag("calls-permission").performScrollTo().assertExists()
        assertTrue("the rider's switch is kept", Settings(context).callsOnCluster)
    }

    @Test fun nowPlayingFromSettingsNeedsOnlyOneSwitch() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-calls-music").scrollTap()
        rule.onNodeWithTag("labs-music").scrollTap()
        rule.waitUntil(5_000) { Settings(context).labsMusic }
        assertTrue("the Labs switch is left alone", !Settings(context).labsOn)
        // Notification access is off here, so the disclosure comes first and the fix stays on the page.
        rule.onNodeWithText("Not now").performClick()
        rule.onNodeWithTag("media-permission").performScrollTo().assertExists()
    }

    @Test fun riderNameWaitsForSwitchOnAndLabsStayLocked() {
        openCluster()
        rule.onNodeWithText("Up to date").assertExists()

        // A name typed here waits for the next switch-on; the preview shows it in capitals.
        rule.onNodeWithTag("rider-name").performScrollTo().performTextInput("Arun 310!")
        rule.waitUntil(5_000) { Settings(context).riderName == "Arun 310!" }   // the cluster still gets ARUN 310, below
        rule.onNodeWithText("1 change waiting").assertExists()
        rule.onNodeWithText("ARUN 310").assertExists()
        rule.onNodeWithText("8 / 17").assertExists()

        // The bike switches on (the link calls this on the first frame): the name goes five times.
        ClusterSetup.onSwitchOn(context)
        rule.waitUntil(10_000) { sent().count { it == "Rider name · ARUN 310" } == 5 }
        // With no bike linked nothing was delivered, so the change is still waiting.
        assertFalse(Cluster.sent.value.any { it.toBike })
        rule.onNodeWithText("1 change waiting").assertExists()

        // Labs rows do nothing until Labs is on.
        rule.onNodeWithTag("labs-message").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("labs-toggle").scrollTap()
        rule.onNodeWithTag("labs-message").performScrollTo().assertIsEnabled().performClick()
        rule.waitUntil(5_000) { Settings(context).let { it.labsOn && it.labsMessage } }
        rule.onNodeWithTag("custom-message").performScrollTo().assertExists()
        rule.onNodeWithText("2 changes waiting").assertExists()
        rule.onNodeWithText("RIDE SAFE").assertExists()

        // Preview a call draws the incoming-call overlay for a few seconds, and sends nothing.
        Cluster.clearLog()
        rule.onNodeWithTag("preview-call").performScrollTo()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("preview-call").performClick()
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithTag("call-overlay").assertExists()
        rule.onNodeWithText("ANSWER ON YOUR PHONE").assertExists()
        // The overlay fades once the 4.5 s bar runs out; on slow machines that can land a frame late.
        rule.mainClock.autoAdvance = true
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("call-overlay").fetchSemanticsNodes().isEmpty() }
        assertTrue(sent().toString(), sent().isEmpty())

        rule.onNodeWithTag("open-inspector").scrollTap()
        rule.onNodeWithTag("diagnostics").assertExists()
    }

    @Test fun inspectorDecodesTheDemoStream() {
        rule.onNodeWithTag("demo-toggle").scrollTap()
        openDiagnostics()
        rule.onNodeWithText("Demo bike: replaying the demo ride").assertExists()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("5A 10").fetchSemanticsNodes().size >= 2 }
        // Following 5A 10 by default.
        rule.onNodeWithTag("diag-kind").assertTextEquals("Live")
        rule.onNodeWithText("Engine speed").assertExists()

        rule.onNodeWithTag("chip-5A 11").scrollTap()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Status").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("diag-kind").assertTextEquals("Status")
        rule.onNodeWithText("Backlight / mode").assertExists()

        // As sent: payload bytes XORed with EA.
        rule.onNodeWithTag("diag-as-sent").scrollTap()
        rule.onNodeWithText("2–18 XORED WITH EA · REST AS IS").assertExists()

        // Pausing freezes what is shown while frames keep arriving.
        rule.onNodeWithTag("diag-pause").scrollTap()
        val shown = rule.onNodeWithTag("diag-bytes").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first()
        val before = FrameTap.version
        rule.waitUntil(5_000) { FrameTap.version > before + 10 }
        rule.waitForIdle()
        assertTrue(rule.onNodeWithTag("diag-bytes").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first() == shown)
    }

    @Test fun mapsGuidanceBecomesANavFrame() {
        // What Google Maps posts while it navigates; Labs reads only this.
        val n = Notification.Builder(context, "test")
            .setContentTitle("250 m")
            .setContentText("Turn right onto MG Road")
            .setSubText("12 min · 5.3 km · 10:42 ETA")
            .build()
        Labs.onMapsNotification(n)
        waitForSent("Nav · 250 m · arrow 0")

        val arrive = Notification.Builder(context, "test")
            .setContentTitle("Arrive at destination")
            .setContentText("Your destination is on the left")
            .build()
        Labs.onMapsNotification(arrive)
        waitForSent("Nav · 0 m · arrow 34")
    }
}
