package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.test.hasTestTag
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.MainActivity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import org.junit.Assert.assertEquals
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.onNodeWithContentDescription
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Picking a bike model: what changes in Settings, the Garage and the Cluster screen. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ModelsFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val settings get() = Settings(freshApp.context)

    @Test fun rr310CanBeAddedAndHoldsBackTheClusterExtras() {
        assertEquals("rtr310", settings.modelId)
        // Adding a bike picks its model; the pairing itself is the system's, so the bike is added directly here.
        kotlinx.coroutines.runBlocking { com.arunprakashg.pitwall.data.Bikes.add(freshApp.context, "AA:BB:CC:00:0C:3D", "RR310_0C3D", "My RR 310", "rr310") }
        assertEquals("rr310", settings.modelId)
        rule.activityRule.scenario.recreate()
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-your-bike").scrollTap()
        rule.awaitNode(hasTestTag("bike-name")).assertTextEquals("My RR 310")

        // Garage says it isn't tested and offers the check; the cluster extras are off.
        rule.onNodeWithContentDescription("Back").performClick()
        rule.tab("Garage").performClick()
        rule.onNodeWithTag("garage-model-chip").performScrollTo().assertExists()
        rule.onNodeWithTag("garage-learn").performScrollTo().assertExists()
        rule.onNodeWithTag("garage-cluster-off").scrollTap()
        rule.onNodeWithTag("cluster-held-back").assertExists()
        rule.onNodeWithText("Extras are held back for the RR 310").assertExists()
    }

    /** On a narrow screen with large text, every model row keeps its chip and codes inside the row. */
    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun modelRowsStayInsideTheirCardsOnNarrowLargeTextScreens() {
        // Add a bike is for a second bike: with none paired, the row opens the connect screen instead.
        kotlinx.coroutines.runBlocking { com.arunprakashg.pitwall.data.Bikes.add(freshApp.context, "02:00:00:31:00:01", "RTR310_0001", "My RTR 310", "rtr310") }
        settings.bikeAddress = "02:00:00:31:00:01"
        RuntimeEnvironment.setFontScale(1.3f)
        rule.activityRule.scenario.recreate()
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-your-bike").scrollTap()
        rule.onNodeWithTag("add-bike").scrollTap()
        Models.all.forEach { m ->
            val row = rule.onNodeWithTag("model-${m.id}", useUnmergedTree = true).performScrollTo().fetchSemanticsNode().boundsInRoot
            rule.onAllNodes(hasAnyAncestor(hasTestTag("model-${m.id}")), useUnmergedTree = true).fetchSemanticsNodes().forEach { n ->
                val b = n.boundsInRoot
                assertTrue("${m.id}: content ${b} spills out of its row $row", b.left >= row.left - 1f && b.right <= row.right + 1f)
            }
            // The status is one short word, so it fits beside the name even at large text on a narrow screen.
            rule.onNode(hasText(m.support.chip, ignoreCase = true).and(hasAnyAncestor(hasTestTag("model-${m.id}"))), useUnmergedTree = true).assertExists()
        }
    }

    @Test fun rtr310KeepsEverythingOn() {
        rule.tab("Garage").performClick()
        rule.onNodeWithTag("garage").assertExists()
        rule.onNodeWithTag("garage-learn").assertDoesNotExist()
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-integrations").scrollTap()
        rule.onNodeWithTag("open-cluster").scrollTap()
        rule.onNodeWithTag("cluster-held-back").assertDoesNotExist()
    }
    /** The official app's per-model branches: tyre pressure in kPa and a standard ride-mode map off the RTR 310. */
    @Test fun decodersFollowTheModelsOwnBranches() {
        val frame = ByteArray(Frame.SIZE)
        val sensor = byteArrayOf(1, 2, 3, 4, 5, 6)
        fun tyrePsi(model: com.arunprakashg.pitwall.protocol.ModelProfile): Int {
            val t = Telemetry()
            // 220 on the wire: 22.0 psi to the RTR 310, 220 kPa (about 32 psi) to the others.
            FrameBuilder.tpms(frame, sensor, rear = false, psi = 22, tempC = 30, battDeciV = 30)
            assertTrue(FrameDecoder.decode(frame, t, 0L, model))
            return t.values[com.arunprakashg.pitwall.protocol.Field.TPMS_FRONT_PSI]
        }
        fun mode(model: com.arunprakashg.pitwall.protocol.ModelProfile, raw: Int): Int {
            val t = Telemetry()
            FrameBuilder.status(frame, gear = 2, engineTempC = 80, batteryV = 12, rideMode = raw)
            assertTrue(FrameDecoder.decode(frame, t, 0L, model))
            return t.values[com.arunprakashg.pitwall.protocol.Field.RIDE_MODE]
        }
        assertEquals(22, tyrePsi(Models.RTR_310))
        assertEquals(22, tyrePsi(Models.RR_310))
        assertEquals(32, tyrePsi(Models.RTR_160_180))
        assertEquals(32, tyrePsi(Models.APACHE_NEWER))

        // A wheel counts as having a sensor when it sends an id or a pressure, and not when both are empty.
        fun paired(id: ByteArray, psi: Int): Int {
            val t = Telemetry()
            FrameBuilder.tpms(frame, id, rear = true, psi = psi, tempC = 30, battDeciV = 30)
            assertTrue(FrameDecoder.decode(frame, t, 0L, Models.RTR_310))
            if (psi > 0) assertEquals(psi, t.values[com.arunprakashg.pitwall.protocol.Field.TPMS_REAR_PSI])
            return t.values[com.arunprakashg.pitwall.protocol.Field.TPMS_REAR_PAIRED]
        }
        assertEquals(1, paired(ByteArray(6), 33))
        assertEquals(1, paired(sensor, 0))
        assertEquals(0, paired(ByteArray(6), 0))

        assertEquals(4, mode(Models.RTR_310, 10))
        assertEquals(0, mode(Models.RTR_310, 7))
        assertEquals(3, mode(Models.RTR_160_180, 10))
        assertEquals(3, mode(Models.APACHE_NEWER, 12))
        assertEquals(2, mode(Models.APACHE_NEWER, 2))
        assertEquals(5, Models.APACHE_NEWER.gears)
        assertEquals(6, Models.APACHE_N597.gears)
        assertEquals(6, Models.RTR_310.gears)
    }

    /** The Ronin's own places for the indicators, battery and engine temperature; what it doesn't send stays unknown. */
    @Test fun theRoninIsReadItsOwnWay() {
        val f = com.arunprakashg.pitwall.protocol.Field
        fun frame(id: Int, vararg at: Pair<Int, Int>) = ByteArray(Frame.SIZE).also { b ->
            b[0] = 0x5A; b[1] = id.toByte(); b[19] = 0xFF.toByte()
            at.forEach { (i, v) -> b[i] = v.toByte() }
            b[18] = (0xFF - (0 until 18).sumOf { b[it].toInt() and 0xFF }).toByte()
        }
        val t = Telemetry()
        fun read(b: ByteArray) = FrameDecoder.decode(b, t, 0L, Models.RONIN)
        assertTrue(read(frame(0x10, 2 to 42, 6 to 60, 10 to 50, 16 to 0x0F, 17 to 0xA0)))
        assertEquals(listOf(42, 60, 25, 4000), listOf(t[f.SPEED_KMH], t[f.FUEL_PCT], t[f.THROTTLE_PCT], t[f.RPM]))
        assertTrue(read(frame(0x11, 2 to 0x10, 3 to 0x42, 5 to 0x13, 6 to 1, 13 to 0x02, 17 to 0x83)))
        assertEquals(listOf(3, 1, 1, com.arunprakashg.pitwall.protocol.Indicator.LEFT, 3), listOf(t[f.GEAR], t[f.BRAKE], t[f.SIDE_STAND_DOWN], t[f.INDICATOR], t[f.RIDE_MODE]))
        // Its status frame has no battery or temperature, and its kill switch and sensor faults aren't settled.
        listOf(f.BATTERY_V, f.ENGINE_TEMP_RAW, f.KILL_SWITCH_OFF, f.SENSOR_FAULTS).forEach { assertEquals(Telemetry.UNKNOWN, t[it]) }
        assertTrue(read(frame(0x11, 13 to 0x06)))
        assertEquals(com.arunprakashg.pitwall.protocol.Indicator.HAZARD, t[f.INDICATOR])
        assertTrue(read(frame(0x18, 8 to 128, 11 to 138)))
        assertEquals(14, t[f.BATTERY_V])
        assertEquals(88, t.engineTempC)
        // Only the Ronin's 5A 18 is read.
        assertTrue(!FrameDecoder.decode(frame(0x18, 8 to 128, 11 to 138), Telemetry(), 0L, Models.RTR_310))
    }

    /**
     * The 5B 4A keep-alive is 20 bytes on every model, ending in FF with no checksum, and idle it is identical
     * on every bike; only the call state moves (byte 15, absent, or byte 18). Layouts read from the official app's sendApacheMobileData.
     */
    @Test fun keepAliveFollowsTheModelsOwnLayout() {
        fun status(model: com.arunprakashg.pitwall.protocol.ModelProfile, call: Int) = ByteArray(Frame.SIZE).also {
            Frame.writePhoneStatus(it, 14, 5, 9, 3, 11, 2026, call, 2, model.statusLayout)
        }
        val ringing = com.arunprakashg.pitwall.protocol.CallStatus.IN_CALL
        val idle = com.arunprakashg.pitwall.protocol.CallStatus.IDLE
        Models.all.forEach { m ->
            val f = status(m, ringing)
            assertEquals(m.id, 0x5B, f[0].toInt() and 0xFF); assertEquals(m.id, 0x4A, f[1].toInt() and 0xFF)
            assertEquals(m.id, 0xFF, f[19].toInt() and 0xFF)
            assertEquals(m.id, 2, f[10].toInt()); assertEquals(m.id, 2, f[6].toInt())   // missed calls, 2 pm as 2
            // Idle, a scooter's differs in two places only: the outside temperature, sent as 0 °C because Twistgrip
            // has no weather to give it, and the Zest's own overspeed limit.
            val same = status(Models.RTR_310, idle)
            if (m.sendsBars) { same[4] = 40; same[3] = if (m == Models.ZEST) 70 else same[3] }
            assertTrue(m.id, status(m, idle).contentEquals(same))
        }
        assertEquals(ringing, status(Models.RTR_310, ringing)[15].toInt())
        assertEquals(0, status(Models.RTR_160_180, ringing)[15].toInt())
        assertTrue(status(Models.RTR_160_180, ringing).contentEquals(status(Models.RTR_160_180, idle)))
        assertEquals(0, status(Models.APACHE_NEWER, ringing)[15].toInt())
        assertEquals(ringing, status(Models.APACHE_NEWER, ringing)[18].toInt())
        assertEquals(ringing, status(Models.APACHE_N597, ringing)[18].toInt())
        // The wire form is the model's key over bytes 2..18; 0xEB for the RTR 160/180, 0xEA otherwise.
        assertEquals(0xEB, Models.RTR_160_180.key)
        assertEquals(0xEA, Models.APACHE_NEWER.key)
    }

    /** Every model leaves the garage, insights, logbook, cluster settings and cockpit standing. */
    private fun drawsTheMainScreens(m: com.arunprakashg.pitwall.protocol.ModelProfile) {
        rule.runOnUiThread { settings.modelId = m.id }
        rule.tab("Garage").performClick()
        rule.onNodeWithTag("garage").assertExists()
        if (m != Models.RTR_310) rule.onNodeWithTag("garage-model-chip").performScrollTo().assertExists()
        rule.tab("Insights").performClick()
        rule.onNodeWithTag("insights").assertExists()
        rule.tab("Logbook").performClick()
        rule.onNodeWithTag("logbook").assertExists()
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-integrations").scrollTap()
        rule.onNodeWithTag("open-cluster").scrollTap()
        // Only the RTR 310 may send cluster extras; the others show the held-back note.
        if (m.clusterFeatures) rule.onNodeWithTag("cluster-held-back").assertDoesNotExist() else rule.onNodeWithTag("cluster-held-back").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.tab("Cockpit").performClick()
        rule.onNodeWithTag("cockpit").assertExists()
        rule.onNodeWithTag(if (m.sendsBars) "cockpit-scooter" else "eco-bar").assertExists()
    }

    @Test fun rtr310DrawsTheMainScreens() = drawsTheMainScreens(Models.RTR_310)
    @Test fun rr310DrawsTheMainScreens() = drawsTheMainScreens(Models.RR_310)
    @Test fun rtr160DrawsTheMainScreens() = drawsTheMainScreens(Models.RTR_160_180)
    @Test fun newerApacheDrawsTheMainScreens() = drawsTheMainScreens(Models.APACHE_NEWER)
    @Test fun n597DrawsTheMainScreens() = drawsTheMainScreens(Models.APACHE_N597)
    @Test fun jupiterDrawsTheMainScreens() = drawsTheMainScreens(Models.JUPITER)
    @Test fun ntorqDrawsTheMainScreens() = drawsTheMainScreens(Models.NTORQ)
}
