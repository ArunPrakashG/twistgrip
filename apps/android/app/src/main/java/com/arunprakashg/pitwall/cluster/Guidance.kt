package com.arunprakashg.pitwall.cluster

import android.app.Notification
import android.content.Context
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.protocol.ClusterFrames
import com.arunprakashg.pitwall.protocol.Maneuver
import com.arunprakashg.pitwall.protocol.Nav
import com.arunprakashg.pitwall.protocol.Side
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Turn-by-turn on the cluster, read from the notification Google Maps keeps up while it navigates:
 *
 * - title: the distance to the turn ("200 m", "1.2 km", "500 ft");
 * - text: the street, and only sometimes the turn itself ("Turn right onto MG Road");
 * - sub-text: time and distance left ("12 min · 5.3 km · 10:42 ETA");
 * - large icon: the arrow, read by [ArrowReader].
 *
 * A route file the rider follows comes in through [onRoute] instead, and wins over Maps while it has a turn to show.
 *
 * The cluster shows a step only while it keeps hearing it, so the current one is repeated until
 * Maps takes its notification down. Everything here is [code]: never seen working on a bike yet.
 */
object Guidance {
    private const val TAG = "Guidance"
    private const val TEST_MS = 5_000L
    /** Stands in for a notification's key while the steps come from a route file. */
    private const val ROUTE = "route file"
    const val MAPS_PACKAGE = "com.google.android.apps.maps"

    data class Step(val distanceM: Int, val maneuver: Maneuver, val remainingS: Int, val remainingM: Int) {
        /** How far the destination is, when this step can tell. */
        private val toDestinationM: Int? get() = if (maneuver == Maneuver.DESTINATION) distanceM else remainingM.takeIf { it > 0 }
        val arriving: Boolean get() = toDestinationM.let { it != null && it <= Nav.ARRIVING_M }
        val arrived: Boolean get() = toDestinationM.let { it != null && it <= Nav.ARRIVED_M }

        fun frame(): ByteArray = ClusterFrames.nav(
            distanceM, remainingS, remainingM,
            pictogram = if (arriving) Nav.ARRIVED else maneuver.code,
            prefix = if (arriving) Nav.PREFIX_NONE else Nav.prefix(distanceM, maneuver.side),
            navigating = !arrived,
        )
    }

    private val _step = MutableStateFlow<Step?>(null)

    /** What the cluster is being told now; null when Maps isn't guiding. */
    val step: StateFlow<Step?> = _step.asStateFlow()

    // One thing at a time and in order, so a notification taken down can't be overtaken by its last update.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private var repeating: Job? = null
    private var testing: Job? = null
    private var source: String? = null
    private var unread: String? = null

    /** Maps posted or updated an ongoing notification. [key] tells it from its others, such as location sharing. */
    fun onPosted(context: Context, key: String, n: Notification) {
        scope.launch {
            val extras = n.extras
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            val arrow = runCatching { n.getLargeIcon()?.loadDrawable(context) }.getOrNull()
            val seen = arrow?.let { ArrowReader.read(it) }
            val next = parse(title, text, extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty(), seen)
            if (next == null) {
                // Rerouting, or looking for a signal: an old turn would mislead, so show none until the next.
                if (key == source) clear("Maps gave no distance")
                return@launch
            }
            if (source == ROUTE) return@launch   // the rider picked a file to follow
            if (next.maneuver == Maneuver.UNKNOWN) logUnread(arrow?.let { ArrowReader.fingerprint(it) } ?: "no picture")
            source = key
            show(next)
        }
    }

    /** Maps took a notification down; guidance is over if it was the one being followed. */
    fun onRemoved(key: String) {
        scope.launch { if (key == source) clear("Maps stopped") }
    }

    /** Switched off, or notification access went away. */
    fun stop() {
        scope.launch { if (source != null && source != ROUTE) clear("switched off") }
    }

    /** The next step of the route file being followed; null while there is none to show, such as off the route. */
    fun onRoute(next: Step?) {
        scope.launch {
            if (next != null) { source = ROUTE; show(next) } else if (source == ROUTE) clear("the route file has no turn to show")
        }
    }

    /** Hold one arrow code on the cluster for a few seconds, for Diagnostics. Real guidance wins. */
    fun test(code: Int) {
        scope.launch {
            if (source != null) return@launch
            testing?.cancel()
            val frame = ClusterFrames.nav(150, 300, 2_000, code, Nav.PREFIX_TURN)
            Cluster.send(frame)
            testing = launch {
                repeat((TEST_MS / Nav.REPEAT_MS).toInt()) {
                    delay(Nav.REPEAT_MS)
                    if (source != null) return@launch
                    Cluster.repeat(frame)
                }
                Cluster.send(ClusterFrames.navOff())
            }
        }
    }

    private fun show(next: Step) {
        val last = _step.value
        if (last?.maneuver != next.maneuver) BikeLog.i(TAG, "${next.maneuver} in ${next.distanceM} m")
        _step.value = next
        if (next != last) Cluster.send(next.frame())
        if (repeating?.isActive == true) return
        repeating = scope.launch {
            while (true) {
                delay(Nav.REPEAT_MS)
                Cluster.repeat((_step.value ?: break).frame())
            }
        }
    }

    private fun clear(why: String) {
        source = null
        repeating?.cancel()
        if (_step.value == null) return
        BikeLog.i(TAG, "ended: $why")
        _step.value = null
        Cluster.send(ClusterFrames.navOff())
    }

    private fun logUnread(picture: String) {
        if (picture == unread) return
        unread = picture
        BikeLog.w(TAG, "turn not recognised, arrow $picture")
    }

    /** Null when Maps gives no distance and isn't announcing the arrival. [arrow] is the turn the picture shows, if it was read. */
    internal fun parse(title: String, text: String, subText: String, arrow: Maneuver?): Step? {
        val instruction = "$title $text".plain().lowercase()
        val said = said(instruction)
        val distance = distanceM(title.plain()) ?: if (said == Maneuver.DESTINATION) 0 else return null
        val maneuver = when {
            arrow == null -> said ?: Maneuver.UNKNOWN
            // The words and the picture point opposite ways: one of them was misread, so claim neither.
            said != null && said.side != arrow.side && said.side != Side.NONE &&
                arrow.side != Side.NONE -> Maneuver.UNKNOWN
            else -> arrow
        }
        val left = subText.plain()
        return Step(distance, maneuver, minutes(left) * 60, distanceM(left) ?: 0)
    }

    private val turnWords = Regex("""\b(turn|slight|sharp|keep|bear) (left|right)\b""")
    private val straightWords = Regex("""\b(continue (straight|on|onto|for)|head (north|south|east|west)\w*|go straight)\b""")
    private val arrivalWords = Regex("""\b(arrive|arriving|arrived|your destination|destination (is|will be))\b""")

    /** The turn Maps wrote out, in English only. A street called Wright Road is not a right turn. */
    private fun said(s: String): Maneuver? {
        turnWords.find(s)?.let {
            val left = it.groupValues[2] == "left"
            return when (it.groupValues[1]) {
                "slight", "bear" -> if (left) Maneuver.SLIGHT_LEFT else Maneuver.SLIGHT_RIGHT
                "sharp" -> if (left) Maneuver.SHARP_LEFT else Maneuver.SHARP_RIGHT
                "keep" -> if (left) Maneuver.KEEP_LEFT else Maneuver.KEEP_RIGHT
                else -> if (left) Maneuver.LEFT else Maneuver.RIGHT
            }
        }
        if (arrivalWords.containsMatchIn(s)) return Maneuver.DESTINATION
        return if (straightWords.containsMatchIn(s)) Maneuver.STRAIGHT else null
    }

    private val distanceWords = Regex("""(\d[\d.,]*) ?(km|mi|m|ft|yd)\b""")

    private fun distanceM(s: String): Int? = distanceWords.find(s)?.let {
        val number = number(it.groupValues[1]) ?: return null
        val metres = when (it.groupValues[2]) { "km" -> 1000.0; "mi" -> 1609.344; "ft" -> 0.3048; "yd" -> 0.9144; else -> 1.0 }
        Math.round(number * metres).toInt()
    }

    /** "1.2" and "1,2" are decimals; a separator with three digits after it groups thousands, as in "1,000 ft". */
    private fun number(s: String): Double? {
        val digits = s.trimEnd('.', ',')
        val cut = digits.lastIndexOfAny(charArrayOf('.', ','))
        if (cut < 0 || digits.length - cut - 1 == 3) return digits.filter { it.isDigit() }.toDoubleOrNull()
        return (digits.take(cut).filter { it.isDigit() } + "." + digits.drop(cut + 1)).toDoubleOrNull()
    }

    private fun minutes(s: String): Int {
        fun of(unit: String) = Regex("""(\d+) ?$unit""").find(s)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return of("day") * 24 * 60 + of("h") * 60 + of("min")
    }

    /** Maps joins numbers to units with several kinds of space, and marks text direction invisibly. */
    private fun String.plain(): String = replace(Regex("[\\u00A0\\u2000-\\u200A\\u202F]"), " ").replace(Regex("[\\u200E\\u200F\\u2066-\\u2069]"), "")
}
