package com.arunprakashg.pitwall.flows

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.surfaces.RideNotification
import com.arunprakashg.pitwall.ui.MainActivity
import com.arunprakashg.pitwall.ui.records.Kind
import com.arunprakashg.pitwall.ui.records.RecordBook
import com.arunprakashg.pitwall.ui.records.RecordMoments
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/**
 * The record book. Four rides on the bike: three days running 40 days ago (30, 50 and 20 km, top 90, 110 and 100)
 * and one 10 days ago (45 km, top 120). A demo ride of 500 km at 160 counts for nothing.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RecordsFlowTest {

    private fun daysAgo(n: Int) = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_MONTH, -n); set(Calendar.HOUR_OF_DAY, 8); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun ride(origin: String, start: Long, km: Double, top: Int) = Ride(
        origin = origin, startMs = start, endMs = start + 3_600_000L, durationS = 3_600, distanceKm = km,
        maxSpeedKmh = top, avgSpeedKmh = km.toInt(), maxRpm = 8_000, brakeCount = 4, hasRoute = false,
    )

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        runBlocking {
            val dao = PitwallDb.get(ctx).rides()
            dao.insertWithSamples(ride(RideOrigin.BIKE, daysAgo(40), 30.0, 90), emptyList())
            dao.insertWithSamples(ride(RideOrigin.BIKE, daysAgo(39), 50.0, 110), emptyList())
            dao.insertWithSamples(ride(RideOrigin.BIKE, daysAgo(38), 20.0, 100), emptyList())
            dao.insertWithSamples(ride(RideOrigin.BIKE, daysAgo(10), 45.0, 120), emptyList())
            dao.insertWithSamples(ride(RideOrigin.DEMO, daysAgo(2), 500.0, 160), emptyList())
        }
    }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private fun card(key: String, vararg text: String) =
        text.fold(hasTestTag("record-$key")) { m, t -> m and hasText(t, substring = true) }

    @Test fun theLogbookShowsEachRecordAndHowItClimbed() {
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Logbook")).use {
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("records-grid").fetchSemanticsNodes().isNotEmpty() }
            // Smoothest needs a scored ride and 0–60 the launch timer, so five of seven are set.
            rule.onNodeWithTag("records-count").performScrollTo().assert(hasText("5 OF 7 SET"))
            // The demo ride's 500 km and 160 km/h are nowhere.
            rule.onNode(card("top-speed", "120", "10 past your old best")).performScrollTo().assertExists()
            rule.onNode(card("longest", "50.0", "Next best 45.0")).assertExists()
            rule.onNode(card("day", "50.0", "1 ride")).assertExists()
            rule.onNode(card("streak", "3", "DAYS")).performScrollTo().assertExists()
            assertEquals(2, rule.onAllNodesWithTag("record-unset").fetchSemanticsNodes().size)
            // The rides that hold a record say so.
            rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row") and hasText("RECORD"))
            assert(rule.onAllNodesWithTag("record-chip", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())

            rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("record-longest"))
            rule.onNodeWithTag("record-longest").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("record-value").fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasTestTag("record-value") and hasText("50.0")).assertExists()
            // 30 km on the first ride, beaten by 50 the next day.
            rule.onNode(hasTestTag("record-climb") and hasAnyDescendant(hasText("first ride", substring = true))).performScrollTo().assertExists()
            rule.onNodeWithTag("record-open-ride").performScrollTo().performClick()
            rule.onNodeWithTag("ride-detail").assertExists()
        }
    }

    @Test fun aRideThatBeatsARecordGetsItsMoment() {
        val ctx = freshApp.context
        val id = runBlocking { PitwallDb.get(ctx).rides().insertWithSamples(ride(RideOrigin.BIKE, daysAgo(0), 62.5, 115), emptyList()) }
        val rec = runBlocking { RecordMoments.firstTime(ctx, id) }!!
        assertEquals(Kind.Longest, rec.kind)
        assertEquals(50.0, rec.old.value, 0.01)
        assertEquals(3, rec.nth)
        // Once per ride: a ride that stops for tea and carries on isn't celebrated again.
        assertNull(runBlocking { RecordMoments.firstTime(ctx, id) })

        runBlocking { RideNotification.saved(ctx, id, rec) }
        val n = ctx.getSystemService(NotificationManager::class.java).activeNotifications.first { it.id == RideNotification.SAVED_ID }.notification
        assertEquals("New record: longest ride, 62.5 km", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())

        ActivityScenario.launch<MainActivity>(DeepLink.intent(ctx, DeepLink.record(id))).use {
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("new-record-card").fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasTestTag("new-record-card") and hasText("12.5 km past your old best", substring = true)).assertExists()
            rule.onNode(hasTestTag("new-record-card") and hasText("Your 3rd longest ride record", substring = true)).assertExists()
            rule.onNodeWithTag("new-record-open").performScrollTo().performClick()
            rule.onNodeWithTag("ride-detail").assertExists()
        }
    }

    @Test fun demoRidesAndFirstRidesSetNothing() {
        val ctx = freshApp.context
        val demo = runBlocking { PitwallDb.get(ctx).rides().insertWithSamples(ride(RideOrigin.DEMO, daysAgo(0), 900.0, 170), emptyList()) }
        assertNull(runBlocking { RecordMoments.firstTime(ctx, demo) })
        // The first ride ever has no record to beat.
        val first = ride(RideOrigin.BIKE, daysAgo(0), 12.0, 70).copy(id = 1)
        assertNull(RecordBook.setBy(listOf(first), 1, emptyMap()))
    }

    /** The records [rides] set as each one is saved, oldest first. */
    private fun moments(vararg rides: Ride): List<Pair<Kind, Double>?> {
        val all = rides.mapIndexed { i, r -> r.copy(id = i + 1L) }
        return all.indices.map { i -> RecordBook.setBy(all.take(i + 1), all[i].id, emptyMap())?.let { it.kind to it.value } }
    }

    private fun on(year: Int, month: Int, day: Int, hour: Int) = Calendar.getInstance().apply { clear(); set(year, month - 1, day, hour, 0) }.timeInMillis

    @Test fun aMonthADayAndAStreakAreCelebratedOnce() {
        val bike = RideOrigin.BIKE
        // 60 km in October. November passes it on the 5th; the rides after that only add to it.
        assertEquals(
            listOf(null, null, Kind.Month to 70.0, null, null),
            moments(ride(bike, on(2026, 10, 1, 8), 60.0, 90), ride(bike, on(2026, 11, 2, 8), 40.0, 80), ride(bike, on(2026, 11, 5, 8), 30.0, 80),
                ride(bike, on(2026, 11, 9, 8), 10.0, 80), ride(bike, on(2026, 11, 14, 8), 10.0, 80)),
        )
        // A second ride on the best day doesn't beat that day's own first ride. The next day passes it once.
        assertEquals(
            listOf(null, null, null, Kind.Day to 90.0, null),
            moments(ride(bike, on(2026, 10, 1, 8), 60.0, 90), ride(bike, on(2026, 10, 1, 18), 20.0, 80), ride(bike, on(2026, 10, 9, 7), 50.0, 80),
                ride(bike, on(2026, 10, 9, 10), 40.0, 80), ride(bike, on(2026, 10, 9, 18), 5.0, 80)),
        )
        // One day ridden, then a run of three: the second day passes it, the third only makes it longer.
        assertEquals(
            listOf(null, null, Kind.Streak to 2.0, null),
            moments(ride(bike, on(2026, 9, 1, 8), 90.0, 90), ride(bike, on(2026, 9, 10, 8), 10.0, 80), ride(bike, on(2026, 9, 11, 8), 10.0, 80),
                ride(bike, on(2026, 9, 12, 8), 10.0, 80)),
        )
    }
}
