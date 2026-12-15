package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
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
        val at = System.currentTimeMillis() - 2 * 3_600_000L
        LastKnown.offer(odo = 12_345, fuel = 62, range = 140, battery = 12, service = 0, now = at)
        rule.waitForIdle()

        // The tank, the range and the chips keep the last reading, and say it was read at key-off.
        rule.onNodeWithText("1,234", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("62%", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("140", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Last read at key-off, ${twelveHour("h:mm a", at)}", useUnmergedTree = true).assertExists()
        rule.onNode(hasContentDescription("last read at key-off", substring = true)).assertExists()

        // It survives a restart: what is written is what comes back.
        LastKnown.flush()
        val prefs = freshApp.context.getSharedPreferences("last_known", android.content.Context.MODE_PRIVATE)
        assertEquals(12_345, prefs.getInt("odo", -1))
    }
}
