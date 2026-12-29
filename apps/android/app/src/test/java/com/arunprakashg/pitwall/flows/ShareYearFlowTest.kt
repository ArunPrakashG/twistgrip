package com.arunprakashg.pitwall.flows

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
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

/** A year of riding as a picture, offered in the last week of December and all through January. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ShareYearFlowTest {

    private val year = YearMonth.now().year - 1

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx ->
        MonthCard.clock = { at(year + 1, 1, 2, 9) }
        runBlocking {
            val rides = PitwallDb.get(ctx).rides()
            rides.insertWithSamples(ride(2, 10, km = 40.0, minutes = 70, fuelPct = 11, top = 104), emptyList())
            rides.insertWithSamples(ride(2, 10, km = 12.5, minutes = 30, fuelPct = 3, top = 81, hour = 18), emptyList())
            rides.insertWithSamples(ride(3, 3, km = 60.2, minutes = 95, fuelPct = 16, top = 118), emptyList())
            rides.insertWithSamples(ride(12, 20, km = 23.0, minutes = 48, fuelPct = null, top = 72), emptyList())
            // The demo's rides never count, not even as the first one.
            rides.insertWithSamples(ride(1, 5, km = 500.0, minutes = 300, fuelPct = 90, top = 200, origin = RideOrigin.DEMO), emptyList())
        }
    }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    @After fun realTime() { MonthCard.clock = System::currentTimeMillis }

    private fun at(y: Int, month: Int, day: Int, hour: Int) =
        LocalDateTime.of(y, month, day, hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun ride(month: Int, day: Int, km: Double, minutes: Long, fuelPct: Int?, top: Int, origin: String = RideOrigin.BIKE, hour: Int = 8): Ride {
        val start = at(year, month, day, hour)
        return Ride(
            origin = origin, startMs = start, endMs = start + minutes * 60_000, durationS = minutes * 60, distanceKm = km, maxSpeedKmh = top,
            avgSpeedKmh = 40, maxRpm = 6_000, fuelUsedPct = fuelPct, hasRoute = false,
        )
    }

    private fun card(vararg said: String): SemanticsMatcher =
        said.fold(hasTestTag("month-card")) { m, s -> m and hasContentDescription(s, substring = true) }

    private fun reopenAt(y: Int, month: Int, day: Int) {
        MonthCard.clock = { at(y, month, day, 9) }
        rule.activityRule.scenario.recreate()
        rule.tab("Insights").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("insights"), 10_000)
    }

    @Test fun theYearIsOfferedInJanuaryAndSharedAsAPicture() {
        rule.tab("Insights").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("year-ready"), 10_000)
        rule.onNodeWithText("Your $year is ready to share").assertExists()
        rule.onNodeWithText("136 km over 4 rides").assertExists()
        // The year stands in for December, so there is only one offer.
        rule.onNodeWithTag("month-ready").assertDoesNotExist()
        rule.onNodeWithTag("year-ready").tap()
        rule.waitUntilExactlyOneExists(
            card("Night", "136 km", "Since 10 Feb", "rides 4", "days ridden 3", "longest day 60 km", "riding 4 h 03", "km/l", "best month Mar"), 10_000,
        )
        rule.onNodeWithText("Share $year").assertExists()
        rule.onNode(card("So far")).assertDoesNotExist()

        rule.onNodeWithTag("month-mileage").assertIsOn()
        rule.onNodeWithTag("month-best").assertIsOn()
        rule.onNodeWithTag("month-top").assertIsOff()
        rule.onNodeWithTag("month-fuel").assertIsOff()
        rule.onNode(card("top km/h")).assertDoesNotExist()
        rule.onNodeWithTag("month-best").scrollTap()
        rule.onNodeWithTag("month-top").scrollTap()
        rule.waitUntilExactlyOneExists(card("top km/h 118"), 5_000)
        rule.onNode(card("best month")).assertDoesNotExist()

        // The other side of the switch is the month, with its own figures.
        rule.onNodeWithText("Month").scrollTap()
        rule.waitUntilExactlyOneExists(card("23 km", "ride 1"), 10_000)
        rule.onNodeWithText("Share December").assertExists()
        rule.onNodeWithTag("month-best").assertDoesNotExist()
        rule.onNodeWithText("Year").scrollTap()
        rule.waitUntilExactlyOneExists(card("136 km"), 10_000)

        // Opened, it is no longer offered, but the share button still leads to it.
        rule.onNode(hasContentDescription("Back")).tap()
        rule.waitUntilExactlyOneExists(hasTestTag("insights"), 5_000)
        rule.waitUntilDoesNotExist(hasTestTag("year-ready"), 5_000)
        rule.waitUntilExactlyOneExists(hasTestTag("share-month-button"), 5_000)
        rule.onNodeWithTag("share-month-button").tap()
        rule.waitUntilExactlyOneExists(card("136 km", "Since 10 Feb"), 10_000)

        assumeTrue(Build.FINGERPRINT == "robolectric")
        rule.onNodeWithTag("month-share").scrollTap()
        val app = Shadows.shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
        var chooser: Intent? = null
        rule.waitUntil(10_000) { chooser = chooser ?: app.nextStartedActivity ?: Shadows.shadowOf(rule.activity).nextStartedActivity; chooser != null }
        val png = chooser!!.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
        val bmp = freshApp.context.contentResolver.openInputStream(png).use { BitmapFactory.decodeStream(it) }
        assertEquals(1080 to 1350, bmp.width to bmp.height)
    }

    @Test fun theYearSoFarIsItsOwnOffer() {
        reopenAt(year, 12, 24)
        rule.waitForIdle()
        rule.onNodeWithTag("year-ready").assertDoesNotExist()

        reopenAt(year, 12, 26)
        rule.waitUntilExactlyOneExists(hasTestTag("year-ready"), 10_000)
        rule.onNodeWithText("Your $year so far").assertExists()
        rule.onNodeWithTag("year-ready").tap()
        rule.waitUntilExactlyOneExists(card("136 km", "Since 10 Feb · So far"), 10_000)
        rule.onNode(hasContentDescription("Back")).tap()
        rule.waitUntilDoesNotExist(hasTestTag("year-ready"), 5_000)

        // Having seen it early doesn't hide the finished year.
        reopenAt(year + 1, 1, 31)
        rule.waitUntilExactlyOneExists(hasTestTag("year-ready"), 10_000)
        rule.onNodeWithText("Your $year is ready to share").assertExists()
        reopenAt(year + 1, 2, 1)
        rule.waitForIdle()
        rule.onNodeWithTag("year-ready").assertDoesNotExist()
    }
}
