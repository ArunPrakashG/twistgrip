package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** Four months of the same road, then last month: short cold mornings in town, a hill, a new road and an evening out. */
fun lastMonthsRiding(ctx: Context) {
    val last = YearMonth.now().minusMonths(1)
    fun at(back: Long, day: Int, hour: Int) = last.minusMonths(back).atDay(day).atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val sea = SeaRides(ctx, at(0, 15, 12))
    for (m in 1L..4L) sea.ride(at(m, 5, 9), 104.0, town = false, points = 25)
    for (d in 1..4) sea.ride(at(0, d, 8), 12.0, town = true, points = 2, shiftRpm = 7_000)
    for (d in 7..10) sea.ride(at(0, d, 8), 5.5, town = true, points = 1, shiftRpm = 7_000)
    sea.ride(at(0, 12, 14), 150.0, town = false, points = 34, height = { km -> 50 + 300 * ((km - 20) / 30).coerceIn(0.0, 1.0) - 300 * ((km - 100) / 30).coerceIn(0.0, 1.0) })
    sea.ride(at(0, 14, 14), 150.0, town = false, points = 34, way = Way.EAST)
    sea.ride(at(0, 16, 20), 90.0, town = false, points = null, way = Way.EAST, turnAtKm = 50.0, height = null, startRaw = 100) { i: Int, s: Sample -> if (i in 1_000..1_600) s.copy(speedKmh = 0) else s }
}

/** The page behind each of Insights' tiles, and the month they all share. */
@RunWith(AndroidJUnit4::class)
class InsightsPagesFlowTest {
    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { lastMonthsRiding(it) }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private fun wait(tag: String) = rule.waitUntil(20_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    @Test fun everyTileOpensItsPageForTheMonthOnShow() {
        val last = YearMonth.now().minusMonths(1).month.getDisplayName(TextStyle.FULL, Locale.UK)
        rule.tab("Insights").performClick()
        wait("insights-empty")
        rule.onNodeWithTag("insight-climb").assertDoesNotExist()
        rule.onNodeWithTag("month-back").performClick()
        // The slower figures come after the page. The last of them is the roads.
        rule.waitUntil(40_000) { rule.onAllNodes(hasTestTag("insight-roads") and hasText("km")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("insight-climb").performScrollTo().assert(hasText("m"))

        fun page(tile: String, tag: String, vararg parts: String) {
            rule.onNodeWithTag(tile).scrollTap()
            wait(tag)
            rule.onNodeWithTag("month-name").assert(hasContentDescription(last, substring = true))
            for (p in parts) { wait(p); rule.onNodeWithTag(p).performScrollTo() }
            rule.onNodeWithContentDescription("Back").scrollTap()
            wait("insights")
        }
        page("insight-economy", "economy-page", "economy-rides", "economy-months", "fuel-split")
        page("insight-braking", "braking-page", "braking-split")
        page("insight-stopping", "braking-page")
        page("insight-shifts", "shifting-page", "shifting-upshift", "shifting-gears")
        page("insight-cold", "engine-page", "engine-ended-cold")
        page("insight-climb", "climb-page", "climb-highest")
        page("insight-roads", "roads-page", "roads-rides")
        page("insight-standing", "breaks-page", "breaks-holding", "breaks-taken", "breaks-standing")
        page("insight-when", "hours-page")

        // Forward again: this month has nothing yet, and there is no month after it.
        rule.onNodeWithTag("month-next").performScrollTo().performClick()
        wait("insights-empty")
        rule.onNodeWithTag("month-next").performClick()
        rule.onNodeWithTag("insights-empty").assertExists()
    }
}
