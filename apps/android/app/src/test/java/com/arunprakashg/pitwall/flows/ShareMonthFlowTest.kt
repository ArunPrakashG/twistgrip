package com.arunprakashg.pitwall.flows

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.ui.MainActivity
import com.arunprakashg.pitwall.ui.insights.MonthCard
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

/** A month of riding as a picture: this month's from the share button, last month's from the row at the start of a new one. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ShareMonthFlowTest {

    private val month = YearMonth.now()
    /** The month whose start has last month's picture on offer. In January the whole year is offered instead, which ShareYearFlowTest covers. */
    private val offering = if (month.monthValue == 1) month.minusMonths(1) else month
    private val last = offering.minusMonths(1)

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx ->
        // The third of the month, whatever day the test runs on.
        MonthCard.clock = { at(month, 3, 9) }
        runBlocking {
            val rides = PitwallDb.get(ctx).rides()
            rides.insertWithSamples(ride(month, 1, km = 40.0, minutes = 70, fuelPct = 11, top = 104), emptyList())
            rides.insertWithSamples(ride(month, 1, km = 12.5, minutes = 30, fuelPct = 3, top = 81, hour = 18), emptyList())
            rides.insertWithSamples(ride(month, 2, km = 60.2, minutes = 95, fuelPct = 16, top = 118), emptyList())
            // Neither the demo's rides nor last month's belong on this month's card.
            rides.insertWithSamples(ride(month, 2, km = 500.0, minutes = 300, fuelPct = 90, top = 200, origin = RideOrigin.DEMO, hour = 14), emptyList())
            rides.insertWithSamples(ride(last, 14, km = 23.0, minutes = 48, fuelPct = null, top = 72), emptyList())
        }
    }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    @After fun realTime() { MonthCard.clock = System::currentTimeMillis }

    private fun at(m: YearMonth, day: Int, hour: Int) =
        LocalDateTime.of(m.year, m.month, day, hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun ride(m: YearMonth, day: Int, km: Double, minutes: Long, fuelPct: Int?, top: Int, origin: String = RideOrigin.BIKE, hour: Int = 8): Ride {
        val start = at(m, day, hour)
        return Ride(
            origin = origin, startMs = start, endMs = start + minutes * 60_000, durationS = minutes * 60, distanceKm = km, maxSpeedKmh = top,
            avgSpeedKmh = 40, maxRpm = 6_000, fuelUsedPct = fuelPct, hasRoute = false,
        )
    }

    private fun card(vararg said: String): SemanticsMatcher =
        said.fold(hasTestTag("month-card")) { m, s -> m and hasContentDescription(s, substring = true) }

    @Test fun thisMonthSoFarIsSharedAsAPicture() {
        rule.tab("Insights").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("share-month-button"), 10_000)
        rule.onNodeWithTag("share-month-button").tap()
        rule.waitUntilExactlyOneExists(card("Night", "113 km", "rides 3", "days ridden 2", "longest 60 km", "riding 3 h 15", "km/l"), 10_000)
        rule.onNodeWithText("Share ${MonthCard.name(month)}").assertExists()

        // Mileage is on; how fast and how much wait to be asked for.
        rule.onNodeWithTag("month-mileage").assertIsOn()
        rule.onNodeWithTag("month-top").assertIsOff()
        rule.onNodeWithTag("month-fuel").assertIsOff()
        rule.onNode(card("top km/h")).assertDoesNotExist()
        rule.onNodeWithTag("month-top").scrollTap()
        rule.onNodeWithTag("month-fuel").scrollTap()
        rule.onNodeWithTag("month-style-Paper").scrollTap()
        rule.waitUntilExactlyOneExists(card("Paper", "top km/h 118", "fuel ≈ ₹"), 5_000)

        assumeTrue(Build.FINGERPRINT == "robolectric")
        rule.onNodeWithTag("month-share").scrollTap()
        val app = Shadows.shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
        var chooser: Intent? = null
        rule.waitUntil(10_000) { chooser = chooser ?: app.nextStartedActivity ?: Shadows.shadowOf(rule.activity).nextStartedActivity; chooser != null }
        val send = chooser!!.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals("image/png", send.type)
        val png = send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
        val bmp = freshApp.context.contentResolver.openInputStream(png).use { BitmapFactory.decodeStream(it) }
        assertEquals(1080 to 1350, bmp.width to bmp.height)
    }

    @Test fun lastMonthIsOfferedUntilItIsOpened() {
        MonthCard.clock = { at(offering, 3, 9) }
        rule.tab("Insights").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("month-ready"), 10_000)
        rule.onNodeWithText("${MonthCard.name(last)} is ready to share").assertExists()
        rule.onNodeWithText("23 km over 1 ride").assertExists()
        rule.onNodeWithTag("month-ready").tap()
        // A figure the month doesn't have is left off, and its switch says why.
        rule.waitUntilExactlyOneExists(card("23 km", "ride 1", "day ridden 1", "riding 48 min"), 10_000)
        rule.onNode(card("km/l")).assertDoesNotExist()
        rule.onNodeWithTag("month-mileage").assertIsNotEnabled()

        rule.onNodeWithContentDescriptionBack()
        rule.waitUntilExactlyOneExists(hasTestTag("insights"), 5_000)
        rule.waitUntilDoesNotExist(hasTestTag("month-ready"), 5_000)
    }

    @Test fun afterTheFirstWeekItIsNotOffered() {
        MonthCard.clock = { at(offering, 8, 9) }
        rule.tab("Insights").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("share-month-button"), 10_000)
        rule.waitForIdle()
        rule.onNode(hasText("is ready to share", substring = true)).assertDoesNotExist()
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onNodeWithContentDescriptionBack() = onNode(hasContentDescription("Back")).tap()
}
