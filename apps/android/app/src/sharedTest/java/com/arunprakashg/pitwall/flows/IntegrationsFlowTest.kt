package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Integrations: one row in Settings, a dot on every row inside, and amber only for something on that can't work yet. */
@RunWith(AndroidJUnit4::class)
class IntegrationsFlowTest {
    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun state(s: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, s)

    private fun openIntegrations() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-integrations").scrollTap()
        rule.onNodeWithTag("integrations-page").assertExists()
    }

    private fun back() {
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForIdle()
    }

    @Test fun every_integration_is_in_one_place_with_where_it_stands() {
        openIntegrations()
        for (tag in listOf("open-cluster", "open-groups", "integration-calls-music", "integration-experimental", "integration-watch", "open-automations")) {
            rule.onNodeWithTag(tag).performScrollTo().assertExists()
        }
        // Nothing switched on yet: grey, and the words say so too.
        rule.onNodeWithTag("open-automations").assert(state("Off")).assert(hasText("OFF"))
        rule.onNodeWithTag("integration-calls-music").assert(state("Off")).assert(hasText("OFF"))
        rule.onNodeWithTag("integration-experimental").assert(state("Off")).assert(hasText("OFF"))
        rule.onNodeWithTag("open-groups").assert(hasText("SET UP"))
        // No Play services here, so no watch: said plainly once the one look comes back.
        rule.waitUntil(5_000) {
            rule.onAllNodes(hasText("NOT LINKED")).fetchSemanticsNodes().isNotEmpty()
        }

        // Turning automations on from its own page shows here on the way back.
        rule.onNodeWithTag("open-automations").scrollTap()
        rule.onNodeWithTag("automation-events").scrollTap()
        assertTrue(Settings(context).automationEvents)
        back()
        rule.onNodeWithTag("open-automations").assert(state("On")).assert(hasText("ON"))
    }

    @Test fun something_on_that_cannot_work_yet_needs_you_here_and_in_settings() {
        // Now playing on, but notification access never given.
        Settings(context).labsMusic = true
        openIntegrations()
        // Now playing and directions share one row, as they share one page. Calls and music isn't blamed for them.
        rule.onNodeWithTag("integration-experimental").assert(state("Needs you")).assert(hasText("ALLOW"))
        rule.onNodeWithTag("integration-experimental").assert(hasText("Needs notification access"))
        rule.onNodeWithTag("integration-calls-music").assert(state("Off"))
        for (gone in listOf("open-headset", "open-now-playing", "open-nav-arrows")) rule.onNodeWithTag(gone).assertDoesNotExist()

        back()
        rule.onNodeWithTag("open-integrations").assert(state("Needs you")).assert(hasText("1 NEEDS YOU"))

        // The row opens the page where access is given.
        rule.onNodeWithTag("open-integrations").scrollTap()
        rule.onNodeWithTag("integration-experimental").scrollTap()
        rule.onNodeWithTag("experimental").assertExists()
        rule.onNodeWithTag("labs-music").performScrollTo().assertExists()
    }
}
