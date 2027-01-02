package com.arunprakashg.pitwall.ui.insights

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import com.arunprakashg.pitwall.data.BikeScope
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.ui.common.EconomyText
import kotlinx.coroutines.flow.first
import java.io.File
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** A year of one bike's riding, as it goes on the card. Null where the year has nothing to say. */
internal data class YearFigures(
    val year: Int,
    val km: Double,
    val rides: Int,
    /** The days a ride started on. */
    val days: Set<LocalDate>,
    val longestDayKm: Double,
    val seconds: Long,
    val kmpl: Double?,
    /** The month with the most distance, once there are two to choose from. */
    val best: Month?,
    val topKmh: Int?,
    val fuelRs: Double?,
    /** The first ride there is, when it came after January: the empty months before it are not months off the bike. */
    val since: LocalDate?,
    /** The year isn't over yet. */
    val soFar: Boolean,
) {
    /** What the corner of the card says about the part of the year it covers; null for a whole one. */
    val covers: String? = listOfNotNull(since?.let { "Since ${it.format(DAY)}" }, if (soFar) "So far" else null).joinToString(" · ").ifEmpty { null }

    private companion object { val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.UK) }
}

/** A year of riding as one picture: the month's card with twelve small calendars. It gives away as little: no route, place or time of day. */
internal object YearCard {
    /** The first day of December the year so far is offered on. */
    private const val EARLY_FROM = 25

    private suspend fun rides(context: Context, year: Int, scope: BikeScope): List<Ride> = PitwallDb.get(context).rides()
        .finishedBetween(MonthCard.startOf(YearMonth.of(year, 1)), MonthCard.startOf(YearMonth.of(year + 1, 1))).filter { MonthCard.counts(scope, it) }

    /** The year a card is about: all through January the one that just ended, if it was ridden. */
    suspend fun current(context: Context, scope: BikeScope): Int {
        val today = MonthCard.today()
        return if (today.month == Month.JANUARY && rides(context, today.year - 1, scope).isNotEmpty()) today.year - 1 else today.year
    }

    /** The year's figures, or null when nothing was ridden in it. */
    suspend fun figures(context: Context, year: Int, scope: BikeScope): YearFigures? {
        val rides = rides(context, year, scope)
        if (rides.isEmpty()) return null
        val every = PitwallDb.get(context).rides().finished().first().filter { MonthCard.counts(scope, it) }
        val byDay = rides.groupBy { MonthCard.day(it.startMs) }.mapValues { (_, r) -> r.sumOf { it.distanceKm } }
        val byMonth = byDay.entries.groupBy({ it.key.month }, { it.value }).mapValues { it.value.sum() }
        val first = MonthCard.day(every.minOf { it.startMs })
        return YearFigures(
            year = year,
            km = rides.sumOf { it.distanceKm },
            rides = rides.size,
            days = byDay.keys,
            longestDayKm = byDay.values.max(),
            seconds = rides.sumOf { it.durationS },
            kmpl = EconomyText.ofRides(rides),
            best = byMonth.takeIf { it.size > 1 }?.maxBy { it.value }?.key,
            topKmh = rides.maxOf { it.maxSpeedKmh }.takeIf { it > 0 },
            fuelRs = MonthCard.fuel(context, rides, every, scope),
            since = first.takeIf { it.year == year && it.month > Month.JANUARY },
            soFar = MonthCard.today().year == year,
        )
    }

    /** The year as Insights offers it: so far in the last week of December, whole through January, each until it has been opened. */
    data class Ready(val year: Int, val km: Double, val rides: Int, val soFar: Boolean)

    suspend fun ready(context: Context, scope: BikeScope): Ready? {
        val today = MonthCard.today()
        val soFar = today.month == Month.DECEMBER && today.dayOfMonth >= EARLY_FROM
        if (!soFar && today.month != Month.JANUARY) return null
        val year = if (soFar) today.year else today.year - 1
        if (key(year, soFar, scope) in Settings(context).yearCardsOpened) return null
        val rides = rides(context, year, scope)
        return if (rides.isEmpty()) null else Ready(year, rides.sumOf { it.distanceKm }, rides.size, soFar)
    }

    /** Seeing the year so far doesn't count as seeing the finished one. */
    fun opened(context: Context, year: Int, scope: BikeScope) {
        val settings = Settings(context)
        val soFar = MonthCard.today().year == year
        settings.yearCardsOpened = settings.yearCardsOpened.filterTo(HashSet()) { it.startsWith(prefix(year, soFar)) } + key(year, soFar, scope)
    }

    private fun prefix(year: Int, soFar: Boolean) = if (soFar) "$year so far/" else "$year/"
    private fun key(year: Int, soFar: Boolean, scope: BikeScope) = prefix(year, soFar) + (scope.active ?: 0)

    fun shortName(m: Month): String = m.getDisplayName(TextStyle.SHORT, Locale.UK).take(3)

    /** Whole hours once there are enough of them for the minutes not to matter. */
    private fun riding(s: Long) = if (s < 10 * 3600) MonthCard.riding(s) else String.format(Locale.US, "%,d h", (s + 1800) / 3600)

    /** The figures under the calendars, each with its label, in the order they are drawn. */
    fun tiles(f: YearFigures, o: MonthCardOptions): List<Pair<String, String>> = buildList {
        add(String.format(Locale.US, "%,d", f.rides) to if (f.rides == 1) "RIDE" else "RIDES")
        add("${f.days.size}" to if (f.days.size == 1) "DAY RIDDEN" else "DAYS RIDDEN")
        add("${MonthCard.distance(f.longestDayKm)} ${Units.distUnit}" to "LONGEST DAY")
        add(riding(f.seconds) to "RIDING")
        if (o.mileage) f.kmpl?.let { add(EconomyText.value(it) to EconomyText.unit.uppercase(Locale.UK)) }
        if (o.best) f.best?.let { add(shortName(it) to "BEST MONTH") }
        addAll(MonthCard.extras(f.topKmh, f.fuelRs, o))
    }

    /** The card as a PNG in the cache, ready for a share intent. */
    suspend fun file(context: Context, f: YearFigures, o: MonthCardOptions): File = MonthCard.save(context, "${f.year}", render(context, f, o))

    /** Drawn as the month's card is, at the same size and in the same styles. */
    suspend fun render(context: Context, f: YearFigures, o: MonthCardOptions): Bitmap =
        MonthCard.draw(context, o, "${f.year}", f.covers?.uppercase(Locale.UK), MonthCard.distance(f.km)) {
            val between = 36f; val gap = 5f; val cellH = 17f
            val monthW = (width - between * 3) / 4
            val cellW = (monthW - gap * 6) / 7
            for (month in Month.entries) {
                val i = month.ordinal
                val left = edge + (i % 4) * (monthW + between)
                val top = 480f + (i / 4) * 184f
                canvas.drawText(shortName(month).uppercase(Locale.UK), left, top + 21f, label(style.ink2, 22f))
                val ym = YearMonth.of(f.year, month)
                calendar(ym, left, top + 34f, cellW, cellH, gap, 5f) { ym.atDay(it) in f.days }
            }
            tiles(tiles(f, o), top = 1034f, rowStep = 118f, size = 60f, labelSize = 23f)
        }
}
