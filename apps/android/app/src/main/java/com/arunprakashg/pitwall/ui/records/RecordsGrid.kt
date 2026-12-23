package com.arunprakashg.pitwall.ui.records

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

/**
 * The record book for [rides], worked out off the main thread. Smoothness scores already kept are used at once;
 * rides not scored before are read once and the book fills in.
 */
@Composable
fun rememberBook(rides: List<Ride>?): Book? {
    val context = LocalContext.current
    // The book last worked out for these same rides comes back at once, so the grid is there on the first frame.
    val bike = Bikes.active.longValue
    val key = rides?.let { bookKey(it, bike) }
    var book by remember { mutableStateOf(lastBook?.takeIf { it.first == key }?.second) }
    LaunchedEffect(rides, bike) {
        val list = rides ?: return@LaunchedEffect
        val k = bookKey(list, bike)
        if (lastBook?.first == k) book = lastBook?.second
        val launch = Settings(context).launchBestMs("0-60")
        if (book == null) book = withContext(Dispatchers.Default) { RecordBook.build(list, RideScores.cached(context, list), launch) }
        val scores = withContext(Dispatchers.IO) { RideScores.all(context, list) }
        book = withContext(Dispatchers.Default) { RecordBook.build(list, scores, launch) }
        lastBook = k to book!!
    }
    return book
}

/** The last book built, with the rides it was built from. */
@Volatile private var lastBook: Pair<Long, Book>? = null

internal fun forgetLastBook() { lastBook = null }

private fun bookKey(rides: List<Ride>, bike: Long): Long =
    rides.fold(rides.size + bike * 31) { acc, r -> acc * 31 + r.id * 17 + r.distanceKm.toBits() + (r.endMs ?: 0L) }

/** Short dates and numbers the record screens share. */
object RecordText {
    private fun f(p: String, ms: Long) = SimpleDateFormat(p, Locale.UK).format(Date(ms))
    fun dayMonth(ms: Long) = f("d MMM", ms)
    fun weekdayDay(ms: Long) = f("EEE d MMM", ms)
    fun monthName(ms: Long) = f("MMMM", ms)
    fun time(ms: Long) = Clock.time(ms)

    /** Where the ride went when it is known, else "Friday afternoon ride". */
    fun rideName(r: Ride): String = com.arunprakashg.pitwall.ui.logbook.placeTitle(r) ?: rideName(r.startMs)

    /** "Friday afternoon ride", from the start time. */
    fun rideName(ms: Long): String {
        val h = java.util.Calendar.getInstance().apply { timeInMillis = ms }.get(java.util.Calendar.HOUR_OF_DAY)
        val part = when (h) { in 4..6 -> "early"; in 7..11 -> "morning"; in 12..16 -> "afternoon"; in 17..20 -> "evening"; else -> "night" }
        return "${RecordBook.day(ms).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.UK)} $part ride"
    }

    fun km(v: Double) = String.format(Locale.US, "%.1f", Units.dist(v))

    /** The number a record shows, without its unit. */
    fun value(k: Kind, v: Double): String = when (k) {
        Kind.TopSpeed -> "${Units.speed(v.toInt())}"
        Kind.Longest, Kind.Day -> km(v)
        Kind.Month -> String.format(Locale.US, "%,.0f", Units.dist(v))
        Kind.Smoothest, Kind.Streak -> "${v.toInt()}"
    }

    fun unit(k: Kind, v: Double): String = when (k) {
        Kind.TopSpeed -> Units.speedUnit
        Kind.Longest, Kind.Day, Kind.Month -> Units.distUnit
        Kind.Smoothest -> "score"
        Kind.Streak -> if (v.toInt() == 1) "day" else "days"
    }

    /** How far past the old best, with its unit: "13 km/h", "8.5 km", "2 days". */
    fun gain(k: Kind, now: Double, old: Double): String = when (k) {
        Kind.TopSpeed -> "${Units.speed(now.toInt()) - Units.speed(old.toInt())} ${Units.speedUnit}"
        Kind.Longest, Kind.Day -> "${km(now - old)} ${Units.distUnit}"
        Kind.Month -> "${String.format(Locale.US, "%,.0f", Units.dist(now - old))} ${Units.distUnit}"
        Kind.Smoothest -> "${(now - old).toInt()} points"
        Kind.Streak -> (now - old).toInt().let { "$it ${if (it == 1) "day" else "days"}" }
    }

    /** When an entry happened: the ride's day, the day, the month, or the run's first and last day. */
    fun whenOf(k: Kind, e: Entry): String = when (k) {
        Kind.Month -> monthName(e.fromMs)
        Kind.Streak -> span(e)
        else -> dayMonth(e.fromMs)
    }

    fun span(e: Entry): String {
        val a = RecordBook.day(e.fromMs); val b = RecordBook.day(e.toMs)
        return when {
            a == b -> dayMonth(e.fromMs)
            a.month == b.month -> "${a.dayOfMonth} to ${dayMonth(e.toMs)}"
            else -> "${dayMonth(e.fromMs)} to ${dayMonth(e.toMs)}"
        }
    }

    fun rides(n: Int) = if (n == 1) "1 ride" else "$n rides"

    /** The two lines under a record's number in the grid. */
    fun lines(b: Book, r: Record): Pair<String, String?> {
        val best = r.best
        return when (r.kind) {
            Kind.TopSpeed -> "${dayMonth(best.fromMs)} · ${time(best.fromMs)}" to
                (r.previous?.let { "${gain(r.kind, best.value, it.value).substringBefore(' ')} past your old best" } ?: "On your first ride")
            Kind.Longest -> "${dayMonth(best.fromMs)} · ${durationOf(b, best)}" to
                r.nextBest?.let { "Next best ${km(it.value)}, ${dayMonth(it.fromMs)}" }
            Kind.Day -> "${weekdayDay(best.fromMs)} · ${rides(best.rides)}" to b.usualDayKm?.let { "A usual day is ${km(it)}" }
            Kind.Smoothest -> "${dayMonth(best.fromMs)} · ${b.rideKm[best.rideId]?.let { "${km(it)} ${Units.distUnit}" } ?: ""}".trimEnd(' ', '·') to
                r.nextBest?.let { "Next best ${it.value.toInt()}, ${dayMonth(it.fromMs)}" }
            Kind.Month -> "${monthName(best.fromMs)} · ${rides(best.rides)}" to
                if (RecordBook.day(best.fromMs).withDayOfMonth(1) == java.time.LocalDate.now().withDayOfMonth(1)) "Still going"
                else "${monthName(System.currentTimeMillis())} so far ${String.format(Locale.US, "%,.0f", Units.dist(b.thisMonthKm))}"
            Kind.Streak -> span(best) to when {
                b.streakNow == 0 -> "Ride today to start a new one"
                b.streakNow >= best.value.toInt() && RecordBook.day(best.toMs) >= java.time.LocalDate.now().minusDays(1) -> "Still going"
                else -> "Now on ${b.streakNow} ${if (b.streakNow == 1) "day" else "days"}"
            }
        }
    }

    private fun durationOf(b: Book, e: Entry): String {
        val s = b.rideSeconds[e.rideId] ?: return ""
        return if (s >= 3600) "${s / 3600} h ${(s % 3600) / 60} min" else "${(s + 30) / 60} min"
    }
}

/** The record book: a card for each record set, and what's still to set. */
@Composable
fun RecordsGrid(book: Book, onOpen: (Kind) -> Unit, onLaunch: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    Column(modifier.fillMaxWidth().testTag("records-grid")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            DataLabel("RECORDS", Modifier.weight(1f))
            DataLabel("${book.set} OF ${Book.TOTAL} SET", Modifier.testTag("records-count"), color = c.text2)
        }
        Spacer(Modifier.height(10.dp))
        val set = Kind.entries.mapNotNull { book.records[it] }
        set.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { r -> RecordCard(book, r, { onOpen(r.kind) }, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
        }
        if (book.launchMs > 0) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).clickable(role = Role.Button, onClick = onLaunch)
                    .padding(14.dp).semantics(mergeDescendants = true) {}.testTag("record-launch"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(30.dp)) { badge(c.accent); launchArt(c.text1) }
                Spacer(Modifier.width(12.dp))
                DataLabel(LAUNCH_LABEL, Modifier.weight(1f))
                BasicText(String.format(Locale.US, "%.1f", book.launchMs / 1000.0), style = Pitwall.type.numM.copy(fontSize = 28.sp, color = c.text1))
                BasicText(" s", style = Pitwall.type.label.copy(color = c.text3))
            }
            Spacer(Modifier.height(8.dp))
        }
        // What's still to set, one dashed line each.
        class Unset(val label: String, val hint: String, val kind: Kind?, val open: (() -> Unit)?)
        val unset = Kind.entries.filter { it !in book.records }.map { Unset(it.label, unsetHint(it), it, null) } +
            (if (book.launchMs > 0) emptyList() else listOf(Unset(LAUNCH_LABEL, "Not set yet. Run the launch timer on an empty road.", null, onLaunch)))
        unset.forEach { u ->
            Row(
                Modifier.fillMaxWidth().dashed(c.bg4, 20.dp).clip(RoundedCornerShape(20.dp)).then(u.open?.let { Modifier.clickable(role = Role.Button, onClick = it) } ?: Modifier)
                    .padding(14.dp).semantics(mergeDescendants = true) {}.testTag("record-unset"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(30.dp)) { badge(c.bg4); if (u.kind == null) launchArt(c.text3) else art(u.kind, c.text3, c.text3) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    DataLabel(u.label)
                    BasicText(u.hint, style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text2))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** The launch timer runs to 60 km/h, whatever units the rest of the app shows. */
private const val LAUNCH_LABEL = "0–60 km/h"

private fun unsetHint(k: Kind) = when (k) {
    Kind.Smoothest -> "Not set yet. Needs a ride of ${Units.distText(RecordBook.SMOOTH_MIN_KM.toInt())} or more with the bike connected."
    else -> "Not set yet. Ride with the bike connected."
}

@Composable
private fun RecordCard(book: Book, r: Record, onClick: () -> Unit, modifier: Modifier) {
    val c = Pitwall.colors
    val (a, b) = RecordText.lines(book, r)
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).clickable(role = Role.Button, onClick = onClick)
            .padding(14.dp).semantics(mergeDescendants = true) {}.testTag("record-${r.kind.key}"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(Modifier.size(30.dp)) { badge(c.accent); art(r.kind, c.accent, c.text1) }
        DataLabel(r.kind.label)
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(RecordText.value(r.kind, r.best.value), style = Pitwall.type.numM.copy(fontSize = 34.sp, lineHeight = 36.sp, color = c.text1))
            Spacer(Modifier.width(4.dp))
            DataLabel(RecordText.unit(r.kind, r.best.value), Modifier.padding(bottom = 4.dp))
        }
        BasicText(listOfNotNull(a, b).joinToString("\n"), style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 16.sp, color = c.text2))
    }
}

private fun Modifier.dashed(color: Color, radius: androidx.compose.ui.unit.Dp) = drawBehind {
    drawRoundRect(color, cornerRadius = CornerRadius(radius.toPx()), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
}

/** The ring every record badge sits in. */
internal fun DrawScope.badge(ring: Color) {
    drawCircle(ring, radius = size.minDimension / 2 - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
}

private fun DrawScope.launchArt(ink: Color) {
    val u = size.width / 30f
    drawPath(Path().apply { moveTo(9 * u, 20 * u); cubicTo(13 * u, 20 * u, 15 * u, 10 * u, 21 * u, 10 * u) }, ink, style = Stroke(2 * u, cap = StrokeCap.Round))
}

/** A small drawing for each record, on a 30-unit square like the board's icons. */
internal fun DrawScope.art(k: Kind, accent: Color, ink: Color) {
    val u = size.width / 30f
    val s = Stroke(2 * u, cap = StrokeCap.Round)
    when (k) {
        Kind.TopSpeed -> {
            drawArc(ink, 180f, 180f, false, topLeft = Offset(8 * u, 12 * u), size = androidx.compose.ui.geometry.Size(14 * u, 14 * u), style = s)
            drawLine(accent, Offset(15 * u, 19 * u), Offset(19 * u, 14 * u), 2 * u, StrokeCap.Round)
        }
        Kind.Longest -> drawPath(Path().apply { moveTo(8 * u, 18 * u); cubicTo(11 * u, 12 * u, 14 * u, 20 * u, 17 * u, 15 * u); cubicTo(20 * u, 10 * u, 20 * u, 11 * u, 22 * u, 12 * u) }, ink, style = s)
        Kind.Day -> {
            drawPath(Path().apply { moveTo(11 * u, 21 * u); lineTo(11 * u, 10 * u); lineTo(17 * u, 10 * u); lineTo(17 * u, 21 * u) }, ink, style = Stroke(1.8f * u, cap = StrokeCap.Round))
            drawPath(Path().apply { moveTo(17 * u, 13 * u); lineTo(19.5f * u, 13 * u); lineTo(19.5f * u, 19 * u); cubicTo(19.5f * u, 21 * u, 22.5f * u, 21 * u, 22.5f * u, 19 * u); lineTo(22.5f * u, 12 * u); lineTo(20.5f * u, 10 * u) }, ink, style = Stroke(1.8f * u, cap = StrokeCap.Round))
        }
        Kind.Smoothest -> drawPath(Path().apply { moveTo(9 * u, 15 * u); cubicTo(11 * u, 12 * u, 13 * u, 12 * u, 15 * u, 15 * u); cubicTo(17 * u, 18 * u, 19 * u, 18 * u, 21 * u, 15 * u) }, ink, style = s)
        Kind.Month -> {
            drawRoundRect(ink, Offset(9 * u, 10 * u), androidx.compose.ui.geometry.Size(12 * u, 11 * u), CornerRadius(2 * u), style = Stroke(1.8f * u))
            drawLine(ink, Offset(9 * u, 14 * u), Offset(21 * u, 14 * u), 1.8f * u)
        }
        Kind.Streak -> {
            drawRect(ink, Offset(9 * u, 18 * u), androidx.compose.ui.geometry.Size(2 * u, 3 * u))
            drawRect(ink, Offset(14 * u, 14 * u), androidx.compose.ui.geometry.Size(2 * u, 7 * u))
            drawRect(ink, Offset(19 * u, 10 * u), androidx.compose.ui.geometry.Size(2 * u, 11 * u))
        }
    }
}

/** RECORD, on a ride that holds one. */
@Composable
fun RecordChip(modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    androidx.compose.foundation.layout.Box(modifier.clip(RoundedCornerShape(10.dp)).background(c.bg2).padding(horizontal = 8.dp, vertical = 3.dp).testTag("record-chip")) {
        BasicText("RECORD", style = Pitwall.type.label.copy(fontSize = 10.sp, letterSpacing = 0.8.sp, color = c.accent), maxLines = 1, softWrap = false)
    }
}

