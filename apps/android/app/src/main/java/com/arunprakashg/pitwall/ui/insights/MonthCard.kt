package com.arunprakashg.pitwall.ui.insights

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.arunprakashg.pitwall.data.BikeScope
import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.data.FuelPrice
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.designsystem.R
import com.arunprakashg.pitwall.share.Lockup
import com.arunprakashg.pitwall.share.SharedBike
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.logbook.RideFiles.CardStyle
import kotlinx.coroutines.flow.first
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** A month of one bike's riding, as it goes on the card. Null where the month has nothing to say. */
internal data class MonthFigures(
    val month: YearMonth,
    val km: Double,
    val rides: Int,
    /** The days of the month a ride started on. */
    val days: Set<Int>,
    val longestKm: Double,
    val seconds: Long,
    val kmpl: Double?,
    val topKmh: Int?,
    val fuelRs: Double?,
)

/** What goes on the card beyond the distance, the calendar and the four plain figures. Speed and money are the rider's to add. */
internal data class MonthCardOptions(
    val style: CardStyle = CardStyle.Night, val mileage: Boolean = true, val top: Boolean = false, val fuel: Boolean = false,
    /** Only a year has one. */
    val best: Boolean = true,
    val bike: Boolean = true,
)

/**
 * A month of riding as one picture. It carries no route, place or time of day, so it can't show where the rider
 * lives or when they are out; the calendar shows only which days were ridden.
 */
internal object MonthCard {
    /** How long last month's card is offered at the start of a new one. */
    private const val OFFER_DAYS = 7

    /** Any smaller and it can't be told whose it is. */
    private const val SMALLEST_BIKE = 180f

    /** The time now; a flow test sets it, to stand at the start of a month. */
    @Volatile var clock: () -> Long = System::currentTimeMillis

    fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    fun startOf(m: YearMonth) = m.atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun today(): LocalDate = day(clock())
    fun thisMonth(): YearMonth = YearMonth.from(today())
    fun name(m: YearMonth): String = m.month.getDisplayName(TextStyle.FULL, Locale.UK)

    /** The demo's rides never count: a shared card is about real riding. */
    fun counts(scope: BikeScope, r: Ride) = scope.own(r.bikeId) && r.origin != RideOrigin.DEMO

    private suspend fun rides(context: Context, m: YearMonth, scope: BikeScope): List<Ride> =
        PitwallDb.get(context).rides().finishedBetween(startOf(m), startOf(m.plusMonths(1))).filter { counts(scope, it) }

    /** The month's figures, or null when nothing was ridden in it. */
    suspend fun figures(context: Context, m: YearMonth, scope: BikeScope): MonthFigures? {
        val rides = rides(context, m, scope)
        if (rides.isEmpty()) return null
        val every = PitwallDb.get(context).rides().finished().first().filter { counts(scope, it) }
        return MonthFigures(
            month = m,
            km = rides.sumOf { it.distanceKm },
            rides = rides.size,
            days = rides.mapTo(HashSet()) { day(it.startMs).dayOfMonth },
            longestKm = rides.maxOf { it.distanceKm },
            seconds = rides.sumOf { it.durationS },
            kmpl = EconomyText.ofRides(rides),
            topKmh = rides.maxOf { it.maxSpeedKmh }.takeIf { it > 0 },
            fuelRs = fuel(context, rides, every, scope),
        )
    }

    /** What [rides] cost in fuel at today's price, with the mileage of [every] ride the bike has for those the gauge says nothing about. */
    suspend fun fuel(context: Context, rides: List<Ride>, every: List<Ride>, scope: BikeScope): Double? {
        val garage = PitwallDb.get(context).garage()
        val settings = Settings(context)
        val longRun = FuelCost.longRunKmpl(every, garage.fillUps().first().filter { scope.own(it.bikeId) })
        return FuelCost.rupees(rides, longRun, FuelPrice.current(settings, garage.lastPriced(settings.usualFuel).first()))?.takeIf { it >= 1 }
    }

    /** Last month, in the first week of a new one, until its card has been opened. December gives way to its year. */
    data class Ready(val month: YearMonth, val km: Double, val rides: Int)

    suspend fun ready(context: Context, scope: BikeScope): Ready? {
        val today = today()
        if (today.dayOfMonth > OFFER_DAYS || today.month == Month.JANUARY) return null
        val last = YearMonth.from(today).minusMonths(1)
        if (key(last, scope) in Settings(context).monthCardsOpened) return null
        val rides = rides(context, last, scope)
        return if (rides.isEmpty()) null else Ready(last, rides.sumOf { it.distanceKm }, rides.size)
    }

    fun opened(context: Context, m: YearMonth, scope: BikeScope) {
        val settings = Settings(context)
        // Only this month's are worth keeping; older ones are never offered again.
        settings.monthCardsOpened = settings.monthCardsOpened.filterTo(HashSet()) { it.startsWith("$m/") } + key(m, scope)
    }

    private fun key(m: YearMonth, scope: BikeScope) = "$m/${scope.active ?: 0}"

    /** A distance in the rider's unit: whole, or with one decimal while it is under ten. */
    fun distance(km: Double): String = Units.dist(km).let { d -> if (d < 9.95) String.format(Locale.US, "%.1f", d) else String.format(Locale.US, "%,.0f", d) }

    fun riding(s: Long): String = ((s + 30) / 60).let { m -> if (m < 60) "$m min" else "${m / 60} h %02d".format(Locale.US, m % 60) }

    /** The figures under the calendar, each with its label, in the order they are drawn. */
    fun tiles(f: MonthFigures, o: MonthCardOptions): List<Pair<String, String>> = buildList {
        add("${f.rides}" to if (f.rides == 1) "RIDE" else "RIDES")
        add("${f.days.size}" to if (f.days.size == 1) "DAY RIDDEN" else "DAYS RIDDEN")
        add("${distance(f.longestKm)} ${Units.distUnit}" to "LONGEST")
        add(riding(f.seconds) to "RIDING")
        if (o.mileage) f.kmpl?.let { add(EconomyText.value(it) to EconomyText.unit.uppercase(Locale.UK)) }
        addAll(extras(f.topKmh, f.fuelRs, o))
    }

    /** The two figures the rider has to ask for. */
    fun extras(topKmh: Int?, fuelRs: Double?, o: MonthCardOptions): List<Pair<String, String>> = buildList {
        if (o.top) topKmh?.let { add("${Units.speed(it)}" to "TOP ${Units.speedUnit.uppercase(Locale.UK)}") }
        if (o.fuel) fuelRs?.let { add("≈ ₹ %,.0f".format(Locale.US, it) to "FUEL") }
    }

    /** The card as a PNG in the cache, ready for a share intent. */
    suspend fun file(context: Context, f: MonthFigures, o: MonthCardOptions): File = save(context, "${f.month}", render(context, f, o))

    fun save(context: Context, name: String, card: Bitmap): File {
        val file = File(File(context.cacheDir, "exports").apply { mkdirs() }, "twistgrip-$name.png")
        file.outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }
        card.recycle()
        return file
    }

    /** A 1080×1350 card in the styles a shared ride has, drawn onto a bitmap so the preview is the picture that is shared. */
    suspend fun render(context: Context, f: MonthFigures, o: MonthCardOptions): Bitmap =
        draw(context, o, name(f.month), "${f.month.year}", distance(f.km)) {
            val gap = 12f
            val bottom = calendar(f.month, edge, 496f, (width - gap * 6) / 7, 66f, gap, 16f) { it in f.days }
            tiles(tiles(f, o), top = bottom + 38f, rowStep = 140f, size = 66f, labelSize = 26f)
        }

    /** What a month's card and a year's share: the head, the distance and the foot. [body] draws the calendar and the figures between them. */
    suspend fun draw(context: Context, o: MonthCardOptions, title: String, corner: String?, distance: String, body: CardPen.() -> Unit): Bitmap {
        val style = o.style
        val bike = SharedBike.of(context, null)
        val still = if (o.bike) bike.still(context) else null
        val bmp = Bitmap.createBitmap(CardPen.W, CardPen.H, Bitmap.Config.ARGB_8888)
        val face = runCatching { ResourcesCompat.getFont(context, R.font.archivo) }.getOrNull() ?: Typeface.DEFAULT_BOLD
        CardPen(Canvas(bmp), style, face).apply {
            canvas.drawColor(style.bg)
            Lockup.draw(canvas, context, face, edge, 58f, 52f, style.ink)
            corner?.let { canvas.drawText(it, CardPen.W - edge, 104f, label(style.ink2).apply { textAlign = Paint.Align.RIGHT }) }
            canvas.drawText(title, edge, 208f, paint(78f, style.ink, CardPen.HEADING, -0.015f))
            val big = paint(250f, accent, CardPen.NUMERALS)
            canvas.drawText(distance, edge - 4f, 430f, big)
            val unit = paint(60f, style.ink, CardPen.STRONG)
            val unitAt = edge + big.measureText(distance) + 14f
            canvas.drawText(Units.distUnit, unitAt, 430f, unit)
            // Parked on the calendar, in what the distance leaves free. A long one leaves less, never the other way round.
            val room = CardPen.W - edge - (unitAt + unit.measureText(Units.distUnit) + 34f)
            if (room >= SMALLEST_BIKE) still?.draw(canvas, right = CardPen.W - edge, floor = 474f, width = minOf(room, 420f))
            body()
            canvas.drawText(Lockup.ADDRESS.uppercase(Locale.UK), edge, 1308f, label(style.ink2))
            canvas.drawText(bike.name.uppercase(Locale.UK), CardPen.W - edge, 1308f, label(style.ink2).apply { textAlign = Paint.Align.RIGHT })
        }
        return bmp
    }
}

/** Draws the parts of a shared card in one style, with the app's font. */
internal class CardPen(val canvas: Canvas, val style: CardStyle, private val face: Typeface) {
    val edge = 80f
    /** Between the two edges. */
    val width = W - edge * 2
    val accent = if (style == CardStyle.Night || style == CardStyle.Heat) style.line[0] else style.ink
    private val ridden = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val idle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = this@CardPen.style.ink; alpha = 23 }

    fun paint(size: Float, color: Int, axes: String, tracking: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = face; textSize = size; this.color = color; fontVariationSettings = axes; letterSpacing = tracking
    }
    fun label(color: Int, size: Float = 26f) = paint(size, color, LABEL, 0.1f)

    /** A month of day cells, Monday first, with the ridden ones filled. Returns where it ends. */
    fun calendar(month: YearMonth, left: Float, top: Float, cellW: Float, cellH: Float, gap: Float, corner: Float, rode: (Int) -> Boolean): Float {
        val lead = month.atDay(1).dayOfWeek.value - 1
        var bottom = top
        for (d in 1..month.lengthOfMonth()) {
            val at = lead + d - 1
            val x = left + (at % 7) * (cellW + gap)
            val y = top + (at / 7) * (cellH + gap)
            canvas.drawRoundRect(x, y, x + cellW, y + cellH, corner, corner, if (rode(d)) ridden else idle)
            bottom = y + cellH
        }
        return bottom
    }

    /** Figures in rows of four, each over its label. */
    fun tiles(tiles: List<Pair<String, String>>, top: Float, rowStep: Float, size: Float, labelSize: Float) {
        val gap = 12f
        val colW = (width - gap * 3) / 4
        tiles.forEachIndexed { i, (value, name) ->
            val x = edge + (i % 4) * (colW + gap)
            val y = top + (i / 4) * rowStep
            // The last figure of a row may run on over the empty columns beside it; the others shrink to their own.
            val room = if (i == tiles.lastIndex) W - edge - x else colW
            val p = paint(size, style.ink, NUMERALS)
            p.measureText(value).let { if (it > room) p.textSize = size * room / it }
            canvas.drawText(value, x, y + size * 0.88f, p)
            canvas.drawText(name, x, y + size * 0.88f + labelSize * 1.54f, label(style.ink2, labelSize))
        }
    }

    // The app's own type roles, as axes of its one font.
    companion object {
        const val W = 1080
        const val H = 1350
        const val LABEL = "'wdth' 87, 'wght' 600"
        const val HEADING = "'wdth' 112, 'wght' 700"
        const val NUMERALS = "'wdth' 66, 'wght' 700"
        const val STRONG = "'wdth' 100, 'wght' 700"
    }
}
