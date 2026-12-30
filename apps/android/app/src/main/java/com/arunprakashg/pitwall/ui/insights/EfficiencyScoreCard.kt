package com.arunprakashg.pitwall.ui.insights

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.analytics.EfficiencyScore
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.protocol.Models
import java.util.Locale

/** One bike's efficiency score, or how far it is from having one. */
internal class BikeEfficiency(
    val model: String,
    val km: Double,
    val rides: Int,
    val score: EfficiencyScore.Overall?,
    val tested: Boolean,
)

/**
 * The efficiency score per bike over the last [EfficiencyScore.WINDOW_DAYS], from this phone's rides.
 * Each ride's parts are worked out once and kept, so opening Insights reads only rides it hasn't seen.
 */
internal object EfficiencyStore {
    private const val PREFS = "efficiency"

    suspend fun load(context: Context, now: Long = System.currentTimeMillis()): List<BikeEfficiency> {
        val dao = PitwallDb.get(context).rides()
        val since = now - EfficiencyScore.WINDOW_DAYS * 86_400_000L
        val current = Settings(context).modelId
        val rides = dao.finishedBetween(since, Long.MAX_VALUE).filter { it.origin != RideOrigin.DEMO }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val edit = prefs.edit()
        // Rides from before the model was kept were ridden on the bike the phone is set to.
        fun model(r: Ride) = r.modelId ?: current
        fun stamp(r: Ride) = "${EfficiencyScore.FORMULA}:${r.endMs}:${r.samplesRev}:${model(r)}"
        val parts = rides.associate { r ->
            val cached = prefs.getString(r.id.toString(), null)?.takeIf { it.startsWith(stamp(r) + "=") }
                ?.substringAfter("=")?.let(EfficiencyScore.RideParts::decode)
            r.id to (cached ?: EfficiencyScore.parts(dao.samples(r.id), EfficiencyScore.limits(model(r)))
                .also { edit.putString(r.id.toString(), stamp(r) + "=" + it.encode()) })
        }
        // Forget rides that have left the window or the phone.
        val keep = rides.mapTo(HashSet()) { it.id.toString() }
        prefs.all.keys.filter { it !in keep }.forEach { edit.remove(it) }
        edit.apply()
        return rides.groupBy(::model).map { (model, list) ->
            val km = list.sumOf { it.distanceKm }
            val hard = list.sumOf { parts.getValue(it.id).hardBrakes }
            val score = if (EfficiencyScore.enoughRiding(km, list.size)) EfficiencyScore.overall(list.map { parts.getValue(it.id) }, hard, km) else null
            BikeEfficiency(model, km, list.size, score, EfficiencyScore.limits(model).tested)
        }.sortedByDescending { it.km }
    }

    fun clear(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
}

private val LABELS = mapOf(
    "eco" to ("Efficiency" to "Speed, revs and throttle that suit the bike. Counts the most"),
    "smooth" to ("Smoothness" to "Speed eased up and down, not jerked"),
    "throttle" to ("Throttle" to "A calm twist-grip from second to second"),
    "steady" to ("Steady cruising" to "Speed held on open stretches"),
    "anticipation" to ("Anticipation" to "Throttle shut before the brake goes on"),
    "stop_smooth" to ("Stop smoothness" to "Brake squeezed on evenly, not grabbed"),
    "engine_braking" to ("Engine braking" to "Slowing in gear with the brake off. Best guess, the clutch isn't visible"),
    "gear_fit" to ("Gear choice" to "No lugging, no screaming"),
    "shifts" to ("Shifts" to "Where gear changes landed. Best guess from one reading a second"),
)

internal fun bikeName(bike: BikeEfficiency) = Models.all.firstOrNull { it.id == bike.model }?.shortName ?: "Your bike"

/** What a bike without a score is still waiting for. */
internal fun efficiencyWaits(bike: BikeEfficiency): String =
    // Past both marks and still no score: the rides are there, the readings in them aren't.
    if (EfficiencyScore.enoughRiding(bike.km, bike.rides)) "Too few readings recorded"
    else "%.0f of %.0f %s · %d of %d rides".format(Locale.UK, Units.dist(bike.km), Units.dist(EfficiencyScore.MIN_KM), Units.distUnit, bike.rides, EfficiencyScore.MIN_RIDES)

/** The 90-day efficiency score of each bike ridden in that time, and what it is made of. Never a safety rating. */
@Composable
internal fun EfficiencyScreen(onBack: () -> Unit, modifier: Modifier) {
    val c = Pitwall.colors
    val bikes = rememberEfficiency(emptyList())
    InsightScaffold("Efficiency", "efficiency-page", modifier, onBack = onBack, shown = null) {
        bikes.forEachIndexed { i, bike ->
            val score = bike.score
            InsightCard(Modifier.testTag("efficiency-bike-$i")) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    DataLabel(bikeName(bike)); BasicText("${EfficiencyScore.WINDOW_DAYS} days", style = small())
                }
                if (score == null) {
                    Figures("--", null, size = 56, color = c.text4)
                    BasicText(efficiencyWaits(bike), style = small())
                } else {
                    Figures("${score.score}", "of 100", Modifier.semantics(mergeDescendants = true) { contentDescription = "Efficiency score ${score.score} out of 100" }, size = 56)
                    BasicText("%d rides · %,.0f\u00A0%s".format(Locale.UK, bike.rides, Units.dist(bike.km), Units.distUnit) + if (bike.tested) "" else " · Provisional, this model hasn't been tested on a real bike", style = small())
                    CardLine()
                    for ((key, _) in EfficiencyScore.WEIGHTS) {
                        val (label, hint) = LABELS.getValue(key)
                        score.parts[key]?.let { ScoreRow(label, hint, it) }
                    }
                }
            }
        }
        BasicText(
            "How efficiently you ride, not how safely: it can't see traffic or the road. Group rides are scored the same way.",
            Modifier.fillMaxWidth().padding(top = 6.dp).testTag("efficiency-info"), style = small(),
        )
    }
}

@Composable
private fun ScoreRow(label: String, hint: String, score: Int) {
    val c = Pitwall.colors
    val tone = when {
        score >= 70 -> c.accent
        score >= 45 -> c.text2
        else -> c.warn
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 4.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$label $score out of 100. $hint" }
            .testTag("efficiency-" + label.lowercase(Locale.UK).replace(' ', '-')),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(label, style = Pitwall.type.callout.copy(fontSize = 14.sp, color = c.text1))
            BasicText(hint, style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 16.sp, color = c.text3))
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.width(72.dp).height(5.dp).clip(CircleShape).background(c.bg3)) {
            Box(Modifier.fillMaxWidth((score / 100f).coerceIn(0.02f, 1f)).fillMaxHeight().clip(CircleShape).background(tone))
        }
        BasicText(
            "$score", Modifier.width(40.dp),
            style = Pitwall.type.numM.copy(fontSize = 15.sp, color = if (score < 45) c.warn else c.text1, textAlign = TextAlign.End),
        )
    }
}
