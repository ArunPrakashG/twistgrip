package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar

/**
 * The Logbook's header is the month's distance, the change from last month and the calendar; rows are a
 * ride's name, when and distance. On a 360 dp screen with large text, none of it runs past the edge.
 * What the month's fuel cost is still on Fuel.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class LogbookHeaderFlowTest {

    private val now = System.currentTimeMillis()
    private val monthStart = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun ride(origin: String, start: Long, km: Double, minutes: Int) = Ride(
        origin = origin, startMs = start, endMs = start + minutes * 60_000L, durationS = minutes * 60L, distanceKm = km,
        maxSpeedKmh = 112, avgSpeedKmh = 40, maxRpm = 9_000, brakeCount = 4, fuelUsedPct = 6, hasRoute = false,
    )

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        runBlocking {
            val rides = PitwallDb.get(ctx).rides()
            // Last month: one ride, and a fill-up made while parked a day later.
            val lastMonth = monthStart - 5 * 86_400_000L
            rides.insertWithSamples(ride(RideOrigin.BIKE, lastMonth, 40.0, 50), emptyList())
            PitwallDb.get(ctx).garage().insert(FillUp(atMs = lastMonth + 86_400_000L, odoKm = 12_000.0, litres = 9.5, pricePerLitre = 104.5))
            // This month: a long ride from the bike and a demo ride, the newest.
            rides.insertWithSamples(ride(RideOrigin.BIKE, (now - 3 * 3_600_000L).coerceAtLeast(monthStart), 1_234.5, 125), emptyList())
            rides.insertWithSamples(ride(RideOrigin.DEMO, (now - 40 * 60_000L).coerceAtLeast(monthStart + 60_000L), 18.2, 25), emptyList())
        }
    }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun headerAndRowsArePlainAndFitANarrowLargeTextScreen() {
        RuntimeEnvironment.setFontScale(1.3f)
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Logbook")).use {
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("logbook").fetchSemanticsNodes().isNotEmpty() }
            // The rides come from the database off the main thread: wait until the list reaches them.
            rule.waitUntil(10_000) { runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row")) }.isSuccess }
            val list = rule.onNodeWithTag("logbook").fetchSemanticsNode().boundsInRoot

            // The header: the month's distance and the change from last month; no stats row, no pump line, no Today card.
            rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("month-so-far"))
            rule.onNodeWithTag("month-change", useUnmergedTree = true).assertExists()
            listOf("RIDES", "SADDLE TIME", "ECONOMY", "FUEL COST").forEach { label ->
                rule.onAllNodes(hasText(label).and(hasAnyAncestor(hasTestTag("month-so-far"))), useUnmergedTree = true).assertCountEquals(0)
            }
            rule.onAllNodes(hasText("paid at the pump", substring = true), useUnmergedTree = true).assertCountEquals(0)
            rule.onAllNodesWithTag("today-ride").assertCountEquals(0)

            // Everything stays inside the list's edges, and inside its own row.
            fun fits(tag: String) {
                rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag(tag))
                val boxes = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
                assertTrue("no $tag on screen", boxes.isNotEmpty())
                boxes.forEach { box ->
                    val outer = box.boundsInRoot
                    assertTrue("$tag $outer spills out of the list $list", outer.left >= list.left - 1f && outer.right <= list.right + 1f)
                    val inside = rule.onAllNodes(hasAnyAncestor(SemanticsMatcher("is $tag #${box.id}") { it.id == box.id }), useUnmergedTree = true)
                        .fetchSemanticsNodes()
                    assertTrue("$tag has nothing in it", inside.isNotEmpty())
                    inside.forEach { n ->
                        val b = n.boundsInRoot
                        assertTrue(
                            "$tag: $b spills out of $outer",
                            b.left >= outer.left - 1f && b.right <= outer.right + 1f && b.top >= outer.top - 1f && b.bottom <= outer.bottom + 1f,
                        )
                    }
                }
            }
            listOf("month-so-far", "heat-map", "ride-row", "fill-row").forEach(::fits)

            // Rows: name, when and distance. Cost and top speed are on the ride page; the demo ride keeps its mark.
            rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row"))
            val inRow = hasAnyAncestor(hasTestTag("ride-row"))
            rule.onAllNodes(hasText("TOP", substring = true).and(inRow), useUnmergedTree = true).assertCountEquals(0)
            rule.onAllNodes(hasText("₹", substring = true).and(inRow), useUnmergedTree = true).assertCountEquals(0)
            rule.onAllNodes(hasTestTag("demo-mark").and(inRow), useUnmergedTree = true).assertCountEquals(1)
            rule.onAllNodes(hasText("1234.5").and(inRow), useUnmergedTree = true).assertCountEquals(1)
            // The fill-up row is as it was, with what was paid.
            rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("fill-row"))
            rule.onAllNodes(hasText("₹", substring = true).and(hasAnyAncestor(hasTestTag("fill-row"))), useUnmergedTree = true).assertCountEquals(1)
        }

        // The month's fuel cost lives on Fuel: what the rides burned, and what the pump was paid.
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, DeepLink.FUEL)).use {
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("fuel").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("fuel-spend").performScrollTo()
            rule.onNodeWithText("BURNED RIDING").assertExists()
            rule.onNodeWithText("PAID AT THE PUMP").assertExists()
        }
    }
}
