package com.arunprakashg.pitwall.flows

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.BuildConfig
import com.arunprakashg.pitwall.account.Account
import com.arunprakashg.pitwall.account.Accounts
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.PitwallTheme
import com.arunprakashg.pitwall.ui.cluster.ClusterScreen
import com.arunprakashg.pitwall.ui.groups.GroupsScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * One name: what first run saves is what groups show and what the cluster gets, cut to its 17 plain letters.
 * The server is a closed port here, so nothing leaves the test.
 */
@RunWith(AndroidJUnit4::class)
class NamesFlowTest {
    @get:Rule(order = 0) val freshApp = FreshApp { Accounts.base = "http://127.0.0.1:9" }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<ComponentActivity>()

    @After fun tidy() { Accounts.base = BuildConfig.API_BASE }

    private val settings get() = Settings(freshApp.context)

    @Test fun the_first_run_name_is_the_group_name() {
        settings.riderName = "Asha Menon"
        rule.setContent { PitwallTheme { GroupsScreen(onBack = {}, onOpenGroup = {}) } }
        rule.onNodeWithTag("account-name").assertTextEquals("Asha Menon")
        rule.onNodeWithTag("account-create").assertIsEnabled()
    }

    @Test fun a_full_name_is_kept_and_the_cluster_gets_its_plain_letters() {
        rule.setContent { PitwallTheme { ClusterScreen(onBack = {}, onOpenInspector = {}) } }
        rule.onNodeWithTag("rider-name").performTextInput("Rāj Menon, Kochi Night Riders")
        rule.waitUntil(5_000) { settings.riderName == "Rāj Menon, Kochi Night Riders" }
        // The cluster takes letters, digits and spaces, up to 17.
        rule.onNodeWithText("RJ MENON KOCHI NI", substring = true).assertExists()
    }

    @Test fun offline_a_rename_is_saved_here_and_waits_for_the_server() {
        Account(freshApp.context).apply { secret = "unused"; userId = "u1"; displayName = "Ravi"; token = "unused" }
        settings.riderName = "Ravi"
        rule.setContent { PitwallTheme { GroupsScreen(onBack = {}, onOpenGroup = {}) } }
        rule.onNodeWithTag("account-rename").performClick()
        rule.onNodeWithTag("account-name").performTextClearance()
        rule.onNodeWithTag("account-name").performTextInput("Ravi K")
        rule.onNodeWithTag("account-rename-save").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("once you're online", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("Ravi K", settings.riderName)
        assertTrue(settings.riderNamePending)
        // The server's copy stays until it takes the new one.
        assertEquals("Ravi", Account(freshApp.context).displayName)
    }

    @Test fun once_the_group_name_wins_over_an_older_rider_name() {
        Account(freshApp.context).apply { secret = "unused"; userId = "u1"; displayName = "Asha"; token = "unused" }
        settings.riderName = "Arun"
        com.arunprakashg.pitwall.account.RiderName.mergeOnce(freshApp.context)
        assertEquals("Asha", settings.riderName)
        assertTrue(settings.namesMerged)
        // Only once: a later change of the rider name stands.
        settings.riderName = "Asha K"
        com.arunprakashg.pitwall.account.RiderName.mergeOnce(freshApp.context)
        assertEquals("Asha K", settings.riderName)
    }
}

/** An update from 0.16, where the rider name and the group name were set apart: the app opens on the group name. */
@RunWith(AndroidJUnit4::class)
class NamesMergeFlowTest {
    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { context ->
        Accounts.base = "http://127.0.0.1:9"
        Account(context).apply { secret = "unused"; userId = "u1"; displayName = "Asha"; token = "unused" }
        Settings(context).riderName = "Arun"
    }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<com.arunprakashg.pitwall.ui.MainActivity>()

    @After fun tidy() { Accounts.base = BuildConfig.API_BASE }

    // The Garage has no greeting since #54, so the name is checked where it is kept.
    @Test fun the_rider_name_becomes_their_group_name() {
        rule.waitUntil(10_000) { Settings(freshApp.context).riderName == "Asha" }
        rule.onNodeWithTag("garage").assertExists()
    }
}
