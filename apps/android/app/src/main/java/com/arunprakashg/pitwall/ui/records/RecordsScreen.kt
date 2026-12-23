package com.arunprakashg.pitwall.ui.records

import android.content.Context
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.analytics.Eco
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.Reads
import com.arunprakashg.pitwall.ui.common.rememberLast
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.common.FactRow
import com.arunprakashg.pitwall.ui.common.Note
import com.arunprakashg.pitwall.ui.common.Panel
import com.arunprakashg.pitwall.ui.insights.InsightMath
import com.arunprakashg.pitwall.ui.insights.RideSums
import com.arunprakashg.pitwall.ui.insights.RideSumsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val WEEK_MS = 7 * 24 * 3_600_000L
private const val WEEKS = 8
private const val MAX_RIDES = 60
private val RECORDS_GRID_HEIGHT = 300.dp

/** One week's rider score over all its riding, as Insights scores a month; null when there was too little to judge. */
private class Week(val score: Int?)

private class Trends(val weeks: List<Week>, val gearS: IntArray, val limiterS: Int, val lugS: Int, val movingS: Int)

/** The record book, the bests that aren't records, the rider-score trend by week, and where the last 30 days went in each gear. */
@Composable
fun RecordsScreen(onBack: () -> Unit, modifier: Modifier = Modifier, onOpenRecord: (Kind) -> Unit = {}, onOpenLaunch: () -> Unit = {}) {
    val context = LocalContext.current
    val db = remember { PitwallDb.get(context) }
    val every = rememberLast(Reads.RIDES) { db.rides().finished() }
    val bikes = rememberBikeScope()
    val all = remember(every, bikes) { bikes?.let { b -> every?.filter { b.own(it.bikeId) } } }
    // Demo rides don't count towards bests, as in the logbook.
    val rides = remember(all) { RecordBook.counted(all.orEmpty()) }
    val book = rememberBook(all)
    var trends by remember { mutableStateOf<Trends?>(null) }
    LaunchedEffect(rides) { trends = withContext(Dispatchers.Default) { compute(context, rides, db) } }
    val settings = remember { Settings(context) }
    val df = remember { SimpleDateFormat("d MMM yyyy", Locale.UK) }

    DetailScaffold("Records", "records", onBack, modifier, subtitle = "Your bests, and how your riding is changing.") {
        if (all == null) { LoadingBlock(RECORDS_GRID_HEIGHT); return@DetailScaffold }
        // One line instead of three empty cards. Demo rides are saved but never count, so say so when they're all there is.
        if (rides.isEmpty()) { Empty(demoOnly = all.isNotEmpty()); return@DetailScaffold }
        // The grid's place is held while the book is worked out, so the cards below don't jump down.
        if (book != null) RecordsGrid(book, onOpenRecord, onOpenLaunch) else LoadingBlock(RECORDS_GRID_HEIGHT)
        if (rides.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Panel("MORE BESTS") {
                @Composable fun best(label: String, r: Ride?, value: (Ride) -> String) = FactRow(label, r?.let { "${value(it)} · ${df.format(Date(it.startMs))}" } ?: "--")
                best("Longest time in the saddle", rides.maxByOrNull { it.durationS }) { "${it.durationS / 3600} h ${it.durationS / 60 % 60} min" }
                best("Highest revs", rides.maxByOrNull { it.maxRpm }?.takeIf { it.maxRpm > 0 }) { String.format(Locale.UK, "%,d rpm", it.maxRpm) }
                val eco = rides.filter { it.distanceKm >= 5 }.mapNotNull { r -> EconomyText.ofRide(r)?.let { r to it } }.maxByOrNull { it.second }
                FactRow("Best economy", eco?.let { "${EconomyText.text(it.second)} · ${df.format(Date(it.first.startMs))}" } ?: "--")
                val ms = settings.launchBestMs("0-100")
                FactRow("Best 0-100 km/h", if (ms > 0) String.format(Locale.US, "%.1f s", ms / 1000.0) else "--")
            }
        }
        Spacer(Modifier.height(16.dp))
        val t = trends
        Panel("RIDER SCORE BY WEEK") {
            if (t == null) { Note("Working it out..."); return@Panel }
            val scored = t.weeks.withIndex().filter { it.value.score != null }
            if (scored.isEmpty()) { Note("Scores appear after a few longer rides."); return@Panel }
            Bars(t.weeks)
            val last = scored.last(); val prev = scored.getOrNull(scored.lastIndex - 1)
            if (prev != null) {
                val d = last.value.score!! - prev.value.score!!
                val gap = last.index - prev.index
                val before = if (gap == 1) "the week before" else "$gap weeks before"
                Spacer(Modifier.height(8.dp))
                BasicText(
                    when { d > 0 -> "Up ${points(d)} on $before."; d < 0 -> "Down ${points(-d)} on $before."; else -> "Level with $before." },
                    Modifier.testTag("score-trend"), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = Pitwall.colors.text1),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Panel("GEARS, LAST 30 DAYS") {
            if (t == null || t.movingS < 60) { Note("Needs a little riding time first."); return@Panel }
            val total = t.gearS.sum().coerceAtLeast(1)
            t.gearS.forEachIndexed { g, s ->
                if (g == 0 || s == 0) return@forEachIndexed
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicText("$g", Modifier.width(24.dp), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = Pitwall.colors.text3))
                    Box(Modifier.weight(1f).height(8.dp)) {
                        Box(Modifier.fillMaxWidth((s.toFloat() / total).coerceIn(0.03f, 1f)).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(Pitwall.colors.accent))
                    }
                    BasicText("${s * 100 / total}%", Modifier.width(44.dp), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = Pitwall.colors.text2))
                }
            }
            Spacer(Modifier.height(8.dp))
            FactRow("Lugging (under 2,000 rpm in gear)", "${t.lugS / 60} min")
            FactRow("Near the limiter (over 10,000 rpm)", "${t.limiterS / 60} min ${t.limiterS % 60} s")
        }
    }
}

@Composable
private fun Empty(demoOnly: Boolean) {
    val c = Pitwall.colors
    Row(Modifier.fillMaxWidth().padding(top = 16.dp).semantics(mergeDescendants = true) {}.testTag("records-empty"), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.EmojiEvents, contentDescription = null, tint = c.text3, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        BasicText(
            if (demoOnly) "Demo rides don't count. Your records start with your first real ride."
            else "Your records start with your first ride.",
            Modifier.weight(1f), style = Pitwall.type.callout.copy(fontSize = 15.sp, color = c.text2),
        )
    }
}

private fun points(n: Int) = if (n == 1) "1 point" else "$n points"

@Composable
private fun Bars(weeks: List<Week>) {
    val c = Pitwall.colors
    Row(Modifier.fillMaxWidth().height(96.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        weeks.forEach { w ->
            Column(Modifier.weight(1f).fillMaxHeight().testTag("score-week"), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                val s = w.score
                BasicText(s?.toString() ?: "", style = Pitwall.type.callout.copy(fontSize = 10.sp, color = c.text3))
                Box(Modifier.fillMaxWidth().height(((s ?: 0) * 0.7f).dp.coerceAtLeast(2.dp)).clip(RoundedCornerShape(4.dp)).background(if (s != null) c.accent else c.bg3))
            }
        }
    }
}

private suspend fun compute(context: Context, rides: List<Ride>, db: PitwallDb): Trends {
    val now = System.currentTimeMillis()
    val recent = rides.filter { it.startMs >= now - WEEKS * WEEK_MS }.sortedByDescending { it.startMs }.take(MAX_RIDES)
    val sweet = Settings(context).sweetKmh.takeIf { it > 0 } ?: Eco.DEFAULT_SWEET_KMH
    val sums = RideSumsStore.of(context, recent)
    val byWeek = Array(WEEKS) { ArrayList<RideSums>() }
    val gear = LongArray(8)
    var limiter = 0L; var lug = 0L; var moving = 0L
    for (r in recent) {
        val wk = WEEKS - 1 - ((now - r.startMs) / WEEK_MS).toInt().coerceIn(0, WEEKS - 1)
        sums[r.id]?.let { byWeek[wk].add(it) }
        if (now - r.startMs <= 30 * 24 * 3_600_000L) {
            val samples = db.rides().samples(r.id)
            for (i in 1 until samples.size) {
                val s = samples[i - 1]
                val ms = RideMath.heldMs(s, samples[i])
                if ((s.speedKmh ?: 0) <= 0 || ms == 0L) continue
                moving += ms
                val g = s.gear ?: 0
                if (g in 1..7) gear[g] += ms
                if ((s.rpm ?: 0) > 10_000) limiter += ms
                if (g >= 2 && (s.rpm ?: Int.MAX_VALUE) < 2_000) lug += ms
            }
        }
    }
    val weeks = byWeek.map { Week(InsightMath.rider(it, sweet)?.overall) }
    fun s(ms: Long) = (ms / 1000).toInt()
    return Trends(weeks, IntArray(8) { s(gear[it]) }, s(limiter), s(lug), s(moving))
}
