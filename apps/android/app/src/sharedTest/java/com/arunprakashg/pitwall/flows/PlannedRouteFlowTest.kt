package com.arunprakashg.pitwall.flows

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.cluster.Guidance
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.protocol.DemoRoute
import com.arunprakashg.pitwall.protocol.Maneuver
import com.arunprakashg.pitwall.routes.PlannedRide
import com.arunprakashg.pitwall.routes.RouteNow
import com.arunprakashg.pitwall.routes.Toward
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** A route file opened from another app and followed: its turns, leaving the line, coming back, and the end of it. */
@RunWith(AndroidJUnit4::class)
class PlannedRouteFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    @After fun stop() { PlannedRide.stop(); waitUntil { PlannedRide.following.value == null } }

    /** The demo's invented loop, less its last stretch so that the ends are apart. */
    private val length = DemoRoute.lengthM - 1_500

    private fun point(tag: String, m: Double, inside: String = "") = DemoRoute.at(m).let { (lat, lon) -> "<$tag lat=\"$lat\" lon=\"$lon\">$inside</$tag>" }

    private fun gpx(turns: String): String {
        val line = generateSequence(0.0) { it + 20 }.takeWhile { it <= length }.joinToString("") { point("trkpt", it) }
        return "<?xml version=\"1.0\"?><gpx version=\"1.1\" creator=\"test\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:osmand=\"https://osmand.net\">" +
            "$turns<trk><name>Ghat loop</name><trkseg>$line</trkseg></trk></gpx>"
    }

    private val withTurns = gpx(
        "<rte>" + point("rtept", 0.0, "<desc>Straight on</desc>") +
            point("rtept", 1_000.0, "<extensions><osmand:turn>TL</osmand:turn></extensions>") +
            point("rtept", 2_500.0, "<desc>Turn slight right onto Lake Road</desc>") + "</rte>",
    )

    private fun open(content: String, name: String): Intent {
        val ctx = freshApp.context
        val file = File(File(ctx.cacheDir, "exports").apply { mkdirs() }, name).apply { writeText(content) }
        return Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .setDataAndType(FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file), "application/gpx+xml").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun waitUntil(what: () -> Boolean) = rule.waitUntil(10_000) { what() }

    private fun ride(m: Double, northM: Double = 0.0) = DemoRoute.at(m).let { (lat, lon) -> PlannedRide.onLocation(lat + northM / 111_320.0, lon, 8f) }

    @Test fun aFileWithTurnsIsFollowedToItsEnd() {
        Settings(freshApp.context).labsRoute = true
        ActivityScenario.launch<MainActivity>(open(withTurns, "loop.gpx")).use {
            rule.awaitNode(hasTestTag("route-turns")).assertTextContains("2")
            rule.onNodeWithText("Ghat loop").assertExists()
            rule.onNodeWithTag("route-follow").scrollTap()
            rule.awaitNode(hasTestTag("route-following"))
            // No ride records, so there's nothing to follow with yet, and it says why.
            rule.onNodeWithTag("route-instruction").assertTextContains("Starts with your ride", substring = true)

            ride(700.0); ride(760.0)
            waitUntil { (PlannedRide.now.value as? RouteNow.On)?.let { n -> n.at.alongM > 750 } == true }
            rule.awaitNode(hasTestTag("route-instruction") and hasText("Left, then 1.5\u00A0km straight"))
            val on = PlannedRide.now.value as RouteNow.On
            assertEquals(240.0, on.toTurnM, 15.0)
            assertEquals(length - 760, on.leftM, 25.0)
            // The bike's display gets the same turn, through the frames that directions already use.
            waitUntil { Guidance.step.value?.maneuver == Maneuver.LEFT }

            // One stray fix isn't leaving the route. Two are, and then there are no arrows anywhere.
            ride(800.0, northM = 340.0)
            rule.waitForIdle()
            assertTrue(PlannedRide.now.value is RouteNow.On)
            ride(820.0, northM = 340.0)
            waitUntil { PlannedRide.now.value is RouteNow.Off }
            rule.awaitNode(hasTestTag("route-instruction") and hasText("Off the route", substring = true))
            rule.onNodeWithTag("route-left").assertTextContains("--")
            waitUntil { Guidance.step.value == null }

            // Back on the line past the first turn: the second is next.
            ride(1_200.0); ride(1_220.0)
            waitUntil { (PlannedRide.now.value as? RouteNow.On)?.turn?.maneuver == Maneuver.SLIGHT_RIGHT }
            rule.awaitNode(hasTestTag("route-instruction") and hasText("Slight right, then", substring = true))

            // The end: nothing more to show on the bike, and the ride tomorrow doesn't pick it up again.
            var m = 1_300.0
            while (m <= length) { ride(m); m += 100 }
            ride(length - 5)
            waitUntil { PlannedRide.now.value is RouteNow.Arrived }
            rule.awaitNode(hasText("You're at the end of the route"))
            waitUntil { Guidance.step.value == null }
            assertNull(freshApp.context.getSharedPreferences("planned_route", Context.MODE_PRIVATE).all["id"])
            rule.onNodeWithTag("route-stop").scrollTap()
            rule.awaitNode(hasTestTag("route-follow"))
        }
    }

    @Test fun fromTheOtherEndLeftIsRight() {
        ActivityScenario.launch<MainActivity>(open(withTurns, "loop.gpx")).use {
            rule.awaitNode(hasTestTag("route-reverse")).scrollTap()
            rule.awaitNode(hasTestTag("route-following"))
            val turns = PlannedRide.following.value!!.route.turns
            assertEquals(listOf(Maneuver.SLIGHT_LEFT, Maneuver.RIGHT), turns.map { t -> t.maneuver })
            assertEquals(length - 2_500, turns.first().alongM, 25.0)
        }
    }

    @Test fun aLineWithoutTurnsSaysSoAndAFileThatIsntARouteIsRefused() {
        ActivityScenario.launch<MainActivity>(open(gpx(""), "breakfast.gpx")).use {
            rule.awaitNode(hasTestTag("route-no-turns"))
            rule.onNodeWithTag("route-reverse").assertDoesNotExist()
            rule.onNodeWithTag("route-follow").scrollTap()
            rule.awaitNode(hasTestTag("route-following"))
            ride(500.0); ride(520.0)
            rule.awaitNode(hasTestTag("route-instruction") and hasText("On the route"))
            rule.onNodeWithTag("route-cluster").assertDoesNotExist()
        }
        // The way back to it is Trips, which says what is being followed.
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Trips")).use {
            rule.awaitNode(hasText("Following Ghat loop"))
        }
        ActivityScenario.launch<MainActivity>(open("not a route", "notes.gpx")).use {
            rule.awaitNode(hasTestTag("route-problem")).assertExists()
            rule.onNodeWithTag("route-open").assertIsEnabled()
        }
        val places = "<gpx><rte>" + listOf(0.0, 1_800.0, 3_600.0).joinToString("") { point("rtept", it) } + "</rte></gpx>"
        ActivityScenario.launch<MainActivity>(open(places, "places.gpx")).use {
            rule.awaitNode(hasTestTag("route-problem")).assertTextContains("only has places", substring = true)
        }
    }

    @Test fun theWayBackIsNamedFromWhereTheBikeIsHeading() {
        // North along a straight road, then off to its right: the road is to the left.
        val line = (0..200).joinToString("") { "<trkpt lat=\"${12.0 + it * 0.0002}\" lon=\"77.0\"/>" }
        ActivityScenario.launch<MainActivity>(open("<gpx><trk><trkseg>$line</trkseg></trk></gpx>", "north.gpx")).use {
            rule.awaitNode(hasTestTag("route-follow")).scrollTap()
            rule.awaitNode(hasTestTag("route-following"))
            PlannedRide.onLocation(12.010, 77.0, 8f)
            PlannedRide.onLocation(12.011, 77.0, 8f)
            PlannedRide.onLocation(12.0125, 77.003, 8f)
            PlannedRide.onLocation(12.0135, 77.0031, 8f)
            waitUntil { PlannedRide.now.value is RouteNow.Off }
            assertEquals(Toward.Left, (PlannedRide.now.value as RouteNow.Off).toward)
            rule.awaitNode(hasTestTag("route-instruction") and hasText("Off the route. It's to your left"))
        }
    }

    @Test fun aRoadRiddenBothWaysIsCountedInOrder() {
        // 1 km north and back again: every place is on the line twice.
        val out = (0..100).map { 12.0 + it * 10 / 111_320.0 }
        val lats = out + out.reversed()
        val line = lats.joinToString("") { "<trkpt lat=\"$it\" lon=\"77.0\"/>" }
        ActivityScenario.launch<MainActivity>(open("<gpx><trk><trkseg>$line</trkseg></trk></gpx>", "back.gpx")).use {
            rule.awaitNode(hasTestTag("route-follow")).scrollTap()
            rule.awaitNode(hasTestTag("route-following"))
            for (i in 0..lats.size - 50 step 5) {
                // A few metres to either side, as GPS is.
                PlannedRide.onLocation(lats[i], 77.0 + if (i % 10 == 0) 0.00004 else -0.00004, 5f)
                waitUntil { (PlannedRide.now.value as? RouteNow.On)?.at?.lat == lats[i] }
                assertEquals("after $i points", i * 10.0, (PlannedRide.now.value as RouteNow.On).at.alongM, 60.0)
            }
        }
    }
}
