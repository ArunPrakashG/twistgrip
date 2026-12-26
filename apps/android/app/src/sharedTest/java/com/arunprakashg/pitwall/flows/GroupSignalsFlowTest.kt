package com.arunprakashg.pitwall.flows

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.account.Account
import com.arunprakashg.pitwall.account.Accounts
import com.arunprakashg.pitwall.account.Api
import com.arunprakashg.pitwall.designsystem.PitwallTheme
import com.arunprakashg.pitwall.groups.Frames
import com.arunprakashg.pitwall.groups.GroupRide
import com.arunprakashg.pitwall.groups.SignalKind
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.ui.cockpit.CockpitLayout
import com.arunprakashg.pitwall.ui.cockpit.CockpitScreen
import com.arunprakashg.pitwall.ui.cockpit.CockpitTheme
import com.arunprakashg.pitwall.ui.groups.LiveRideScreen
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer

/** What a rider tells the group from the cockpit, through the real server to a second rider. Needs the same server as [GroupRideFlowTest]. */
@RunWith(AndroidJUnit4::class)
class GroupSignalsFlowTest {
    @get:Rule val freshApp = FreshApp()
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val url: String? = System.getenv("TWISTGRIP_E2E_URL")
    private val token: String? = System.getenv("TWISTGRIP_E2E_TOKEN")
    private val token2: String? = System.getenv("TWISTGRIP_E2E_TOKEN2")
    private lateinit var me: Api
    private lateinit var session: String
    private lateinit var rider: Rider

    /** The second rider's phone. */
    private inner class Rider : WebSocketListener() {
        @Volatile var signals: Frames.Signals? = null
        val ws: WebSocket = OkHttpClient().newWebSocket(Request.Builder().url("$url/live/$session").header("Authorization", "Bearer $token2").build(), this)
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            val f = ByteBuffer.wrap(bytes.toByteArray())
            if (f.get().toInt() and 0xFF == Frames.SIGNALS) signals = Frames.signals(f)
        }
        fun tell(kind: SignalKind?, id: Int) = ws.send(Frames.signal(kind, id, 0).toByteString())
        fun saw() = ws.send(Frames.got(signals!!.upto).toByteString())
        fun hears(kind: SignalKind?) = rule.waitUntil(15_000) { signals != null && signals!!.list.firstOrNull()?.kind == kind }
    }

    private fun ride(title: String) {
        assumeTrue(url != null && token != null && token2 != null)
        Accounts.base = url!!
        Account(freshApp.context).apply { secret = "unused"; userId = "e2e"; displayName = "E2E"; token = this@GroupSignalsFlowTest.token }
        me = Api(url, { token })
        val other = Api(url, { token2 })
        runBlocking {
            val group = me.createGroup(title, "").getString("id")
            other.joinLink(me.newLink(group).getString("token"))
            session = me.startSession(group).getString("id")
            other.joinSession(session)
            GroupRide.begin(freshApp.context, session, group, title)
        }
        rider = Rider()
        rule.waitUntil(15_000) { rider.signals != null && GroupRide.state.value?.connected == true }
    }

    @After fun tidy() = runBlocking {
        if (::rider.isInitialized) rider.ws.cancel()
        if (::session.isInitialized) runCatching { me.endSession(session) }
        GroupRide.finish()
        Live.speed.intValue = 0
        Live.switchTo(Source.None)
    }

    private fun shown(tag: String) = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(tag: String) = rule.waitUntil(15_000) { shown(tag) }
    private fun waitForText(text: String) = rule.waitUntil(15_000) { rule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun a_rider_tells_the_group_from_the_cockpit_and_takes_it_back() {
        ride("Hill run")
        Live.switchTo(Source.Demo)
        Live.speed.intValue = 62
        rule.setContent { CockpitScreen(CockpitLayout.Full, CockpitTheme.Night, {}, {}, {}) }

        rule.onNodeWithTag("cockpit-group").assertIsDisplayed()
        rule.onNodeWithTag("cockpit-group").performClick()
        rule.onNodeWithTag("signal-break").tap()
        rider.hears(SignalKind.Break)
        waitForText("Seen by 0 of 1")
        rider.saw()
        waitForText("Seen by 1 of 1")
        assertTrue("the panel closed after sending", !shown("signal-panel"))
        rule.onNodeWithTag("signal-take-back").tap()
        rider.hears(null)
        rule.waitForIdle()
        assertNull(GroupRide.state.value!!.mine)

        // "Need help" is a hold: a touch that slips off sends nothing.
        rule.onNodeWithTag("cockpit-group").performClick()
        rule.onNodeWithTag("signal-help").performScrollTo().performClick()
        rule.waitForIdle()
        assertNull(GroupRide.state.value!!.mine)
        rule.hold(rule.onNodeWithTag("signal-help"))
        rider.hears(SignalKind.Help)
    }

    @Test fun a_signal_made_with_no_connection_goes_when_it_is_back() {
        ride("Tunnel")
        rule.setContent { PitwallTheme { LiveRideScreen(session, onBack = {}) } }
        waitFor("signal-fuel")
        GroupRide.dropConnection()
        rule.waitUntil(10_000) { GroupRide.state.value?.connected == false }
        rule.runOnUiThread { GroupRide.tell(SignalKind.Fuel) }
        assertEquals(false, GroupRide.state.value!!.mine!!.sent)
        rider.hears(SignalKind.Fuel)
        waitForText("Fuel sent")
    }

    @Test fun another_riders_signal_shows_in_the_cockpit_and_on_the_ride_page() {
        ride("Coast road")
        Live.switchTo(Source.Demo)
        Live.speed.intValue = 62
        var page by mutableStateOf(false)
        rule.setContent {
            if (page) PitwallTheme { LiveRideScreen(session, onBack = {}) }
            else CockpitScreen(CockpitLayout.Full, CockpitTheme.Night, {}, {}, {})
        }
        waitFor("cockpit-group")
        rider.tell(SignalKind.Fuel, 7)
        waitFor("signal-news")
        waitForText("Second needs fuel")
        assertTrue(shown("cockpit-group-dot"))

        // Standing still, the page has them by name, and the tiles to answer with.
        Live.speed.intValue = 0
        page = true
        waitFor("signal-Second")
        waitForText("Needs fuel · just now")
        waitFor("signal-wait")

        rider.tell(null, 7)
        rule.waitUntil(15_000) { !shown("signal-Second") }
    }
}

