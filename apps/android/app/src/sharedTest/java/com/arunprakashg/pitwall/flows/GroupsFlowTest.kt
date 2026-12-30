package com.arunprakashg.pitwall.flows

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.account.Account
import com.arunprakashg.pitwall.account.Accounts
import com.arunprakashg.pitwall.account.Api
import com.arunprakashg.pitwall.account.ApiError
import com.arunprakashg.pitwall.groups.GroupRide
import com.arunprakashg.pitwall.designsystem.PitwallTheme
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.ui.groups.GroupDetailScreen
import com.arunprakashg.pitwall.ui.groups.GroupsScreen
import com.arunprakashg.pitwall.ui.groups.LiveRideScreen
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The group screens against the real server (services/api/README.md). They skip without it. */
@RunWith(AndroidJUnit4::class)
class GroupsFlowTest {
    @get:Rule val freshApp = FreshApp()
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val url: String? = System.getenv("TWISTGRIP_E2E_URL")
    private val token: String? = System.getenv("TWISTGRIP_E2E_TOKEN")
    private val token2: String? = System.getenv("TWISTGRIP_E2E_TOKEN2")

    private fun server() {
        assumeTrue(url != null && token != null && token2 != null)
        Accounts.base = url!!
    }

    /** The first ready-made rider, as if this phone had made its account. */
    private fun signIn() {
        server()
        Account(freshApp.context).apply { secret = "unused"; userId = "e2e"; displayName = "E2E"; token = this@GroupsFlowTest.token }
    }

    @After fun tidy() = runBlocking {
        GroupRide.finish()
        Live.speed.intValue = 0
        Live.switchTo(Source.None)
    }

    private fun waitFor(tag: String, ms: Long = 15_000) = rule.waitUntil(ms) { rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun without_an_account_it_asks_only_for_a_name() {
        rule.setContent { PitwallTheme { GroupsScreen(onBack = {}, onOpenGroup = {}) } }
        rule.onNodeWithTag("groups-signed-out").assertIsDisplayed()
        rule.onNodeWithTag("account-create").assertIsNotEnabled()
        rule.onNodeWithTag("account-name").performTextInput("Asha")
        rule.onNodeWithTag("account-create").assertIsEnabled()
    }

    @Test fun a_name_makes_the_account_and_the_groups_open() {
        server()
        rule.setContent { PitwallTheme { GroupsScreen(onBack = {}, onOpenGroup = {}) } }
        rule.onNodeWithTag("account-name").performTextInput("Asha")
        rule.onNodeWithTag("account-create").scrollTap()
        waitFor("groups-empty")
        val account = Account(freshApp.context)
        assertNotNull(account.secret)
        assertEquals("Asha", account.displayName)
        assertEquals("Asha", com.arunprakashg.pitwall.data.Settings(freshApp.context).riderName)
        rule.onNodeWithTag("group-new").assertExists()
    }

    @Test fun a_lapsed_session_is_renewed_from_the_secret(): Unit = runBlocking {
        server()
        Accounts.create(freshApp.context, "Ravi")
        val account = Account(freshApp.context)
        account.token = "lapsed"
        Accounts.api(freshApp.context).groups()
        assertNotEquals("lapsed", account.token)
        assertEquals("Ravi", account.displayName)
    }

    @Test fun a_restored_phone_with_only_the_secret_gets_back_in(): Unit = runBlocking {
        server()
        Accounts.create(freshApp.context, "Meera")
        // What Android's backup carries: the secret, not the session.
        freshApp.context.getSharedPreferences(Account.SESSION, android.content.Context.MODE_PRIVATE).edit().clear().commit()
        val group = Accounts.api(freshApp.context).createGroup("After the move", "").getString("id")
        assertEquals("After the move", Accounts.api(freshApp.context).group(group).getString("title"))
    }

    @Test fun deleting_the_account_forgets_the_secret(): Unit = runBlocking {
        server()
        Accounts.create(freshApp.context, "Kiran")
        val secret = Account(freshApp.context).secret!!
        Accounts.delete(freshApp.context)
        assertFalse(Account(freshApp.context).exists)
        assertEquals(401, runCatching { Api(url!!, { null }).deviceSession(secret) }.exceptionOrNull().let { (it as ApiError).status })
    }

    @Test fun a_google_session_from_before_moves_to_a_secret_and_keeps_its_groups(): Unit = runBlocking {
        server()
        val group = Api(url!!, { token2 }).createGroup("Old crew", "").getString("id")
        // The old app kept the session and the name in the account file, with no secret.
        freshApp.context.getSharedPreferences(Account.SESSION, android.content.Context.MODE_PRIVATE).edit()
            .putString("token", token2).putString("user_id", "u2").putString("display_name", "Second").commit()
        Accounts.migrate(freshApp.context)
        val account = Account(freshApp.context)
        assertNotNull(account.secret)
        assertEquals("Second", account.displayName)
        assertEquals("Second", com.arunprakashg.pitwall.data.Settings(freshApp.context).riderName)
        account.token = null
        assertTrue(Accounts.renew(freshApp.context))
        assertEquals("Old crew", Accounts.api(freshApp.context).group(group).getString("title"))
    }

    @Test fun a_new_name_reaches_the_server(): Unit = runBlocking {
        server()
        Accounts.create(freshApp.context, "Kiran")
        com.arunprakashg.pitwall.account.RiderName.set(freshApp.context, "Kiran Raj")
        assertTrue(com.arunprakashg.pitwall.account.RiderName.sync(freshApp.context))
        assertEquals("Kiran Raj", Accounts.api(freshApp.context).me().getString("display_name"))
        assertEquals("Kiran Raj", Account(freshApp.context).displayName)
    }

    @Test fun create_a_group_then_join_it_with_a_link() {
        signIn()
        var opened by mutableStateOf<String?>(null)
        rule.setContent { PitwallTheme { GroupsScreen(onBack = {}, onOpenGroup = { opened = it }) } }
        waitFor("group-new")
        rule.onNodeWithTag("group-new").scrollTap()
        rule.onNodeWithTag("group-title").performTextInput("Coast run")
        rule.onNodeWithTag("group-create").scrollTap()
        rule.waitUntil(15_000) { opened != null }

        val other = Api(url!!, { token2 })
        val link = runBlocking { Api(url, { token }).newLink(opened!!).getString("url") }
        assertTrue(link.contains("/join/#"))
        assertEquals("Coast run", runBlocking { other.previewLink(link.substringAfter('#')) }.getString("title"))
        assertEquals(opened, runBlocking { other.joinLink(link.substringAfter('#')) }.getString("id"))
    }

    @Test fun a_lead_shows_the_invite_as_a_qr_code() {
        signIn()
        val id = runBlocking { Api(url!!, { token }).createGroup("Ghat morning", "").getString("id") }
        rule.setContent { PitwallTheme { GroupDetailScreen(id, onBack = {}, onOpenLive = {}) } }
        waitFor("invite-qr")
        rule.onNodeWithTag("invite-qr").scrollTap()
        waitFor("invite-qr-code")
        rule.onNodeWithContentDescription("QR code to join Ghat morning").assertIsDisplayed()
        // Full brightness while the code is up, then back to the phone's own.
        assertEquals(1f, rule.activity.window.attributes.screenBrightness)
        rule.onNodeWithTag("invite-qr-done").scrollTap()
        rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("invite-qr-sheet")).fetchSemanticsNodes().isEmpty() }
        assertEquals(-1f, rule.activity.window.attributes.screenBrightness)
        rule.onNodeWithTag("invite-qr").assertIsEnabled()
    }

    @Test fun a_lead_reads_out_a_code_and_a_rider_types_it() {
        signIn()
        val id = runBlocking { Api(url!!, { token }).createGroup("Tea stop", "").getString("id") }
        var joining by mutableStateOf(false)
        var opened by mutableStateOf<String?>(null)
        rule.setContent { PitwallTheme { if (joining) GroupsScreen(onBack = {}, onOpenGroup = { opened = it }) else GroupDetailScreen(id, onBack = {}, onOpenLive = {}) } }
        waitFor("invite-code-new")
        rule.onNodeWithTag("invite-code-new").scrollTap()
        waitFor("invite-code")
        val code = rule.onNodeWithTag("invite-code").fetchSemanticsNode().config[SemanticsProperties.Text].single().text
        assertTrue(code, Regex("[2-9B-Z]{3}-[2-9B-Z]{3}").matches(code))
        rule.onNodeWithContentDescription(code.replace("-", "").toList().chunked(3).joinToString { it.joinToString(" ") }).assertExists()
        rule.onNodeWithTag("invite-code-done").scrollTap()
        rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("invite-code-sheet")).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithTag("invite-code-new").assertIsEnabled()

        // On the other rider's phone: a slip first, then the code as they'd type it.
        Account(freshApp.context).apply { userId = "e2e-2"; displayName = "Second"; token = token2 }
        joining = true
        waitFor("join-open")
        rule.onNodeWithTag("join-open").scrollTap()
        rule.onNodeWithTag("join-link").performTextInput(if (code == "222-222") "333333" else "222222")
        rule.onNodeWithTag("join-go").scrollTap()
        waitFor("groups-error")
        rule.onNodeWithTag("groups-error").assertTextEquals("That link or code doesn't work. Check it, or ask for a new one.")
        rule.onNodeWithTag("join-link").performTextReplacement(code.replace("-", "").lowercase())
        rule.onNodeWithTag("join-go").scrollTap()
        rule.waitUntil(15_000) { opened != null }
        assertEquals(id, opened)
    }

    @Test fun report_and_block_go_through() {
        signIn()
        val me = Api(url!!, { token })
        val other = Api(url, { token2 })
        val id = runBlocking {
            val g = me.createGroup("Hill climbers", "Weekends").getString("id")
            other.joinLink(me.newLink(g).getString("token"))
            g
        }
        var left by mutableStateOf(false)
        rule.setContent { PitwallTheme { if (left) GroupsScreen(onBack = {}, onOpenGroup = {}) else GroupDetailScreen(id, onBack = {}, onOpenLive = {}) } }
        waitFor("invite-link")
        assertEquals(0, rule.onAllNodes(hasTestTag("invite-email")).fetchSemanticsNodes().size)

        rule.onNodeWithTag("member-Second", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("member-tap-Second").scrollTap()
        waitFor("member-report")
        rule.onNodeWithTag("member-report").scrollTap()
        rule.onNodeWithTag("report-reason").performTextInput("Testing the report form")
        rule.onNodeWithTag("report-send").scrollTap()
        rule.waitForIdle()
        rule.onNodeWithTag("member-block").scrollTap()
        rule.onNodeWithTag("member-block-yes").scrollTap()
        rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("member-Second")).fetchSemanticsNodes().isEmpty() }
        assertEquals(1, runBlocking { me.blocks() }.getJSONArray("blocked").length())

        // The Groups page lists who is blocked, and undoes it.
        left = true
        waitFor("blocked-Second")
        rule.onNodeWithTag("unblock-Second").scrollTap()
        rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("blocked-Second")).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithTag("blocked-note").assertDoesNotExist()
        assertEquals(0, runBlocking { me.blocks() }.getJSONArray("blocked").length())
        assertTrue(runBlocking { me.group(id) }.getJSONArray("members").toString().contains("Second"))
    }

    @Test fun the_live_screen_shows_a_full_list_stopped_and_a_glance_when_moving() {
        signIn()
        val me = Api(url!!, { token })
        val other = Api(url, { token2 })
        val (group, session) = runBlocking {
            val g = me.createGroup("Live", "").getString("id")
            other.joinLink(me.newLink(g).getString("token"))
            val s = me.startSession(g).getString("id")
            other.joinSession(s)
            GroupRide.begin(freshApp.context, s, g, "Live")
            g to s
        }
        var back by mutableStateOf(false)
        rule.setContent { PitwallTheme { LiveRideScreen(session, onBack = { back = true }) } }
        waitFor("status-E2E", 20_000)
        rule.onNodeWithTag("status-Second", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("live-leave").assertExists()

        // On the move there's no rider list, and with it nobody else's speed.
        Live.switchTo(Source.Demo)
        Live.speed.intValue = 60
        waitFor("live-compact")
        assertEquals(0, rule.onAllNodes(hasTestTag("status-Second"), useUnmergedTree = true).fetchSemanticsNodes().size)

        Live.speed.intValue = 0
        waitFor("live-end")
        rule.onNodeWithTag("live-end").scrollTap()
        rule.onNodeWithTag("live-end-yes").scrollTap()
        rule.waitUntil(15_000) { back }
        assertTrue(runBlocking { me.group(group) }.isNull("live_session"))
    }
}
