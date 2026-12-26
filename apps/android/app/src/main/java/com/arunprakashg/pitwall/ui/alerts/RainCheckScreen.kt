package com.arunprakashg.pitwall.ui.alerts

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arunprakashg.pitwall.alerts.RainCheck
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Space
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.SwitchRow
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import kotlinx.coroutines.delay

private fun browse(context: Context, address: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** What the latest check came to, as a sentence or two. */
private fun lastCheck(l: RainCheck.Last): String {
    val at = l.forecast?.let { moment(it.atMs) }
    val got = l.forecast?.let { f -> "$at. ${if (f.rain != null) RainCheck.title(f) else "Rain wasn't likely in the next six hours"}" }
    return when (l.miss) {
        null -> got ?: "Not yet. The first is when you next switch the bike on"
        RainCheck.Miss.NoInternet -> if (at != null) "$at. No internet since, so there's no forecast now" else "${moment(l.missMs)}. No internet, so there's no forecast"
        RainCheck.Miss.NoAnswer -> if (at != null) "$at. No answer since, so there's no forecast now" else "${moment(l.missMs)}. The service didn't answer, so there's no forecast"
        RainCheck.Miss.NoArea -> "${moment(l.missMs)}. Your last ride has no route, so there was no area to check"
    }
}

private fun moment(ms: Long) = "${Clock.day(ms)?.replaceFirstChar(Char::uppercase) ?: "Today"} ${Clock.time(ms)}"

/** The rain check: off until asked for, what it sends, and how the last one went. */
@Composable
fun RainCheckScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    var on by remember { mutableStateOf(Settings(context).rainCheck) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val last = RainCheck.last(context)
    val note = rowSub().copy(lineHeight = 18.sp, color = c.text3)
    DetailScaffold(
        title = "Rain check", tag = "rain-check-page", onBack = onBack, modifier = modifier,
        subtitle = "A heads-up when you switch the bike on and rain is likely in the next few hours.",
    ) {
        GroupCard {
            SwitchRow("Check for rain", if (on) "On" else "Off", on, "rain-on", first = true) {
                if (it) asking = true else { RainCheck.set(context, false); on = false }
            }
            if (on) Fact("Last check", lastCheck(last), "rain-last")
        }
        if (on) {
            SectionHeader("AFTER A LONG TRIP")
            GroupCard { Fact("Checked around your last ride", "If the bike has moved without the phone, this is the wrong area", "rain-where", first = true) }
            Spacer(Modifier.height(14.dp))
            BasicText("With no answer it says nothing at switch-on, rather than showing an old forecast.", Modifier.padding(horizontal = 8.dp), style = note)
        }
        SectionHeader("WHAT IT SENDS")
        GroupCard {
            Fact("A rough area, about 10 km wide", "Where your last ride ended, rounded. Never your exact place", "rain-sends-area", first = true)
            Fact("To Open-Meteo, a weather service", "Not to us. No name, no account, no bike", "rain-sends-to")
            Fact("Once each time you switch the bike on", "At most once an hour", "rain-sends-when")
        }
        Spacer(Modifier.height(14.dp))
        BasicText("It never reads your location before a ride. The point it rounds is already saved with your last ride.", Modifier.padding(horizontal = 8.dp), style = note)
        WeatherCredit(Modifier.padding(horizontal = 8.dp), licence = true)
    }
    if (asking) Consent(onYes = { asking = false; RainCheck.set(context, true); on = true }, onNo = { asking = false })
}

@Composable
private fun Fact(title: String, words: String, tag: String, first: Boolean = false) {
    if (!first) RowDivider()
    Column(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 12.dp).semantics(mergeDescendants = true) {}.testTag(tag), verticalArrangement = Arrangement.Center) {
        BasicText(title, style = rowTitle())
        BasicText(words, style = rowSub())
    }
}

@Composable
private fun Consent(onYes: () -> Unit, onNo: () -> Unit) {
    val c = Pitwall.colors
    Dialog(onDismissRequest = onNo) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.bg1).verticalScroll(rememberScrollState()).padding(20.dp).testTag("rain-consent"),
        ) {
            BasicText("Send a rough area to a weather service?", Modifier.semantics { heading() }, style = Pitwall.type.bodyStrong.copy(fontSize = 19.sp, lineHeight = 25.sp, color = c.text1))
            Spacer(Modifier.height(10.dp))
            BasicText(
                "Each time you switch the bike on, Twistgrip sends an area about 10 km wide to Open-Meteo, a weather service in Switzerland, and gets the forecast back. " +
                    "It also sees your internet address, as any website does, and says it deletes its logs after 90 days. You can turn this off any time.",
                style = Pitwall.type.callout.copy(fontSize = 14.sp, lineHeight = 21.sp, color = c.text2),
            )
            Spacer(Modifier.height(16.dp))
            PillButton("Turn on", onYes, Modifier.fillMaxWidth().testTag("rain-yes"), minHeight = 56.dp)
            Spacer(Modifier.height(10.dp))
            PillButton("Not now", onNo, Modifier.fillMaxWidth().testTag("rain-no"), style = PillStyle.Secondary, minHeight = 56.dp)
        }
    }
}

/** Its licence asks for a link wherever its forecast shows. */
@Composable
private fun WeatherCredit(modifier: Modifier = Modifier, licence: Boolean = false) {
    val context = LocalContext.current
    val style = rowSub().copy(textDecoration = TextDecoration.Underline)
    @Composable fun Link(words: String, address: String, tag: String) = Box(
        Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "Open the website") { browse(context, address) }.testTag(tag),
        contentAlignment = Alignment.CenterStart,
    ) { BasicText(words, style = style) }
    Column(modifier) {
        Link("Weather data by Open-Meteo.com", "https://open-meteo.com/", "rain-credit")
        if (licence) Link("Licence: CC BY 4.0", "https://creativecommons.org/licenses/by/4.0/", "rain-licence")
    }
}

private val rainIcon: ImageVector by lazy {
    ImageVector.Builder("Rain", 24.dp, 24.dp, 24f, 24f).addPath(
        PathParser().parsePathString("M7 15.5A4.2 4.2 0 0 1 6.6 7.2A5.6 5.6 0 0 1 17.3 8.4A3.6 3.6 0 0 1 17.5 15.5 M9 18l-1 3 M12.5 18l-1 3 M16 18l-1 3").toNodes(),
        fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    ).build()
}

/** At the top of Garage while rain is likely and the forecast is under an hour old; nothing at all otherwise. */
@Composable
fun RainHeadsUp() {
    val c = Pitwall.colors
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(RainCheck.clock()) }
    LifecycleResumeEffect(Unit) { now = RainCheck.clock(); onPauseOrDispose {} }
    // A forecast that has just come is newer than the time read when the page opened.
    val latest = RainCheck.last(context).forecast?.atMs ?: 0
    val f = RainCheck.headsUp(context, maxOf(now, latest)) ?: return
    LaunchedEffect(f.atMs, now) {
        delay((f.atMs + 3_600_000 - RainCheck.clock()).coerceAtLeast(0) + 500)
        now = RainCheck.clock()
    }
    var open by rememberSaveable(f.atMs) { mutableStateOf(true) }
    Column(Modifier.fillMaxWidth().padding(top = Space.xs, bottom = Space.s)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.bg2)
                .clickable(role = Role.Button, onClickLabel = if (open) "Hide the hours" else "Show the hours") { open = !open }
                .semantics(mergeDescendants = true) { stateDescription = if (open) "Hours shown" else "Hours hidden" }
                .padding(horizontal = 16.dp, vertical = 14.dp).testTag("rain-heads-up"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(rainIcon, contentDescription = null, tint = c.coolant, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                BasicText(RainCheck.title(f), style = Pitwall.type.bodyStrong.copy(fontSize = 17.sp, lineHeight = 22.sp, color = c.text1))
                BasicText(RainCheck.where(f), style = rowSub())
            }
        }
        if (open) {
            Spacer(Modifier.height(10.dp))
            Hours(f)
        }
    }
}

private val BAR = 72.dp

@Composable
private fun Hours(f: RainCheck.Forecast) {
    val c = Pitwall.colors
    val spoken = "Chance of rain: " + f.hours.joinToString(", ") { "${RainCheck.hour(it.startMs)} ${it.pct?.let { p -> "$p percent" } ?: "not known"}" }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.bg1).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).testTag("rain-hours")) {
        DataLabel("CHANCE OF RAIN, %")
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }.testTag("rain-chart"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            f.hours.forEach { h ->
                val likely = (h.pct ?: 0) >= RainCheck.LIKELY
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(BAR), contentAlignment = Alignment.BottomCenter) {
                        if (h.pct != null) Box(
                            Modifier.fillMaxWidth().height((BAR * (h.pct / 100f)).coerceAtLeast(4.dp)).clip(RoundedCornerShape(6.dp)).background(if (likely) c.coolant else c.bg3),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    BasicText(h.pct?.toString() ?: "--", style = Pitwall.type.numM.copy(fontSize = 16.sp, lineHeight = 20.sp, color = if (h.pct == null) c.text3 else c.text1))
                    BasicText(RainCheck.hour(h.startMs), style = rowSub().copy(fontSize = 11.sp, lineHeight = 14.sp, textAlign = TextAlign.Center))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        BasicText("Forecast from ${Clock.time(f.atMs)}", Modifier.testTag("rain-from"), style = rowSub())
        WeatherCredit()
    }
}
