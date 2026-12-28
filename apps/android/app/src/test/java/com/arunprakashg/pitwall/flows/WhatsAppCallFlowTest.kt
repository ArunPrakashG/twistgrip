package com.arunprakashg.pitwall.flows

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.cluster.Calls
import com.arunprakashg.pitwall.cluster.Cluster
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.protocol.CallStatus
import com.arunprakashg.pitwall.protocol.Handlebar
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A WhatsApp call on the bike (#261), from the notification Android asks calling apps to post. The phone never says
 * it is ringing. The frames are read from the cluster's own log, and the buttons are WhatsApp's.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WhatsAppCallFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val context: Context get() = freshApp.context
    private val settings get() = Settings(context)

    @Before fun quiet() { Cluster.setCall(CallStatus.IDLE, 0); Cluster.clearLog() }
    @After fun over() {
        Calls.onHandlebar(context, Handlebar.NONE)
        Calls.onState(context, TelephonyManager.EXTRA_STATE_IDLE)
        Calls.onWhatsAppGone(context, null)
        Thread.sleep(1_800)
    }

    private fun sent() = Cluster.sent.value.map { it.text }
    private fun waitForSent(text: String) = rule.waitUntil(10_000) { sent().any { it.startsWith(text) } }
    private fun callers() = sent().filter { it.startsWith("Caller") }.distinct()
    private fun button(name: String) = PendingIntent.getBroadcast(context, 0, Intent("wa.$name").setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)
    private fun pressed() = shadowOf(context.applicationContext as Application).broadcastIntents.mapNotNull { it.action }.filter { it.startsWith("wa.") }

    private fun post(key: String, name: String, style: (Person) -> Notification.Style?, takesScreen: Boolean = false) {
        val b = Notification.Builder(context, "test").setCategory(Notification.CATEGORY_CALL).setContentTitle(name)
        style(Person.Builder().setName(name).build())?.let { b.setStyle(it) }
        if (takesScreen) b.setFullScreenIntent(button("screen"), true)
        Calls.onWhatsApp(context, key, b.build())
    }
    private fun rings(name: String, key: String = "in") = post(key, name, { Notification.CallStyle.forIncomingCall(it, button("decline"), button("answer")) })
    private fun isUp(name: String, key: String = "up") = post(key, name, { Notification.CallStyle.forOngoingCall(it, button("hangup")) })
    private fun press(code: Int) { Calls.onHandlebar(context, Handlebar.NONE); Calls.onHandlebar(context, code) }

    @Test fun aWhatsAppCallShowsAndIsAnsweredAndEndedFromTheHandlebar() {
        settings.run { labsWhatsApp = true; clusterHandlebar = true; clusterMissed = true }
        rings("Asha")
        waitForSent("Caller · Asha")
        press(Handlebar.ANSWER)
        rule.waitUntil(5_000) { pressed() == listOf("wa.answer") }
        assertEquals("Answer the call", settings.lastButton)
        assertEquals("", settings.lastButtonProblem)

        // One notification makes way for the other, a moment apart. That is no missed call.
        Calls.onWhatsAppGone(context, "in")
        Thread.sleep(500)
        isUp("Asha")
        waitForSent("Status · call in call")
        Thread.sleep(1_500)
        assertTrue(sent().toString(), sent().none { it.startsWith("Status · call idle") })
        assertEquals(0, Cluster.missedCalls)

        press(Handlebar.REJECT)
        rule.waitUntil(5_000) { pressed() == listOf("wa.answer", "wa.hangup") }
        Calls.onWhatsAppGone(context, "up")
        waitForSent("Status · call idle")
        assertEquals(listOf("Caller · Asha"), callers())
        assertEquals(0, Cluster.missedCalls)
    }

    @Test fun aCallNobodyTookIsMissedAndOneIsRejected() {
        settings.run { labsWhatsApp = true; clusterMissed = true }
        // A name the cluster can't draw.
        rings("\u0D05\u0D2E\u0D4D\u0D2E")
        waitForSent("Caller · WhatsApp")
        press(Handlebar.REJECT)
        assertEquals("Answer from the handlebar is off.", settings.lastButtonProblem)
        Calls.onWhatsAppGone(context, "in")
        waitForSent("Status · call idle")
        assertEquals(1, Cluster.missedCalls)

        settings.clusterHandlebar = true
        Cluster.clearLog()
        rings("Ravi")
        waitForSent("Caller · Ravi")
        press(Handlebar.REJECT_WITH_SMS)
        rule.waitUntil(5_000) { pressed() == listOf("wa.decline") }
    }

    /** A phone whose WhatsApp doesn't use Android's call notification: the call still shows, and the buttons say why not. */
    @Test fun aCallWithoutButtonsStillShows() {
        settings.run { labsWhatsApp = true; clusterHandlebar = true }
        post("in", "Asha", { null }, takesScreen = true)
        waitForSent("Caller · Asha")
        press(Handlebar.ANSWER)
        assertEquals("WhatsApp gave no button for it.", settings.lastButtonProblem)
        assertEquals(emptyList<String>(), pressed())
    }

    @Test fun aPhoneCallKeepsTheClusterWhileWhatsAppComesAndGoes() {
        settings.run { labsWhatsApp = true; callsOnCluster = true }
        Calls.onState(context, TelephonyManager.EXTRA_STATE_OFFHOOK)
        waitForSent("Status · call in call")
        rings("Asha")
        waitForSent("Caller · Asha")
        Calls.onWhatsAppGone(context, "in")
        Thread.sleep(2_000)
        assertEquals(CallStatus.IN_CALL, Cluster.callStatus)
        Calls.onState(context, TelephonyManager.EXTRA_STATE_IDLE)
        rule.waitUntil(10_000) { Cluster.callStatus == CallStatus.IDLE }
    }

    @Test fun messagesAndASwitchThatIsOffSendNothing() {
        rings("Asha")
        settings.labsWhatsApp = true
        Calls.onWhatsApp(context, "msg", Notification.Builder(context, "test").setCategory(Notification.CATEGORY_MESSAGE).setContentTitle("Asha").setContentText("hi").build())
        Thread.sleep(800)
        assertTrue(sent().toString(), sent().isEmpty())
    }

    @Test @Config(qualifiers = "w390dp-h2200dp-xhdpi") fun theSwitchSaysWhatItReads() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-calls-music").scrollTap()
        rule.onNodeWithTag("calls-name-experimental").scrollTap()
        rule.onNodeWithTag("labs-whatsapp").scrollTap()
        rule.waitUntil(5_000) { settings.labsWhatsApp }
        rule.onNodeWithText("call notifications of your phone and WhatsApp", substring = true).assertExists()
        rule.onNodeWithText("Not now").performClick()
        rule.onNodeWithTag("labs-whatsapp").performScrollTo().assertTextContains("turn on answering in Calls and music", substring = true)
        rule.assertTextFits("experimental", atLeast = 10)
    }
}
