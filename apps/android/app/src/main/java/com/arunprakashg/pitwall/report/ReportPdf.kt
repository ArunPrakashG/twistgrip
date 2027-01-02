package com.arunprakashg.pitwall.report

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.res.ResourcesCompat
import com.arunprakashg.pitwall.designsystem.R
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.documents.DocumentReminders
import com.arunprakashg.pitwall.share.Lockup
import com.arunprakashg.pitwall.share.SharedBike
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.common.EconomyText
import java.io.OutputStream
import java.time.LocalDate
import java.util.Locale

/** Who a figure comes from: the bike itself, or what the owner typed. */
private enum class From(val label: String, val fill: Int, val ink: Int) {
    Bike("Bike", 0xFFE4F2B8.toInt(), 0xFF34470A.toInt()), Owner("Owner", 0xFFE8E8EC.toInt(), 0xFF3A3D45.toInt()),
}

/**
 * The history report as A4 pages, black on white so it prints well. The same pages go into the PDF and onto the screen.
 * Each has the app's name and address at its foot.
 */
internal class ReportPdf(
    context: Context, h: BikeHistory, pick: ReportChoice, val made: LocalDate,
    /** The bike as it is painted in the app, [painted] when the owner did that. */
    bike: SharedBike.Still? = null, painted: Boolean = false,
) {
    private val face: Typeface = runCatching { ResourcesCompat.getFont(context, R.font.archivo) }.getOrNull() ?: Typeface.DEFAULT
    private val pages = ArrayList<MutableList<(Canvas) -> Unit>>().apply { add(ArrayList()) }
    private var y = MARGIN

    val pageCount: Int get() = pages.size

    init {
        val title = paint(25f, INK, "'wdth' 112, 'wght' 700")
        draw { Lockup.draw(it, context, face, MARGIN, MARGIN - 10f, 19f, INK) }
        y += 26f
        text("TVS ${h.bike}", MARGIN, y + 22f, title)
        text("History report · made ${DocumentReminders.date(made)}", MARGIN, y + 42f, paint(11.5f, INK, BODY))
        y += 46f
        if (pick.name && h.owner.isNotEmpty()) { text("Owner: ${h.owner}", MARGIN, y + 13f, paint(11.5f, INK, BODY)); y += 18f }

        bike?.let { portrait(it, painted) }

        if (pick.odometer && h.readings.isNotEmpty()) odometer(h)
        if (pick.services && h.services.isNotEmpty()) {
            section("SERVICES")
            h.services.forEach { s -> row(DocumentReminders.date(s.day) + (s.km?.let { ", at ${dist(it)}" } ?: ""), s.what, From.Owner) }
        }
        if (pick.economy && h.kmpl != null) {
            section("FUEL ECONOMY")
            row("Average over ${dist(h.kmplOverKm)}", EconomyText.text(h.kmpl), From.Owner)
        }
        if (pick.spending && h.spending.isNotEmpty()) {
            section("TYRES, REPAIRS AND PARTS")
            h.spending.forEach { e -> row("${DocumentReminders.date(e.paidOn)}, ${e.note ?: e.what.label}", CostText.rs(e.amountRs), From.Owner) }
        }
        closing()
        pages.forEachIndexed { i, p ->
            val name = paint(9f, INK, STRONG)
            val soft = paint(9f, SOFT, BODY)
            val at = paint(9f, SOFT, BODY).apply { textAlign = Paint.Align.RIGHT }
            p += { cv ->
                Lockup.icon(cv, context, MARGIN, HEIGHT - 37f, 14f)
                cv.drawText("Twistgrip", MARGIN + 20f, HEIGHT - 26.5f, name)
                cv.drawText(Lockup.ADDRESS, MARGIN + 26f + name.measureText("Twistgrip"), HEIGHT - 26.5f, soft)
                cv.drawText("Page ${i + 1} of ${pages.size}", WIDTH - MARGIN, HEIGHT - 26.5f, at)
            }
        }
    }

    /** The bike, marked as the owner's word: a buyer mustn't take it for proof of the real paint. */
    private fun portrait(bike: SharedBike.Still, painted: Boolean) {
        val width = 250f
        val floor = y + 14f + bike.height(width)
        draw { bike.draw(it, right = (WIDTH + width) / 2, floor = floor, width = width) }
        y = floor + 16f
        val says = if (painted) "As the owner painted it in Twistgrip" else "A drawing of this model, not a photo of this bike"
        val p = paint(10f, SOFT, BODY)
        val wide = p.measureText(says) + if (painted) 7f + markWidth(From.Owner) else 0f
        val x = (WIDTH - wide) / 2
        text(says, x, y + 11f, p)
        if (painted) mark(From.Owner, x + p.measureText(says) + 7f, y)
        y += 15f
    }

    private fun odometer(h: BikeHistory) {
        section("ODOMETER")
        val r = h.readings
        val first = r.first(); val last = r.last()
        if (last.atMs > first.atMs && r.maxOf { it.km } > r.minOf { it.km }) {
            val top = y + 18f; val bottom = top + 104f
            val low = r.minOf { it.km }; val high = r.maxOf { it.km }
            fun px(p: Reading) = MARGIN + (p.atMs - first.atMs).toFloat() / (last.atMs - first.atMs) * (WIDTH - MARGIN * 2)
            fun py(p: Reading) = bottom - 4f - ((p.km - low) / (high - low)).toFloat() * (bottom - top - 8f)
            val line = Path().apply { r.forEachIndexed { i, p -> if (i == 0) moveTo(px(p), py(p)) else lineTo(px(p), py(p)) } }
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.2f; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND; color = LINE }
            draw { it.drawPath(line, stroke) }
            text(whole(last.km), WIDTH - MARGIN, py(last) - 7f, paint(10f, INK, STRONG).apply { textAlign = Paint.Align.RIGHT })
            rule(bottom)
            text(DocumentReminders.date(first.day), MARGIN, bottom + 13f, paint(9.5f, SOFT, BODY))
            text(DocumentReminders.date(last.day), WIDTH - MARGIN, bottom + 13f, paint(9.5f, SOFT, BODY).apply { textAlign = Paint.Align.RIGHT })
            y = bottom + 20f
        }
        row("First reading, ${DocumentReminders.date(first.day)}", dist(first.km), From.Bike)
        row("Last reading, ${DocumentReminders.date(last.day)}", dist(last.km), From.Bike)
        val gap = h.longestGapDays
        row("Longest gap between readings", if (gap == 1L) "1 day" else "$gap days", From.Bike)
        h.drops.forEach { row("The reading went down on ${DocumentReminders.date(it.day)}", "to ${dist(it.km)}", From.Bike) }
    }

    /** What the marks mean, and what this isn't. */
    private fun closing() {
        room(92f)
        y += 24f
        listOf(From.Bike to "read from the bike over Bluetooth.", From.Owner to "typed in by the owner, not checked.").forEach { (from, says) ->
            val w = mark(from, MARGIN, y)
            text(says, MARGIN + w + 6f, y + 11f, paint(10.5f, SOFT, BODY))
            y += 19f
        }
        y += 10f
        listOf("Made with Twistgrip, which is not made by or affiliated with TVS.", "This is not an official service record.").forEach {
            text(it, MARGIN, y + 11f, paint(10.5f, SOFT, BODY))
            y += 15f
        }
    }

    private fun section(name: String) {
        room(70f)   // never a heading alone at the foot of a page
        y += 26f
        text(name, MARGIN, y + 9f, paint(9.5f, SOFT, LABEL, 0.1f))
        y += 18f
    }

    private fun row(what: String, value: String, from: From) {
        room(ROW)
        rule(y)
        val style = paint(11.5f, INK, BODY)
        val strong = paint(11.5f, INK, STRONG).apply { textAlign = Paint.Align.RIGHT }
        val markW = markWidth(from)
        val right = WIDTH - MARGIN - markW - 8f
        // The words on the left give way first; a long note is cut, and never runs into the mark beside it.
        val v = fit(value, strong, (WIDTH - MARGIN * 2) * 0.5f)
        text(fit(what, style, right - strong.measureText(v) - 12f - MARGIN), MARGIN, y + 17f, style)
        text(v, right, y + 17f, strong)
        mark(from, WIDTH - MARGIN - markW, y + 6f)
        y += ROW
    }

    private fun markWidth(from: From) = paint(9.5f, from.ink, STRONG).measureText(from.label) + 12f

    private fun mark(from: From, x: Float, top: Float): Float {
        val w = markWidth(from)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = from.fill }
        draw { it.drawRoundRect(x, top, x + w, top + 15f, 3f, 3f, fill) }
        text(from.label, x + 6f, top + 11f, paint(9.5f, from.ink, STRONG))
        return w
    }

    private fun fit(s: String, p: Paint, width: Float): String {
        if (p.measureText(s) <= width) return s
        val n = p.breakText(s, true, width - p.measureText("…"), null)
        return s.take(n).trimEnd() + "…"
    }

    private fun room(height: Float) {
        if (y + height <= HEIGHT - MARGIN) return
        pages.add(ArrayList())
        y = MARGIN
    }

    private fun draw(what: (Canvas) -> Unit) { pages.last() += what }
    private fun text(s: String, x: Float, base: Float, p: Paint) = draw { it.drawText(s, x, base, p) }
    private fun rule(at: Float) {
        val p = Paint().apply { color = RULE; strokeWidth = 0.8f }
        draw { it.drawLine(MARGIN, at, WIDTH - MARGIN, at, p) }
    }

    /** At a few points high, letters set to whole pixels run into each other. Joined letters can't be searched for in the PDF. */
    private fun paint(size: Float, ink: Int, axes: String, tracking: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
        typeface = face; textSize = size; color = ink; fontVariationSettings = axes; letterSpacing = tracking
        hinting = Paint.HINTING_OFF; fontFeatureSettings = "'liga' 0"
    }

    private fun whole(km: Double) = String.format(Locale.US, "%,.0f", Units.dist(km))
    private fun dist(km: Double) = "${whole(km)} ${Units.distUnit}"

    fun write(out: OutputStream) {
        val pdf = PdfDocument()
        try {
            pages.forEachIndexed { i, ops ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(WIDTH.toInt(), HEIGHT.toInt(), i + 1).create())
                ops.forEach { it(page.canvas) }
                pdf.finishPage(page)
            }
            pdf.writeTo(out)
        } finally { pdf.close() }
    }

    /** Page [index] as a picture [width] pixels across. */
    fun picture(index: Int, width: Int): Bitmap {
        val scale = width / WIDTH
        val bmp = Bitmap.createBitmap(width, (HEIGHT * scale).toInt(), Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawColor(Color.WHITE)
        cv.scale(scale, scale)
        pages[index].forEach { it(cv) }
        return bmp
    }

    companion object {
        /** A4 in points. */
        const val WIDTH = 595f
        const val HEIGHT = 842f
        private const val MARGIN = 48f
        private const val ROW = 27f
        private const val INK = 0xFF101114.toInt()
        private const val SOFT = 0xFF5B5F68.toInt()
        private const val RULE = 0xFFD9DADF.toInt()
        private const val LINE = 0xFF5E7A00.toInt()
        private const val BODY = "'wdth' 100, 'wght' 400"
        private const val STRONG = "'wdth' 100, 'wght' 700"
        private const val LABEL = "'wdth' 87, 'wght' 600"
    }
}
