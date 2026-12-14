package com.arunprakashg.pitwall.ui.insights

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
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

/** The 90-day efficiency score, one section per bike ridden in that time. About using the bike efficiently; never a safety rating. */
@Composable
internal fun EfficiencyScoreCard(bikes: List<BikeEfficiency>) {
    val c = Pitwall.colors
    bikes.forEachIndexed { i, bike ->
        val name = Models.all.firstOrNull { it.id == bike.model }?.shortName ?: "YOUR BIKE"
        Section("EFFICIENCY SCORE · ${name.uppercase(Locale.UK)} · ${EfficiencyScore.WINDOW_DAYS} DAYS", if (i == 0) "insight-efficiency" else "insight-efficiency-$i") {
            val score = bike.score
            if (score == null) {
                BasicText(
                    "%.0f of %.0f %s and %d of %d rides so far. Your score starts once you've ridden that much in %d days.".format(
                        Locale.UK, Units.dist(bike.km), Units.dist(EfficiencyScore.MIN_KM), Units.distUnit, bike.rides, EfficiencyScore.MIN_RIDES, EfficiencyScore.WINDOW_DAYS,
                    ),
                    style = Pitwall.type.callout.copy(color = c.text2),
                )
            } else {
                Big("${score.score}", "/ 100", "Efficiency score ${score.score} out of 100", 44)
                BasicText(
                    "From %d rides and %,.0f %s.".format(
                        Locale.UK, bike.rides, Units.dist(bike.km), Units.distUnit,
                    ),
                    Modifier.padding(top = 4.dp), style = Pitwall.type.callout.copy(fontSize = 14.sp, lineHeight = 20.sp, color = c.text2),
                )
                // The rider score above already lists most of these for the month; the breakdown waits to be asked for.
                var open by rememberSaveable(bike.model) { mutableStateOf(false) }
                Row(
                    Modifier.padding(top = 8.dp).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                        .clickable(onClickLabel = if (open) "Hide the breakdown" else "Show the breakdown") { open = !open }
                        .testTag(if (i == 0) "efficiency-breakdown" else "efficiency-breakdown-$i"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText("What it's made of", style = Pitwall.type.callout.copy(fontSize = 14.sp, color = c.text2))
                    Spacer(Modifier.width(4.dp))
                    Icon(if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, contentDescription = null, tint = c.text3, modifier = Modifier.size(18.dp))
                }
                AnimatedVisibility(open) {
                    Column {
                        for ((key, _) in EfficiencyScore.WEIGHTS) {
                            val (label, hint) = LABELS.getValue(key)
                            score.parts[key]?.let { ScoreRow(label, hint, it) }
                        }
                    }
                }
                if (!bike.tested) {
                    BasicText(
                        "Provisional: this model hasn't been tested on a real bike yet.",
                        Modifier.padding(top = 8.dp), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text2),
                    )
                }
            }
            BasicText(
                "How efficiently you ride, not how safely: it can't see traffic or the road. Worked out on this phone from your rides of the last ${EfficiencyScore.WINDOW_DAYS} days, the same way groups score a group ride.",
                Modifier.padding(top = 10.dp), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3),
            )
        }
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
