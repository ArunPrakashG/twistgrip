package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.cluster.Calls
import com.arunprakashg.pitwall.cluster.MusicButtons
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.protocol.Handlebar
import com.arunprakashg.pitwall.protocol.MusicButton
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** A rider whose bike buttons do nothing finds out whether the press reached the phone, and what stopped it. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ButtonCheckFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private fun says(text: String) {
        rule.waitForIdle()
        rule.onNodeWithTag("button-check").performScrollTo().assertTextContains(text, substring = true)
    }

    @Test fun theLastButtonAndWhatStoppedItShow() {
        val app = freshApp.context
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-calls-music").scrollTap()
        rule.onNodeWithText("Music: press twice").performScrollTo().assertIsDisplayed()
        rule.assertTextFits("button-guide", atLeast = 5)
        says("No button heard yet")

        rule.runOnUiThread { MusicButtons.onPress(app, MusicButton.NEXT) }
        says("Music: next")
        says("Passed on to your phone.")

        // The handlebar can't answer until its switch is on, and the check names that switch.
        rule.runOnUiThread { Calls.onHandlebar(app, Handlebar.NONE); Calls.onHandlebar(app, Handlebar.ANSWER) }
        says("Answer the call")
        says("Answer from the handlebar is off.")
        rule.runOnUiThread { Settings(app).clusterVoice = true; Calls.onHandlebar(app, Handlebar.VOICE_ASSIST) }
        says("Voice")
        says("Passed on to your phone.")
        rule.assertTextFits("button-check", atLeast = 2)
    }
}
