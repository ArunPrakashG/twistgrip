package com.arunprakashg.pitwall.routes

import android.content.Context
import com.arunprakashg.pitwall.cluster.Guidance
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.protocol.Maneuver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos

/** Which way the route lies from where the bike is heading. */
enum class Toward(val words: String) { Left("to your left"), Right("to your right"), Ahead("ahead of you"), Behind("behind you") }

/** Where the ride is against the route it follows. */
sealed interface RouteNow {
    /** No position yet: none is read until a ride records. */
    data object Waiting : RouteNow

    /** Positions stopped coming. [last] is where the ride was, not where it is. */
    data class NoFix(val last: At?) : RouteNow

    data class On(
        val at: At, val leftM: Double,
        /** The next turn in the file, and how far; null when none is left, or the file has none. */
        val turn: RouteTurn?, val toTurnM: Double,
        /** From that turn to the one after it, or to the end. */
        val thenM: Double, val thenEnds: Boolean,
    ) : RouteNow

    data class Off(val at: At, val offM: Double, val toward: Toward?, val backLat: Double, val backLon: Double) : RouteNow
    data class Arrived(val at: At) : RouteNow

    /** [alongM] is how much of the line is behind. */
    data class At(val lat: Double, val lon: Double, val alongM: Double)
}

/**
 * Follows one route file during a ride. It only listens to positions that the ride being recorded already reads
 * (see ble/RideGps), so it never turns the GPS on itself.
 */
object PlannedRide {
    class Following(val id: Long, val reversed: Boolean, val route: PlannedRoute)

    private const val PREFS = "planned_route"
    /** Off the route this far from it, and back on once nearer than [ON_M]. */
    private const val OFF_M = 80.0
    private const val ON_M = 50.0
    /** Two in a row, so that one bad fix between tall buildings doesn't raise it. */
    private const val OFF_FIXES = 2
    private const val BAD_FIX_M = 60f
    private const val LOST_MS = 10_000L
    private const val ARRIVED_M = 30.0
    /** Along the line, how far a fix may move on from the last one before the rest of the line is searched. */
    private const val AHEAD_M = 1_500.0
    private const val BACK_M = 150.0
    private const val HEADING_M = 12.0
    /** Followed yesterday and forgotten: don't start sending arrows for it today. */
    private const val FORGET_MS = 18 * 3_600_000L

    private val _following = MutableStateFlow<Following?>(null)
    val following: StateFlow<Following?> = _following.asStateFlow()
    private val _now = MutableStateFlow<RouteNow>(RouteNow.Waiting)
    val now: StateFlow<RouteNow> = _now.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private var app: Context? = null
    private var loaded = false
    private var lost: Job? = null
    private var along: Double? = null
    private var offFixes = 0
    private var headingFrom: Pair<Double, Double>? = null
    private var heading: Double? = null

    /** Picks up the route a ride was following when the app was last closed. */
    fun load(context: Context) {
        app = context.applicationContext
        scope.launch {
            if (loaded) return@launch
            loaded = true
            val ctx = app ?: return@launch
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val id = p.getLong("id", 0).takeIf { it != 0L } ?: return@launch
            if (System.currentTimeMillis() - p.getLong("since", 0) > FORGET_MS) { p.edit().clear().apply(); return@launch }
            begin(ctx, id, p.getBoolean("reversed", false))
        }
    }

    fun follow(context: Context, id: Long, reversed: Boolean) {
        app = context.applicationContext
        scope.launch {
            loaded = true
            val ctx = app ?: return@launch
            if (begin(ctx, id, reversed)) {
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putLong("id", id).putBoolean("reversed", reversed).putLong("since", System.currentTimeMillis()).apply()
            }
        }
    }

    private fun begin(context: Context, id: Long, reversed: Boolean): Boolean {
        val route = RouteFiles.read(context, id) ?: return false
        reset()
        _following.value = Following(id, reversed, if (reversed) route.reversed() else route)
        return true
    }

    fun stop() {
        scope.launch {
            app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.clear()?.apply()
            _following.value = null
            reset()
            Guidance.onRoute(null)
        }
    }

    private fun reset() {
        lost?.cancel()
        along = null; offFixes = 0; headingFrom = null; heading = null
        _now.value = RouteNow.Waiting
    }

    /** A position the ride just read. */
    fun onLocation(lat: Double, lon: Double, accuracyM: Float?) {
        if (_following.value == null) return
        scope.launch { place(_following.value?.route ?: return@launch, lat, lon, accuracyM) }
    }

    private fun place(route: PlannedRoute, lat: Double, lon: Double, accuracyM: Float?) {
        if (_now.value is RouteNow.Arrived) return
        if (accuracyM != null && accuracyM > BAD_FIX_M) return   // not good enough to say which road it's on
        lost?.cancel()
        lost = scope.launch {
            delay(LOST_MS)
            val last = when (val n = _now.value) { is RouteNow.On -> n.at; is RouteNow.Off -> n.at; else -> null }
            _now.value = RouteNow.NoFix(last)
            Guidance.onRoute(null)
        }
        turnTo(lat, lon)

        val was = along
        val wasOff = _now.value is RouteNow.Off
        val limit = if (wasOff) ON_M else OFF_M
        // Near where it was, first: a route that crosses or doubles back passes close to itself.
        val here = was?.let { route.nearest(lat, lon, maxOf(0.0, it - BACK_M), it + AHEAD_M) }?.takeIf { it.offM <= limit }
            ?: route.firstWithin(lat, lon, ON_M, was ?: 0.0)
            ?: route.firstWithin(lat, lon, ON_M)
        if (here == null) {
            offFixes++
            if (offFixes < OFF_FIXES && !wasOff) return
            if (!wasOff) BikeLog.i("Route", "off the route")
            val back = route.nearest(lat, lon)
            _now.value = RouteNow.Off(RouteNow.At(lat, lon, was ?: 0.0), back.offM, toward(lat, lon, back), back.lat, back.lon)
            Guidance.onRoute(null)
            return
        }
        offFixes = 0
        along = here.alongM
        val at = RouteNow.At(lat, lon, here.alongM)
        val left = route.lengthM - here.alongM
        if (left <= ARRIVED_M) {
            lost?.cancel()
            _now.value = RouteNow.Arrived(at)
            app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.clear()?.apply()
            Guidance.onRoute(null)
            return
        }
        val i = route.turns.indexOfFirst { it.alongM > here.alongM }
        val turn = route.turns.getOrNull(i)
        val after = route.turns.getOrNull(i + 1).takeIf { turn != null }
        val toTurn = (turn?.alongM ?: route.lengthM) - here.alongM
        _now.value = RouteNow.On(at, left, turn, toTurn, (after?.alongM ?: route.lengthM) - (turn?.alongM ?: route.lengthM), after == null)
        send(route, turn, toTurn, left)
    }

    /** The next turn, on the bike's display. A file with no turns in it has nothing to show there. */
    private fun send(route: PlannedRoute, turn: RouteTurn?, toTurnM: Double, leftM: Double) {
        val on = app?.let { Settings(it).labsRoute } == true && route.turns.isNotEmpty()
        Guidance.onRoute(if (on) Guidance.Step(toTurnM.toInt(), turn?.maneuver ?: Maneuver.DESTINATION, 0, leftM.toInt()) else null)
    }

    /** The way the bike is heading, from how it moved; a standing bike keeps the last one. */
    private fun turnTo(lat: Double, lon: Double) {
        val from = headingFrom
        if (from == null) { headingFrom = lat to lon; return }
        if (PlannedRoute.metres(from.first, from.second, lat, lon) < HEADING_M) return
        heading = bearing(from.first, from.second, lat, lon)
        headingFrom = lat to lon
    }

    private fun toward(lat: Double, lon: Double, to: Nearest): Toward? {
        val h = heading ?: return null
        val d = ((bearing(lat, lon, to.lat, to.lon) - h) % 360 + 540) % 360 - 180
        return when { d in -35.0..35.0 -> Toward.Ahead; d < -145 || d > 145 -> Toward.Behind; d < 0 -> Toward.Left; else -> Toward.Right }
    }

    private fun bearing(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double =
        atan2((bLon - aLon) * cos(aLat * PI / 180), bLat - aLat) * 180 / PI
}
