package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.bike3d.BikeGl
import com.arunprakashg.pitwall.bike3d.BikeLook
import com.arunprakashg.pitwall.bike3d.BikeLooks
import com.arunprakashg.pitwall.bike3d.BikePart
import com.arunprakashg.pitwall.bike3d.Decal
import com.arunprakashg.pitwall.bike3d.PAINTS
import com.arunprakashg.pitwall.bike3d.Stripe
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/** A rider paints their bike from the Garage, keeps it, and leaves without keeping a second try. */
@RunWith(AndroidJUnit4::class)
class BikeLookFlowTest {
    private val app = FreshApp()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(grantAppPermissions()).around(app).around(compose)

    private fun tap(tag: String) = compose.onNodeWithTag(tag).tap().also { compose.waitForIdle() }
    private fun reach(tag: String) = compose.onNodeWithTag(tag).performScrollTo().tap().also { compose.waitForIdle() }
    private fun tab(name: String) = compose.onNode(hasText(name).and(androidx.compose.ui.test.hasAnyAncestor(hasTestTag("look-tabs")))).tap().also { compose.waitForIdle() }
    private fun rgb(name: String) = PAINTS.single { it.name == name }.rgb

    @Test fun paintsTheBikeAndKeepsIt() {
        BikeGl.forced = true
        compose.awaitNode(hasTestTag("garage-look")).tap()
        compose.awaitNode(hasTestTag("bike-look"))
        compose.onNodeWithTag("look-undo").assertIsNotEnabled()

        reach("look-ready-Chilli")
        tab("Paint")
        reach("look-part-Frame")
        reach("look-paint-Volt")
        reach("look-paint-Pearl")
        tap("look-undo")   // Volt again
        tab("Stripes")
        reach("look-stripe-Twin")
        tab("Decals")
        reach("look-decal-Number")
        compose.onNodeWithTag("look-number").performScrollTo().performTextReplacement("4x6078")
        // Nothing reaches the Garage before Save.
        assertEquals(BikeLook.DEFAULT, BikeLooks.active(app.context))
        tap("look-save")
        compose.awaitNode(hasTestTag("garage-look"))

        val kept = BikeLooks.active(app.context)
        assertEquals(rgb("Volt"), kept.of(BikePart.Frame))
        assertEquals(rgb("Chilli"), kept.of(BikePart.Tank))
        assertEquals(Stripe.Twin, kept.stripe)
        assertEquals(Decal.Number, kept.decal)
        assertEquals("460", kept.number)
        assertNull("a changed look has no ready-made name", kept.name)
        assertFalse("a decal needs a painted tank", kept.glass)

        tap("garage-look")
        reach("look-ready-Monsoon")
        compose.onNodeWithTag("look-undo").assertIsEnabled()
        tap("look-back")
        compose.awaitNode(hasTestTag("garage-look"))
        assertEquals(kept, BikeLooks.active(app.context))
    }

    @Test fun aPhoneThatCannotDrawItKeepsTheDrawing() {
        BikeGl.forced = false
        compose.awaitNode(hasTestTag("garage-tank"))
        compose.onAllNodesWithTag("garage-bike-3d").assertCountEquals(0)
        compose.onAllNodesWithTag("garage-look").assertCountEquals(0)
    }
}
