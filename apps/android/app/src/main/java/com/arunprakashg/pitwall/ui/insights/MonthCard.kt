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
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.logbook.RideFiles.CardStyle
import kotlinx.coroutines.flow.first
import java.io.File
import java.time.Instant
import java.time.LocalDate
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
internal data class MonthCardOptions(val style: CardStyle = CardStyle.Night, val mileage: Boolean = true, val top: Boolean = false, val fuel: Boolean = false)

/**
 * A month of riding as one picture. It carries no route, place or time of day, so it can't show where the rider
 * lives or when they are out; the calendar shows only which days were ridden.
 */
internal object MonthCard {
    /** How long last month's card is offered at the start of a new one. */
    private const val OFFER_DAYS = 7

    /** The time now; a flow test sets it, to stand at the start of a month. */
    @Volatile var clock: () -> Long = System::currentTimeMillis

    private fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    private fun startOf(m: YearMonth) = m.atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun thisMonth(): YearMonth = YearMonth.from(day(clock()))
    fun name(m: YearMonth): String = m.month.getDisplayName(TextStyle.FULL, Locale.UK)

    /** The demo's rides never count: a shared card is about real riding. */
    fun counts(scope: BikeScope, r: Ride) = scope.own(r.bikeId) && r.origin != RideOrigin.DEMO

    private suspend fun rides(context: Context, m: YearMonth, scope: BikeScope): List<Ride> =
        PitwallDb.get(context).rides().finishedBetween(startOf(m), startOf(m.plusMonths(1))).filter { counts(scope, it) }

    /** The month's figures, or null when nothing was ridden in it. */
    suspend fun figures(context: Context, m: YearMonth, scope: BikeScope): MonthFigures? {
        val rides = rides(context, m, scope)
        if (rides.isEmpty()) return null
        val db = PitwallDb.get(context)
        val settings = Settings(context)
        val fills = db.garage().fillUps().first().filter { scope.own(it.bikeId) }
        val longRun = FuelCost.longRunKmpl(db.rides().finished().first().filter { counts(scope, it) }, fills)
        val price = FuelPrice.current(settings, db.garage().lastPriced(settings.usualFuel).first())
        return MonthFigures(
            month = m,
            km = rides.sumOf { it.distanceKm },
            rides = rides.size,
            days = rides.mapTo(HashSet()) { day(it.startMs).dayOfMonth },
            longestKm = rides.maxOf { it.distanceKm },
            seconds = rides.sumOf { it.durationS },
            kmpl = EconomyText.ofRides(rides),
            topKmh = rides.maxOf { it.maxSpeedKmh }.takeIf { it > 0 },
            fuelRs = FuelCost.rupees(rides, longRun, price)?.takeIf { it >= 1 },
        )
    }

    /** Last month, in the first week of a new one, until its card has been opened. */
    data class Ready(val month: YearMonth, val km: Double, val rides: Int)

    suspend fun ready(context: Context, scope: BikeScope): Ready? {
        val today = day(clock())
        if (today.dayOfMonth > OFFER_DAYS) return null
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

    private fun riding(s: Long): String = ((s + 30) / 60).let { m -> if (m < 60) "$m min" else "${m / 60} h %02d".format(Locale.US, m % 60) }

    /** The figures under the calendar, each with its label, in the order they are drawn. */
    fun tiles(f: MonthFigures, o: MonthCardOptions): List<Pair<String, String>> = buildList {
        add("${f.rides}" to if (f.rides == 1) "RIDE" else "RIDES")
        add("${f.days.size}" to if (f.days.size == 1) "DAY RIDDEN" else "DAYS RIDDEN")
        add("${distance(f.longestKm)} ${Units.distUnit}" to "LONGEST")
        add(riding(f.seconds) to "RIDING")
        if (o.mileage) f.kmpl?.let { add(EconomyText.value(it) to EconomyText.unit.uppercase(Locale.UK)) }
        if (o.top) f.topKmh?.let { add("${Units.speed(it)}" to "TOP ${Units.speedUnit.uppercase(Locale.UK)}") }
        if (o.fuel) f.fuelRs?.let { add("≈ ₹ %,.0f".format(Locale.US, it) to "FUEL") }
    }

    /** The card as a PNG in the cache, ready for a share intent. */
    fun file(context: Context, f: MonthFigures, o: MonthCardOptions): File {
        val bmp = render(context, f, o)
        val file = File(File(context.cacheDir, "exports").apply { mkdirs() }, "twistgrip-${f.month}.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return file
    }

    /** A 1080×1350 card in the styles a shared ride has, drawn onto a bitmap so the preview is the picture that is shared. */
    fun render(context: Context, f: MonthFigures, o: MonthCardOptions): Bitmap {
        val w = 1080; val h = 1350; val edge = 80f
        val st = o.style
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawColor(st.bg)
        val face = runCatching { ResourcesCompat.getFont(context, R.font.archivo) }.getOrNull() ?: Typeface.DEFAULT_BOLD
        val accent = if (st == CardStyle.Night || st == CardStyle.Heat) st.line[0] else st.ink

        fun paint(size: Float, color: Int, axes: String, tracking: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = face; textSize = size; this.color = color; fontVariationSettings = axes; letterSpacing = tracking
        }
        fun label(color: Int, size: Float = 26f) = paint(size, color, LABEL, 0.1f)

        cv.drawText("TWISTGRIP", edge, 104f, label(accent))
        cv.drawText("${f.month.year}", w - edge, 104f, label(st.ink2).apply { textAlign = Paint.Align.RIGHT })
        cv.drawText(name(f.month), edge, 208f, paint(78f, st.ink, HEADING, -0.015f))
        val big = distance(f.km)
        val bigPaint = paint(250f, accent, NUMERALS)
        cv.drawText(big, edge - 4f, 430f, bigPaint)
        cv.drawText(Units.distUnit, edge + bigPaint.measureText(big) + 14f, 430f, paint(60f, st.ink, STRONG))

        // The month as a calendar, Monday first, with the ridden days filled.
        val gap = 12f; val cellH = 66f
        val cellW = (w - edge * 2 - gap * 6) / 7
        val lead = f.month.atDay(1).dayOfWeek.value - 1
        val ridden = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        val idle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = st.ink; alpha = 23 }
        var bottom = GRID_TOP
        for (d in 1..f.month.lengthOfMonth()) {
            val at = lead + d - 1
            val x = edge + (at % 7) * (cellW + gap)
            val y = GRID_TOP + (at / 7) * (cellH + gap)
            cv.drawRoundRect(x, y, x + cellW, y + cellH, 16f, 16f, if (d in f.days) ridden else idle)
            bottom = y + cellH
        }

        val colW = (w - edge * 2 - gap * 3) / 4
        val tiles = tiles(f, o)
        tiles.forEachIndexed { i, (value, name) ->
            val x = edge + (i % 4) * (colW + gap)
            val y = bottom + 38f + (i / 4) * 140f
            // The last figure of a row may run on over the empty columns beside it; the others shrink to their own.
            val room = if (i == tiles.lastIndex) w - edge - x else colW
            val p = paint(66f, st.ink, NUMERALS)
            p.measureText(value).let { if (it > room) p.textSize = 66f * room / it }
            cv.drawText(value, x, y + 58f, p)
            cv.drawText(name, x, y + 98f, label(st.ink2))
        }
        cv.drawText("TWISTGRIP.ARUNPRAKASHG.COM", edge, 1308f, label(st.ink2))
        return bmp
    }

    private const val GRID_TOP = 496f

    // The app's own type roles, as axes of its one font.
    private const val LABEL = "'wdth' 87, 'wght' 600"
    private const val HEADING = "'wdth' 112, 'wght' 700"
    private const val NUMERALS = "'wdth' 66, 'wght' 700"
    private const val STRONG = "'wdth' 100, 'wght' 700"
}
