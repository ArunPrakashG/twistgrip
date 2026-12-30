package com.arunprakashg.pitwall.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.LocalBarClearance
import com.arunprakashg.pitwall.ui.common.largeText
import java.text.NumberFormat
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/* What Insights and the pages behind its tiles are built from. */

internal val num = NumberFormat.getIntegerInstance(Locale.UK)

/** "31 min", "2 h 10 min". */
internal fun hm(s: Long): String = if (s < 3600) "${s / 60}\u00A0min" else "${s / 3600}\u00A0h ${(s % 3600) / 60}\u00A0min"

/** The same for a big number: "31" with "min", or "2 h 10" alone. */
internal fun hmBig(s: Long): Pair<String, String?> = if (s < 3600) "${s / 60}" to "min" else "${s / 3600}\u00A0h\u00A0%02d".format(Locale.US, (s % 3600) / 60) to null

internal fun hourLabel(h: Int) = Clock.minuteOfDay(h * 60)

/** An hour under a chart: "6 AM", "NOON", or "06". */
internal fun hourShort(h: Int): String = if (Clock.twentyFour) "%02d".format(Locale.US, h) else if (h == 12) "NOON" else Clock.minuteOfDay(h * 60)

/** One hour of the day, "7–8 AM", "11 AM–12 PM" or "07–08". */
internal fun hourSpan(h: Int): String {
    if (Clock.twentyFour) return "%02d–%02d".format(Locale.US, h, (h + 1) % 24)
    val from = Clock.minuteOfDay(h * 60); val to = Clock.minuteOfDay((h + 1) % 24 * 60)
    return if (from.takeLast(2) == to.takeLast(2)) "${from.dropLast(3)}–$to" else "$from–$to"
}

/** Metres of height, or feet for a rider who reads miles. */
internal fun height(m: Int) = num.format(if (Units.miles) Math.round(m * 3.28084) else m.toLong())
internal val heightUnit get() = if (Units.miles) "ft" else "m"

/** What a figure waits for, in a few words under its "--". */
internal fun Figure.NotYet.waits(): String = when (needs) {
    Need.MINUTES, Need.MINUTES_PLACED -> "After an hour of riding"
    Need.LONG_RIDES -> "After ${need - have} longer ${if (need - have == 1) "ride" else "rides"}"
    Need.COLD_STARTS -> "$have of $need cold starts"
    Need.KM_WITH_HEIGHT -> "After a longer ride with GPS"
    Need.RIDES_PAST_AN_HOUR -> "After ${need - have} more ${if (need - have == 1) "ride" else "rides"} past an hour"
    Need.GAUGE_POINTS -> "After more riding"
    Need.FUEL_MODEL -> "Can't be split on this bike"
    Need.EARLIER_KM -> "${Units.dist(have)} of ${Units.distText(need)} first"
    Need.EARLIER_MONTHS -> "After $need months"
    Need.THIS_MONTH -> "Not enough this month"
}

private val MONTH = DateTimeFormatter.ofPattern("MMM", Locale.UK)
internal fun shortMonth(m: YearMonth): String = MONTH.format(m)

/** The page all of Insights uses: the title and the month on one line, or on two at a large text size. */
@Composable
internal fun InsightScaffold(
    title: String, tag: String, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null, shown: ShownMonth? = null,
    trailing: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit,
) {
    val c = Pitwall.colors
    val large = largeText()
    Column(modifier.fillMaxSize().background(c.bg0).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).testTag(tag)) {
        val name: @Composable (Modifier) -> Unit = { BasicText(title, it.padding(start = 4.dp).semantics { heading() }, style = Pitwall.type.heading.copy(color = c.text1), maxLines = if (large) 2 else 1, overflow = TextOverflow.Ellipsis) }
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) Box(
                Modifier.size(width = 40.dp, height = 48.dp).clip(CircleShape).clickable(onClickLabel = "Back", role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = "Back", tint = c.text2) }
            if (large) Spacer(Modifier.weight(1f)) else name(Modifier.weight(1f))
            shown?.let { MonthPill(it) }
            trailing()
        }
        if (large) name(Modifier.fillMaxWidth().padding(bottom = 12.dp))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        Spacer(Modifier.height(32.dp + LocalBarClearance.current))
    }
}

/** The month on show, with an arrow to each side. It starts at the bike's first ride and ends at this month. */
@Composable
private fun MonthPill(shown: ShownMonth) {
    val c = Pitwall.colors
    val m = shown.insights.month
    val full = MonthCard.name(m) + if (m.year == YearMonth.now().year) "" else " ${m.year}"
    Row(Modifier.height(48.dp).clip(Shapes.pill).background(c.bg2).testTag("insight-month"), verticalAlignment = Alignment.CenterVertically) {
        @Composable fun step(icon: ImageVector, label: String, tag: String, on: Boolean, by: Int) = Box(
            Modifier.size(width = 40.dp, height = 48.dp).clickable(enabled = on, onClickLabel = label, role = Role.Button) { InsightMonths.back += by }.testTag(tag),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = label, tint = if (on) c.text2 else c.bg4, modifier = Modifier.size(24.dp)) }
        step(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Month before", "month-back", m > shown.first, 1)
        BasicText(
            shortMonth(m) + if (m.year == YearMonth.now().year) "" else " ${m.year % 100}",
            Modifier.semantics { contentDescription = full }.testTag("month-name"),
            style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, lineHeight = 20.sp, color = c.text1), maxLines = 1, softWrap = false,
        )
        step(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Month after", "month-next", InsightMonths.back > 0, -1)
    }
}

/** A page behind a tile: it waits for the month's figures, and says so when the month has no rides. */
@Composable
internal fun InsightDetail(title: String, tag: String, onBack: () -> Unit, modifier: Modifier, content: @Composable ColumnScope.(MonthInsights, Insights) -> Unit) {
    val shown = rememberMonthInsights()
    InsightScaffold(title, tag, modifier, onBack, shown) {
        val d = shown?.insights?.data
        when {
            d == null -> { LoadingBlock(260.dp); LoadingBlock(160.dp) }
            d.rides == 0 -> InsightCard { Quiet("No rides in ${MonthCard.name(shown.insights.month)}.") }
            else -> content(shown.insights, d)
        }
    }
}

@Composable
internal fun InsightCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(Shapes.card).background(Pitwall.colors.bg1).padding(16.dp), content = content)

/** A label over a group of cards, with a note at its end. */
@Composable
internal fun GroupLabel(text: String, note: String? = null) = Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    DataLabel(text, Modifier.weight(1f).semantics { heading() })
    note?.let { BasicText(it, style = small()) }
}

@Composable
internal fun small(color: Color = Pitwall.colors.text3) = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 16.sp, color = color)

@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier) = BasicText(text, modifier, style = Pitwall.type.callout.copy(color = Pitwall.colors.text2))

/** A line inside a card, between two of its parts. */
@Composable
internal fun CardLine(gap: Int = 14) = Box(Modifier.fillMaxWidth().padding(vertical = gap.dp).height(1.dp).background(Pitwall.colors.text1.copy(alpha = 0.08f)))

/** A number with its unit small beside it, on one baseline. */
@Composable
internal fun Figures(value: String, unit: String?, modifier: Modifier = Modifier, size: Int = 32, color: Color = Pitwall.colors.text1, unitSize: Int = 13) = Row(modifier) {
    BasicText(value, Modifier.alignByBaseline(), style = Pitwall.type.numL.copy(fontSize = size.sp, lineHeight = (size * 1.08f).sp, color = color), maxLines = 1, softWrap = false)
    if (unit != null) BasicText(unit, Modifier.alignByBaseline().padding(start = 4.dp), style = Pitwall.type.callout.copy(fontSize = unitSize.sp, lineHeight = (unitSize + 4).sp, color = Pitwall.colors.text2))
}

/** A labelled number, the way each page opens. [said] is what a screen reader says for the number. */
@Composable
internal fun Stat(label: String, value: String, unit: String?, modifier: Modifier = Modifier, size: Int = 40, color: Color = Pitwall.colors.text1, said: String? = null, end: Boolean = false) =
    Column(
        modifier.semantics(mergeDescendants = true) { said?.let { contentDescription = "$label. $it" } },
        horizontalAlignment = if (end) Alignment.End else Alignment.Start,
    ) {
        DataLabel(label)
        Spacer(Modifier.height(2.dp))
        Figures(value, unit, size = size, color = color)
    }

/** Two labelled numbers at the two ends of a card, or one under the other at a large text size. */
@Composable
internal fun Pair2(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier, Boolean) -> Unit) {
    if (largeText()) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { first(Modifier); second(Modifier, false) }
    else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { first(Modifier.weight(1f, fill = false)); Spacer(Modifier.width(12.dp)); second(Modifier, true) }
}

internal class Fact(val label: String, val value: String, val unit: String? = null, val sub: String? = null)

/** Up to three numbers side by side with a line between them, or as rows at a large text size. */
@Composable
internal fun Facts(facts: List<Fact>, modifier: Modifier = Modifier, numberFirst: Boolean = false, stack: Boolean = largeText()) {
    val c = Pitwall.colors
    if (stack) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            facts.forEach { f ->
                Column(Modifier.semantics(mergeDescendants = true) {}) { DataLabel(f.label); Figures(f.value, f.unit, size = 24); f.sub?.let { BasicText(it, style = small()) } }
            }
        }
        return
    }
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        facts.forEachIndexed { i, f ->
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(c.text1.copy(alpha = 0.08f)))
            Column(Modifier.weight(1f).padding(horizontal = 4.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                val label = @Composable { BasicText(f.label.uppercase(Locale.UK), style = Pitwall.type.label.copy(color = c.text3, textAlign = TextAlign.Center)) }
                if (!numberFirst) label()
                Figures(f.value, f.unit, size = 24)
                if (numberFirst) label()
                f.sub?.let { BasicText(it, style = small().copy(textAlign = TextAlign.Center)) }
            }
        }
    }
}

/** This month against the usual one, beside a tile's label. */
internal class Delta(val text: String, val up: Boolean, val good: Boolean = false, val said: String)

/**
 * One figure with its own small chart. [value] is null when there is nothing to show, with [foot] saying why, and empty
 * while it is still being worked out. [said] is the figure as a screen reader says it.
 */
internal class Tile(
    val label: String, val tag: String, val value: String?, val unit: String? = null, val delta: Delta? = null, val note: String? = null,
    val said: String? = null, val foot: String? = null, val wide: Boolean = false, val onClick: (() -> Unit)? = null, val chart: @Composable () -> Unit = {},
)

/** Tiles two to a row; one that is wide, or left over, takes the row. One to a row at a large text size. */
@Composable
internal fun Tiles(tiles: List<Tile>) {
    val one = largeText()
    val rows = ArrayList<List<Tile>>()
    for (t in tiles) {
        val last = rows.lastOrNull()
        if (!one && !t.wide && last?.size == 1 && !last[0].wide) rows[rows.lastIndex] = last + t else rows += listOf(t)
    }
    for (row in rows) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        row.forEach { TileCard(it, Modifier.weight(1f).fillMaxHeight()) }
    }
}

/** The whole tile in one breath: what it is, the figure, how it compares. */
private fun Tile.spoken(): String =
    listOfNotNull(label, said ?: when (value) { null -> "No figure yet"; "" -> null; else -> listOfNotNull(value, unit).joinToString(" ") }, note, delta?.said, foot).joinToString(". ")

@Composable
private fun TileCard(t: Tile, modifier: Modifier) {
    val c = Pitwall.colors
    Column(
        modifier.heightIn(min = 150.dp).clip(Shapes.card).background(c.bg1)
            .let { m -> t.onClick?.let { m.clickable(role = Role.Button, onClickLabel = "Open", onClick = it) } ?: m }
            .semantics(mergeDescendants = true) { contentDescription = t.spoken() }
            .padding(14.dp).testTag(t.tag),
    ) {
        // As tall with a change beside the label as without, so the numbers of two tiles stay level.
        Row(Modifier.fillMaxWidth().heightIn(min = with(LocalDensity.current) { 18.sp.toDp() }), verticalAlignment = Alignment.CenterVertically) {
            DataLabel(t.label, Modifier.weight(1f))
            t.delta?.let { d ->
                BasicText(
                    "${if (d.up) "▲" else "▼"} ${d.text}", Modifier.padding(start = 4.dp),
                    style = small(if (d.good) c.accent else c.text3), maxLines = 1, softWrap = false,
                )
            }
            t.note?.let { BasicText(it, Modifier.padding(start = 4.dp), style = small()) }
        }
        Spacer(Modifier.height(4.dp))
        Figures(t.value ?: "--", t.unit.takeIf { t.value != null }, color = if (t.value == null) c.text4 else c.text1)
        Spacer(Modifier.height(12.dp).weight(1f))
        t.chart()
        t.foot?.let { BasicText(it, Modifier.padding(top = 6.dp), style = small()) }
    }
}

/** A coloured dot and what it stands for. */
@Composable
internal fun Key(text: String, color: Color) = Row(verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(8.dp).clip(CircleShape).background(color))
    Spacer(Modifier.width(6.dp))
    BasicText(text, style = small(Pitwall.colors.text2))
}

/** A bar from 0 to 1, with a tick where it stood before. */
@Composable
internal fun Meter(share: Float, modifier: Modifier = Modifier, color: Color = Pitwall.colors.text2, tick: Float? = null) {
    val c = Pitwall.colors
    androidx.compose.foundation.Canvas(modifier.height(16.dp)) {
        val h = 8.dp.toPx(); val y = (size.height - h) / 2; val r = androidx.compose.ui.geometry.CornerRadius(h / 2)
        fun bar(w: Float, tone: Color) = drawRoundRect(tone, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Size(w, h), r)
        bar(size.width, c.bg3)
        if (share > 0) bar((size.width * share.coerceAtMost(1f)).coerceAtLeast(h), color)
        if (tick != null) {
            val x = (size.width * tick).coerceIn(1.dp.toPx(), size.width - 1.dp.toPx())
            drawLine(c.text1, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), 2.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}
