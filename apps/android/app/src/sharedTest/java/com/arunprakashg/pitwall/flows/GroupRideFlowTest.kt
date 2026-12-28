package com.arunprakashg.pitwall.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.account.Account
import com.arunprakashg.pitwall.account.Api
import com.arunprakashg.pitwall.account.ApiError
import com.arunprakashg.pitwall.account.Accounts
import com.arunprakashg.pitwall.account.GroupSyncEngine
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.groups.Frames
import com.arunprakashg.pitwall.groups.GroupRide
import com.arunprakashg.pitwall.groups.RideAlerts
import com.arunprakashg.pitwall.groups.RiderView
import com.arunprakashg.pitwall.ui.groups.gapText
import com.arunprakashg.pitwall.ui.groups.statusText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

/**
 * A live group ride between the app and a second rider, through the real server and a real Postgres.
 * Needs TWISTGRIP_E2E_URL and both TWISTGRIP_E2E_TOKEN variables (services/api/README.md); the rest skip without them.
 */
@RunWith(AndroidJUnit4::class)
class GroupRideFlowTest {
    @get:Rule val freshApp = FreshApp()
    private val context get() = freshApp.context
    private val url: String? = System.getenv("TWISTGRIP_E2E_URL")
    private val token: String? = System.getenv("TWISTGRIP_E2E_TOKEN")
    private val token2: String? = System.getenv("TWISTGRIP_E2E_TOKEN2")
    private lateinit var me: Api
    private lateinit var other: Api
    private var opened: WebSocket? = null

    private fun live() {
        assumeTrue(url != null && token != null && token2 != null)
        Accounts.base = url!!
        Account(context).apply { secret = "unused"; userId = "e2e"; displayName = "E2E"; token = this@GroupRideFlowTest.token }
        me = Api(url, { token })
        other = Api(url, { token2 })
    }

    @Before fun forget() = runBlocking { GroupRide.finish() }
    @After fun tidy() = runBlocking { opened?.cancel(); GroupRide.finish() }

    /** The second rider, on a raw socket: acks are ignored because every frame here is the only one in flight. */
    private inner class Rider(session: String) : WebSocketListener() {
        @Volatile var welcomed = false
        @Volatile var ended = false
        val ws: WebSocket = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).build().newWebSocket(
            Request.Builder().url("$url/live/$session").header("Authorization", "Bearer $token2").build(), this,
        ).also { opened = it }
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            when (bytes[0].toInt() and 0xFF) {
                Frames.WELCOME -> welcomed = true
                Frames.ENDED -> ended = true
            }
        }
        fun moving(speed: Int) = ws.send(Frames.state(speed, Frames.STATUS_MOVING, false, null).toByteString())
        fun trail(points: List<Frames.Point>) = ws.send(Frames.trail(points).toByteString())
    }

    /** A straight road north. 0.001 degrees of latitude is about 110 m. */
    private fun road(i: Int) = 10.0 + i * 0.001 to 76.0

    private suspend fun rideTo(from: Int, to: Int) {
        for (i in from..to) road(i).let { GroupRide.onLocation(it.first, it.second, 5f) }
    }

    private suspend fun until(what: String, timeoutMs: Long = 20_000, ok: (List<RiderView>) -> Boolean) {
        val got = withTimeoutOrNull(timeoutMs) { GroupRide.state.first { it != null && it.connected && ok(it.riders) } }
        assertNotNull("timed out waiting for $what, last ${GroupRide.state.value}", got)
    }

    private suspend fun groupWithBoth(): String {
        val id = me.createGroup("Sunday ride", "").getString("id")
        other.joinLink(me.newLink(id).getString("token"))
        return id
    }

    @Test fun two_riders_see_each_other_and_a_lost_connection_catches_up(): Unit = runBlocking {
        live()
        val group = groupWithBoth()
        val session = me.startSession(group).getString("id")
        GroupRide.begin(context, session, group, "Sunday ride")
        other.joinSession(session)
        val rider = Rider(session)
        withTimeoutOrNull(10_000) { while (!rider.welcomed) delay(50) }
        assertTrue("second rider got into the room", rider.welcomed)

        // I go first and lay down the road; they follow about 1 km behind.
        rideTo(1, 20)
        assertTrue(GroupRide.waitUntilAcked(20, 15_000))
        rider.trail((1..11).map { n -> road(n).let { Frames.Point(n.toLong(), it.first, it.second) } })
        rider.moving(60)
        until("their gap") { riders ->
            val them = riders.firstOrNull { !it.me }
            them != null && them.status == Frames.STATUS_MOVING && them.speedKmh == 60 && (them.gapM ?: 0) in -1200..-800
        }
        assertEquals(2, GroupRide.state.value!!.riders.size)
        assertTrue("the room knows I'm the one who started", GroupRide.state.value!!.riders.first { it.me }.lead)

        // Signal goes. Riding carries on, and it's all still there afterwards.
        GroupRide.dropConnection()
        rideTo(21, 30)
        assertTrue("the queue drains after the reconnect", GroupRide.waitUntilAcked(30, 30_000))
        rider.moving(60)
        until("the larger gap after catching up") { riders -> (riders.firstOrNull { !it.me }?.gapM ?: 0) in -2300..-1800 }

        // The room going away for the whole group: everyone hears.
        val before = GroupRide.bytesSent
        assertTrue(before > 0)
        me.endSession(session)
        val ended = withTimeoutOrNull(10_000) { GroupRide.state.first { it?.ended == true } }
        assertNotNull(ended)
        withTimeoutOrNull(5_000) { while (!rider.ended) delay(50) }
        assertTrue(rider.ended)
    }

    @Test fun a_ride_during_a_group_ride_shows_up_in_the_group(): Unit = runBlocking {
        live()
        val group = groupWithBoth()
        val session = me.startSession(group).getString("id")
        GroupRide.begin(context, session, group, "Sunday ride")
        delay(200)
        val db = PitwallDb.get(context)
        val now = System.currentTimeMillis()
        val together = db.rides().insert(Ride(origin = RideOrigin.BIKE, startMs = now - 60_000, endMs = now + 60_000, durationS = 120, distanceKm = 2.0))
        val solo = db.rides().insert(Ride(origin = RideOrigin.BIKE, startMs = now - 90_000_000, endMs = now - 89_000_000, durationS = 1000, distanceKm = 9.0))
        GroupSyncEngine(me, db, "rtr310").run()

        val rides = me.groupRides(group).getJSONArray("sessions")
        assertEquals(1, rides.length())
        val riders = rides.getJSONObject(0).getJSONArray("riders")
        assertEquals("only the ride during the group ride counts", 1, riders.length())
        assertEquals(2.0, riders.getJSONObject(0).getDouble("km"), 0.01)
        assertTrue(solo > 0)
        // The other rider sees it.
        assertEquals(1, other.groupRides(group).getJSONArray("sessions").length())

        // A solo ride is never touched, so deleting it sends nothing, not even its id.
        assertEquals(0L, db.rides().get(solo)!!.syncedRev)
        db.rides().delete(solo)
        assertTrue(db.sync().tombstones().isEmpty())
        // Deleting the group ride takes it out of the group.
        db.rides().delete(together)
        assertEquals(1, db.sync().tombstones().size)
        GroupSyncEngine(me, db, "rtr310").run()
        assertTrue(db.sync().tombstones().isEmpty())
        assertEquals(0, me.groupRides(group).getJSONArray("sessions").let { s -> (0 until s.length()).sumOf { s.getJSONObject(it).getJSONArray("riders").length() } })

        other.leaveGroup(group)
        // Someone outside the group doesn't.
        assertEquals(404, runCatching { other.groupRides(group) }.exceptionOrNull().let { (it as ApiError).status })
    }

    @Test fun a_ride_comes_back_after_the_app_was_killed(): Unit = runBlocking {
        live()
        val group = me.createGroup("Back again", "").getString("id")
        val session = me.startSession(group).getString("id")
        GroupRide.begin(context, session, group, "Back again")
        rideTo(1, 3)
        assertTrue(GroupRide.waitUntilAcked(3))
        assertEquals(session, PitwallDb.get(context).live().current()?.id)
        val line = PitwallDb.get(context).live().lastPoint(session)
        assertEquals(3L, line?.seq)
        GroupRide.finish()
        assertNull("finished means forgotten", PitwallDb.get(context).live().current())
        assertEquals(null, PitwallDb.get(context).live().lastPoint(session))
        me.endSession(session)
    }

    /** A rider without signal is where they were last heard from, and it says so (#25). */
    @Test fun an_old_position_says_how_old_it_is() {
        fun r(status: Int, age: Int?, gap: Int?, other: Boolean = false) = RiderView(1, "u", "Asha", true, false, false, 40, status, false, other, age, gap)
        val live = r(Frames.STATUS_MOVING, 3, -1_200)
        assertEquals("1.2 km behind" to "40 km/h", gapText(live) to statusText(live))
        val quiet = r(Frames.STATUS_NO_SIGNAL, 190, -1_200)
        assertEquals("Last seen 3 min ago, 1.2 km behind" to "No signal", gapText(quiet) to statusText(quiet))
        assertEquals("Last seen 45 s ago, 300 m ahead", gapText(r(Frames.STATUS_NO_SIGNAL, 45, 300)))
        assertEquals("Last seen 2 min ago, on another road, about 800 m away", gapText(r(Frames.STATUS_NO_SIGNAL, 120, 800, other = true)))
        // Nothing to measure: the age stays beside it.
        val lost = r(Frames.STATUS_NO_SIGNAL, 190, null)
        assertEquals("Distance not known yet" to "No signal for 3 min", gapText(lost) to statusText(lost))
        val never = r(Frames.STATUS_NO_SIGNAL, null, null)
        assertEquals("Waiting for a position" to "Not connected yet", gapText(never) to statusText(never))
    }

    @Test fun alerts_say_each_thing_once_and_never_about_lost_signal() {
        val alerts = RideAlerts()
        fun r(status: Int, gap: Int? = -100, fuel: Boolean = false) = RiderView(1, "u", "Asha", false, false, false, 40, status, fuel, false, 3, gap)
        assertNull(alerts.onRoom(listOf(r(Frames.STATUS_NO_SIGNAL, null)), 0))
        assertNull(alerts.onRoom(listOf(r(Frames.STATUS_NO_SIGNAL, null)), 600_000))
        assertNull(alerts.onRoom(listOf(r(Frames.STATUS_STOPPED)), 1_000_000))
        assertEquals("Asha stopped", alerts.onRoom(listOf(r(Frames.STATUS_STOPPED)), 1_121_000))
        assertNull(alerts.onRoom(listOf(r(Frames.STATUS_STOPPED)), 1_200_000))
        assertNull(alerts.onRoom(listOf(r(Frames.STATUS_MOVING)), 1_300_000))
        assertEquals("Asha fell behind", alerts.onRoom(listOf(r(Frames.STATUS_MOVING, -2500)), 1_400_000))
        assertNull(alerts.onRoom(listOf(r(Frames.STATUS_MOVING, -2500)), 1_500_000))
        assertEquals("Asha low fuel", alerts.onRoom(listOf(r(Frames.STATUS_MOVING, -2500, fuel = true)), 1_600_000))
        assertFalse(alerts.onRoom(emptyList(), 1_700_000) != null)
    }
}
