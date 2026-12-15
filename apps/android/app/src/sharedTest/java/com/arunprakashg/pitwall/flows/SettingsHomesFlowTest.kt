package com.arunprakashg.pitwall.flows

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings links to the one home of each switch, and its list fits a narrow phone with large text. */
@RunWith(AndroidJUnit4::class)
class SettingsHomesFlowTest {
    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val settings get() = Settings(freshApp.context)

    @Test fun diagnosticsAndLiveDataAreOneRow() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-live-data").assertDoesNotExist()
        rule.onNodeWithTag("open-diagnostics").scrollTap()
        rule.onNodeWithTag("diagnostics").assertExists()
        // Debug builds, as these tests run, open the raw readout from Diagnostics.
        rule.onNodeWithTag("open-live-data").scrollTap()
        rule.onNodeWithTag("live-data").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithTag("diagnostics").assertExists()
    }

    /** At 360 dp and 1.3× text, no line in Settings is cut off, runs past the screen, or breaks inside a word. */
    @Test @Config(qualifiers = "w360dp-h3000dp-xhdpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun settingsFitANarrowPhoneWithLargeText() {
        settings.bikeAddress = "02:00:00:31:00:01"   // made up, like every MAC in the tests
        settings.bikeName = "RTR 310"
        runBlocking { Bikes.ensure(freshApp.context) }
        RuntimeEnvironment.setFontScale(1.3f)
        rule.activityRule.scenario.recreate()
        rule.tab("Settings").performClick()
        // Every section, the connection one included now a bike is paired.
        rule.onNodeWithTag("fast-connect").performScrollTo()

        val screen = rule.onNodeWithTag("settings").fetchSemanticsNode().boundsInRoot
        val texts = rule.onAllNodes(
            hasAnyAncestor(hasTestTag("settings")).and(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)),
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        assertTrue("found the rows' text", texts.size > 20)
        for (node in texts) {
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val layout = layouts.single()
            val text = layout.layoutInput.text.text
            // hasVisualOverflow also flags text narrower than its paragraph, so check what would really be hidden.
            val cut = layout.didOverflowHeight || layout.multiParagraph.didExceedMaxLines ||
                (0 until layout.lineCount).any { layout.getLineRight(it) > layout.size.width + 1f }
            assertFalse("\"$text\" is cut off", cut)
            val b = node.boundsInRoot
            assertTrue("\"$text\" at $b runs past the screen $screen", b.left >= screen.left - 1f && b.right <= screen.right + 1f)
            for (line in 0 until layout.lineCount - 1) {
                val end = layout.getLineEnd(line)
                if (end in 1 until text.length) {
                    assertFalse("\"$text\" breaks inside a word", text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit())
                }
            }
        }
    }
}
