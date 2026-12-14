package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** With the bike off, the garage still shows what it said the last time, and says when that was. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class LastKnownFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun garageShowsTheLastReadingWhileTheBikeIsOff() {
        rule.tab("Garage").performClick()

        // The bike was connected two hours ago.
        LastKnown.offer(odo = 12_345, fuel = 62, range = 140, battery = 12, service = 0, now = System.currentTimeMillis() - 2 * 3_600_000L)
        rule.waitForIdle()

        rule.onNodeWithText("1,234.5", useUnmergedTree = true).assertIsDisplayed()
        rule.onNode(hasText("LAST READ 2 H AGO", substring = true), useUnmergedTree = true).assertExists()
        rule.onNodeWithText("62% · 140 km", substring = true, useUnmergedTree = true).assertExists()

        // It survives a restart: what is written is what comes back.
        LastKnown.flush()
        val prefs = freshApp.context.getSharedPreferences("last_known", android.content.Context.MODE_PRIVATE)
        assertEquals(12_345, prefs.getInt("odo", -1))
    }
}
