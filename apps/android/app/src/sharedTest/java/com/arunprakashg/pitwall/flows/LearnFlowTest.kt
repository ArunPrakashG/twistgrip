package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.cluster.FrameTap
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.BikeState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Learn
import com.arunprakashg.pitwall.protocol.Learn.Outcome
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Teach Pitwall your bike: the rider presses, Pitwall listens, and the answers are kept per model. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class LearnFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val settings get() = Settings(freshApp.context)

    private fun waitForTag(tag: String) =
        rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    /** A plain 5A 11 frame with [b3] and [b12] set, as the bike would send it. */
    private fun status(b3: Int = 0, b12: Int = 0, b17: Int = 0) = ByteArray(20).also {
        it[0] = 0x5A; it[1] = 0x11; it[3] = b3.toByte(); it[12] = b12.toByte(); it[17] = b17.toByte(); it[19] = 0xFF.toByte()
    }

    private fun bike(f: ByteArray) = FrameTap.add(false, f, Source.Bike)

    private fun open() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-your-bike").scrollTap()
        rule.onNodeWithTag("open-learn").scrollTap()
    }

    @Test fun pressAndReleaseIsSeenAndMovesOn() {
        settings.modelId = "rr310"
        open()
        rule.onNodeWithTag("learn-intro").assertExists()
        rule.onNodeWithText("Teach Twistgrip your RR 310").assertExists()
        rule.onNodeWithTag("learn-start").tap()

        waitForTag("learn-step-brake-front")
        bike(status(b3 = 0x00))
        bike(status(b3 = 0x02))
        waitForTag("learn-value")
        rule.onNodeWithText("SEEN · 02").assertExists()
        bike(status(b3 = 0x00))

        // Seen both ways: the next control is asked for.
        waitForTag("learn-step-brake-rear")
        assertEquals(Outcome.SEEN, settings.learn("rr310")["brake-front"])
        assertNull(settings.learn("rr310")["brake-rear"])
    }

    /** The Ronin has its indicators in another place, and the check listens there. */
    @Test fun theRoninsIndicatorsAreHeardWhereItSendsThem() {
        settings.modelId = "ronin"
        open()
        rule.onNodeWithTag("learn-start").tap()
        waitForTag("learn-step-brake-front")
        rule.onNodeWithTag("learn-close").tap()
        waitForTag("learn-list")
        rule.onNodeWithTag("learn-row-indicator-left").scrollTap()
        waitForTag("learn-step-indicator-left")
        rule.onNodeWithText("5A 11 · BYTE 13").assertExists()
        fun lights(b13: Int) = bike(status().also { it[13] = b13.toByte() })
        lights(0x00)
        lights(0x06)   // hazard isn't left
        lights(0x02)
        waitForTag("learn-value")
        rule.onNodeWithText("SEEN · 02").assertExists()
        lights(0x00)
        waitForTag("learn-step-indicator-right")
        assertEquals(Outcome.SEEN, settings.learn("ronin")["indicator-left"])
    }

    @Test fun silenceOffersNothingHappensAndKeepsTheAnswer() {
        open()
        rule.onNodeWithTag("learn-start").tap()
        waitForTag("learn-step-brake-front")
        waitForTag("learn-nosignal")
        rule.onNodeWithText("NOTHING SEEN IN 8 S").assertExists()
        rule.onNodeWithTag("learn-nosignal").tap()
        waitForTag("learn-step-brake-rear")
        assertEquals(Outcome.NONE, settings.learn()["brake-front"])
    }

    @Test fun skipAndComeBackFromTheChecklist() {
        open()
        rule.onNodeWithTag("learn-start").tap()
        waitForTag("learn-step-brake-front")
        rule.onNodeWithTag("learn-skip").tap()
        waitForTag("learn-step-brake-rear")
        rule.onNodeWithTag("learn-close").tap()
        waitForTag("learn-list")
        rule.onNodeWithText("0 of 13 checked").assertExists()
        rule.onNodeWithTag("learn-row-hazard").scrollTap()
        waitForTag("learn-step-hazard")
    }

    @Test fun comparingWithTheClusterEndsInAResult() {
        // The nine controls are done already; what's left is three comparisons and the silent ones.
        var done = Learn.Results()
        Learn.steps.filter { it.group == Learn.Group.CONTROLS }.forEach { done = done.with(it.id, Outcome.SEEN) }
        settings.setLearn(done)
        BikeRepository.stateFlow.value = BikeState(odoKm = 1234.5, fuelPct = 60, engineTempC = 80)

        open()
        waitForTag("learn-list")
        rule.onNodeWithText("9 of 13 checked").assertExists()
        rule.onNodeWithTag("learn-continue").tap()

        waitForTag("learn-step-odometer")
        rule.onNodeWithText("TWISTGRIP SHOWS").assertExists()
        rule.onNodeWithTag("learn-compare-value").assertExists()
        rule.onNodeWithTag("learn-same").tap()
        waitForTag("learn-step-fuel")
        rule.onNodeWithTag("learn-same").tap()
        waitForTag("learn-step-temperature")
        rule.onNodeWithTag("learn-different").tap()
        waitForTag("learn-step-silent")
        rule.onNodeWithTag("learn-nosignal").tap()

        waitForTag("learn-result")
        rule.onNodeWithText("Your RTR 310 is checked").assertExists()
        rule.onNodeWithTag("learn-finding-temperature").assertExists()
        rule.onNodeWithTag("learn-finding-silent").assertExists()
        val saved = settings.learn()
        assertTrue(saved.complete)
        assertEquals(1, saved.different)
        assertEquals(1, saved.none)

        // The report carries answers and frame bytes, nothing that names the rider or the bike.
        val report = saved.report(settings.model)
        assertTrue(report, "Engine temperature: different from the cluster" in report)
        assertTrue(report, "Front brake lever: seen (5A 11 byte 3)" in report)

        rule.onNodeWithTag("learn-done").tap()
        rule.onNodeWithTag("your-bike").assertExists()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("${saved.done} of ${saved.total} controls learned").fetchSemanticsNodes().isNotEmpty() }
    }
}
