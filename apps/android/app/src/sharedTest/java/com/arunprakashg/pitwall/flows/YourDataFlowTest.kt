package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Settings with no sign-in anywhere: groups are always offered (inside Integrations), and the data note says where rides live. */
@RunWith(AndroidJUnit4::class)
class YourDataFlowTest {
    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun settings_offer_groups_and_say_rides_stay_on_the_phone() {
        rule.tab("Settings").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("open-integrations").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("open-your-data").performScrollTo().performClick()
        rule.onNodeWithText("Everything stays on this phone and in your phone's own backup. No account, no ads.").performScrollTo().assertIsDisplayed()
        assertEquals(0, rule.onAllNodes(androidx.compose.ui.test.hasText("Sign in", substring = true)).fetchSemanticsNodes().size)
    }
}
