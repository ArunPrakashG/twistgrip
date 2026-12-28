package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.cameras.ActionCamera
import com.arunprakashg.pitwall.cameras.CameraKind
import com.arunprakashg.pitwall.cameras.CameraSettings
import com.arunprakashg.pitwall.cameras.CameraState
import com.arunprakashg.pitwall.cameras.CameraStatus
import com.arunprakashg.pitwall.cameras.DjiProtocol
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Action camera under Integrations: pair a DJI or a GoPro, choose what it does on a ride, forget it. */
@RunWith(AndroidJUnit4::class)
class ActionCameraFlowTest {
    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun state(s: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, s)

    @After fun letGo() = ActionCamera.disconnect()

    private fun openCamera() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-integrations").scrollTap()
        rule.onNodeWithTag("open-camera").scrollTap()
        rule.onNodeWithTag("action-camera").assertExists()
    }

    @Test fun with_no_camera_the_page_offers_both_makes() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-integrations").scrollTap()
        rule.onNodeWithTag("open-camera").assert(state("Off")).assert(hasText("OFF"))
        rule.onNodeWithTag("open-camera").scrollTap()
        rule.onNodeWithTag("camera-pair-dji").assertExists()
        rule.onNodeWithTag("camera-pair-gopro").assertExists()
        rule.onNodeWithTag("camera-status").assertDoesNotExist()
    }

    @Test fun a_paired_camera_shows_its_switches_and_can_be_forgotten() {
        CameraSettings(context).apply {
            address = "02:00:00:C4:4E:01"; kind = CameraKind.DJI; name = "Osmo Action 4"
        }
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-integrations").scrollTap()
        rule.onNodeWithTag("open-camera").assert(state("On")).assert(hasText("Osmo Action 4 · records with your rides"))
        rule.onNodeWithTag("open-camera").scrollTap()

        // No camera answers here, so the card says it isn't there rather than showing numbers.
        rule.onNodeWithTag("camera-status").assert(hasAnyDescendant(hasText("Osmo Action 4")))
        rule.onNodeWithTag("camera-pair-dji").assertDoesNotExist()

        rule.onNodeWithTag("camera-start-with-ride").scrollTap()
        assertFalse(CameraSettings(context).startWithRide)
        rule.onNodeWithTag("camera-stop-with-ride").scrollTap()
        assertFalse(CameraSettings(context).stopWithRide)

        // Both off: Integrations says so on the way back.
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("open-camera").assert(state("Off"))

        rule.onNodeWithTag("open-camera").scrollTap()
        rule.onNodeWithTag("camera-forget").scrollTap()
        rule.waitForIdle()
        // One tap only asks; the camera stays until Forget is confirmed.
        assertNotNull(CameraSettings(context).address)
        rule.onNodeWithTag("camera-forget-confirm").performClick()
        rule.waitForIdle()
        assertNull(CameraSettings(context).address)
        rule.onNodeWithTag("camera-pair-dji").assertExists()
    }

    @Test fun leaving_the_camera_page_keeps_the_camera_and_the_garage_shows_it() {
        CameraSettings(context).apply {
            address = "02:00:00:C4:4E:01"; kind = CameraKind.DJI; name = "Osmo Action 4"
        }
        openCamera()
        rule.waitForIdle()
        assertTrue(ActionCamera.state.value is CameraState.Connecting)

        // Back out of the page: the link stays, where it used to drop.
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForIdle()
        assertTrue(ActionCamera.state.value is CameraState.Connecting)

        rule.onNodeWithContentDescription("Back").performClick()   // Integrations, then Settings
        rule.waitForIdle()
        rule.tab("Garage").performClick()
        rule.onNodeWithTag("garage-camera-row").assert(hasText("Osmo Action 4")).assert(hasText("Connecting"))
    }

    @Test fun a_connected_camera_shows_on_the_garage_and_in_the_cockpit() {
        CameraSettings(context).apply {
            address = "02:00:00:C4:4E:01"; kind = CameraKind.DJI; name = "Osmo Action 4"
        }
        rule.onNodeWithTag("garage-camera").assertDoesNotExist()   // nothing connected, nothing shown
        ActionCamera.showForTest(CameraState.Ready(CameraStatus(batteryPct = 82, freeMb = 40_000, freeMinutes = 100, model = "Osmo Action 4")))
        rule.waitForIdle()
        rule.onNodeWithTag("garage-camera-row").assert(state("On"))
            .assert(hasText("Connected · 82% battery · 1 h 40 left"))

        rule.tab("Cockpit").performClick()
        rule.onNodeWithTag("cockpit-camera").assert(state("Camera connected"))

        ActionCamera.showForTest(CameraState.Ready(CameraStatus(recording = true, batteryPct = 80, freeMinutes = 99, model = "Osmo Action 4")))
        rule.waitForIdle()
        rule.onNodeWithTag("cockpit-camera").assert(state("Camera recording"))
    }

    /** On a narrow phone with large text the frame rate gives way: the clock stays whole and both buttons keep their riding size. */
    @Test @Config(qualifiers = "w360dp-h800dp-xhdpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun the_cockpit_bar_keeps_its_buttons_on_a_narrow_phone_with_large_text() {
        RuntimeEnvironment.setFontScale(1.5f)
        rule.activityRule.scenario.recreate()
        rule.tab("Cockpit").performClick()
        rule.waitForIdle()
        for (button in listOf("Sunlight colours", "Focus layout")) {
            rule.onNodeWithContentDescription(button).assertWidthIsEqualTo(56.dp).assertHeightIsEqualTo(56.dp)
        }
        rule.assertTextFits("cockpit-bar", atLeast = 0)
    }

    /** DJI's own sample frame from its remote protocol docs: a reply to 0x1D04 with seq 5. */
    @Test fun dji_frames_match_the_published_sample() {
        val sample = "AA1B000100000000050057EE1D04000033FF0A01473936F4FAE1D0".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertEquals(0xEE57, DjiProtocol.crc16(sample, 0, 10))
        assertEquals(0xD0E1FAF4L, DjiProtocol.crc32(sample, 0, sample.size - 4))
        val f = DjiProtocol.parse(sample)
        assertNotNull(f); f!!
        assertEquals(0x1D04, f.cmd); assertEquals(5, f.seq)
        assertArrayEquals(sample, DjiProtocol.frame(f.cmd, f.type, f.seq, f.payload))
        // A flipped bit anywhere is refused.
        assertNull(DjiProtocol.parse(sample.copyOf().also { it[16] = (it[16].toInt() xor 1).toByte() }))
    }
}
