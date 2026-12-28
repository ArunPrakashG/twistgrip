package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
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

    @Test @Config(qualifiers = "w360dp-h3000dp-xhdpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun settingsFitANarrowPhoneWithLargeText() = settingsFitAt(1.3f)

    @Test @Config(qualifiers = "w360dp-h4000dp-xhdpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun settingsFitANarrowPhoneWithVeryLargeText() = settingsFitAt(1.5f)

    @Test @Config(qualifiers = "w360dp-h4000dp-xhdpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theClusterPageFitsANarrowPhoneWithVeryLargeText() {
        RuntimeEnvironment.setFontScale(1.5f)
        rule.activityRule.scenario.recreate()
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-integrations").scrollTap()
        rule.onNodeWithTag("open-cluster").scrollTap()
        rule.onNodeWithTag("open-inspector").performScrollTo()
        rule.assertTextFits("cluster", atLeast = 20)
    }

    @Test @Config(qualifiers = "w360dp-h4000dp-xhdpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theThemePageFitsANarrowPhoneWithVeryLargeText() {
        RuntimeEnvironment.setFontScale(1.5f)
        rule.activityRule.scenario.recreate()
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-personalize").scrollTap()
        rule.onNodeWithTag("theme-Sunlight").performScrollTo()
        rule.assertTextFits("personalize", atLeast = 10)
    }

    /** At 360 dp, no line in Settings is cut off, runs past the screen, or breaks inside a word. */
    private fun settingsFitAt(scale: Float) {
        settings.bikeAddress = "02:00:00:31:00:01"   // made up, like every MAC in the tests
        settings.bikeName = "RTR 310"
        runBlocking { Bikes.ensure(freshApp.context) }
        RuntimeEnvironment.setFontScale(scale)
        rule.activityRule.scenario.recreate()
        rule.tab("Settings").performClick()
        // Every section, the connection one included now a bike is paired.
        rule.onNodeWithTag("fast-connect").performScrollTo()

        rule.assertTextFits("settings", atLeast = 20)
    }
}
