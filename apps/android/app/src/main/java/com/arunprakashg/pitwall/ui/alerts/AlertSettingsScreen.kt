package com.arunprakashg.pitwall.ui.alerts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.alerts.SpeedAlert.REARM_KMH
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.data.garage.AlertSource
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.ui.common.Access
import com.arunprakashg.pitwall.ui.common.AccessCard
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.rememberAccess
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.speedAlertNote

/** What the speed alert's buttons step through, in the rider's units: fives from [min] to [max], and four shortcuts. */
private enum class AlertSpeeds(val min: Int, val max: Int, val presets: List<Int>) {
    Kmh(Settings.SPEED_ALERT_MIN, Settings.SPEED_ALERT_MAX, listOf(60, 80, 100, 120)),
    Mph(40, 90, listOf(40, 50, 60, 70));

    /** The next five down from [shown], or 0, off, past the lowest. */
    fun lower(shown: Int) = ((shown - 1) / Settings.SPEED_ALERT_STEP * Settings.SPEED_ALERT_STEP).takeIf { it >= min } ?: 0

    /** The next five up. A speed set in the other units can sit between two. */
    fun raise(shown: Int) = ((shown / Settings.SPEED_ALERT_STEP + 1) * Settings.SPEED_ALERT_STEP).coerceIn(min, max)
}

/** What notifications being off costs, on both alert pages. */
internal const val ALERTS_LOST = "Alerts still land in the app, but can't pop up on your phone"

/**
 * What raises an alert, behind the settings icon on Alerts: the speed alert first, then every rule
 * Twistgrip runs and the cluster's own warnings, each with its switch and threshold.
 */
@Composable
fun AlertSettingsScreen(onBack: () -> Unit, modifier: Modifier = Modifier, onOpenSpoken: () -> Unit = {}, onOpenRain: () -> Unit = {}, onOpenLowFuel: () -> Unit = {}) {
    val c = Pitwall.colors
    DetailScaffold(
        title = "Alert settings",
        tag = "alert-settings-page",
        onBack = onBack,
        modifier = modifier,
        subtitle = "What Twistgrip watches for, and what the cluster sends.",
    ) {
        val notifications = rememberAccess(Access.Notifications)
        if (!notifications.allowed) {
            AccessCard(notifications, ALERTS_LOST, "alert-settings-permission")
            Spacer(Modifier.height(20.dp))
        }
        val settings = Settings(LocalContext.current)
        GroupCard {
            NavRow(
                "Spoken alerts", if (!settings.voiceOn) "Off" else if (settings.voiceHeadsetOnly) "On, with a headset" else "On",
                null, "open-spoken-alerts", onOpenSpoken, first = true,
            )
            NavRow("Rain check", if (settings.rainCheck) "On, when you switch the bike on" else "Off", null, "open-rain-check", onOpenRain)
        }
        Spacer(Modifier.height(20.dp))
        RuleCard(AlertSource.PITWALL, "WHAT TWISTGRIP WATCHES", notifications::ask, onOpenLowFuel) { SpeedAlert() }
        RuleCard(AlertSource.CLUSTER, "FROM THE CLUSTER", notifications::ask, onOpenLowFuel)
        Spacer(Modifier.height(14.dp))
        BasicText(
            "Cluster alerts reach the phone within a second. Twistgrip's own rules run on the phone, from the bike's live data, so they need the link.",
            style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 18.sp, color = c.text3),
        )
    }
}

/**
 * The speed alert: on or off, the speed, and what happens past it.
 * Off, or 60 to 150 km/h in fives (40 to 90 mph); lowering past the lowest turns it off, and switching it on
 * returns to the last speed. It is kept in km/h whatever the units.
 */
@Composable
private fun SpeedAlert() {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var kmh by remember { mutableIntStateOf(settings.speedAlertKmh) }
    val on = kmh > 0
    fun set(v: Int) { kmh = v; settings.speedAlertKmh = v }
    val speeds = if (Units.miles) AlertSpeeds.Mph else AlertSpeeds.Kmh
    val shown = Units.speed(kmh)

    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .toggleable(on, role = Role.Switch) { set(if (it) settings.speedAlertLastKmh else 0) }
            .testTag("speed-alert-toggle")
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KindIcon(AlertKind.OVERSPEED, 36)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            BasicText("Speed alert", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
            BasicText("A chime and a flash when you pass a speed you pick", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
        }
        Spacer(Modifier.width(10.dp))
        PitSwitch(on)
    }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        DataLabel("ALERT AT")
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().semantics { stateDescription = if (on) Units.speedText(kmh, " ") else "Off" }.testTag("speed-alert"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BigStep(Icons.Outlined.Remove, "Lower", enabled = on, tag = "speed-alert-lower") {
                set(Units.toKm(speeds.lower(shown)))
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Bottom) {
                BasicText(
                    if (on) "$shown" else "OFF",
                    Modifier.testTag("speed-alert-value"),
                    style = Pitwall.type.numL.copy(fontSize = 56.sp, lineHeight = 56.sp, color = if (on) c.accent else c.text3),
                )
                if (on) { Spacer(Modifier.width(6.dp)); DataLabel(Units.speedUnit.uppercase(), Modifier.padding(bottom = 8.dp)) }
            }
            BigStep(Icons.Outlined.Add, "Raise", enabled = shown < speeds.max, tag = "speed-alert-raise") {
                set(Units.toKm(speeds.raise(shown)))
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            speeds.presets.forEach { p ->
                val picked = on && shown == p
                BasicText(
                    "$p",
                    Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (picked) c.bg3 else c.bg2)
                        .clickable(role = Role.RadioButton, onClickLabel = "Alert at $p ${Units.speedUnit}") { set(Units.toKm(p)) }
                        .semantics { selected = picked }
                        .heightIn(min = 48.dp).padding(vertical = 13.dp).testTag("speed-alert-preset-$p"),
                    style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = if (picked) c.text1 else c.text2, textAlign = TextAlign.Center),
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        BasicText(
            if (on) "Chime and flash at ${Units.speedText(kmh)}" else "Off",
            Modifier.fillMaxWidth(),
            style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = if (on) c.text1 else c.text3),
        )
        Spacer(Modifier.height(4.dp))
        BasicText(
            "Past it, the cockpit's edge flashes red three times and the phone or helmet chimes once. It chimes again once you drop ${Units.speedText(REARM_KMH)} below.",
            Modifier.fillMaxWidth(),
            style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text2),
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().testTag("speed-alert-note"), verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = c.text3, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(10.dp))
            BasicText(speedAlertNote(kmh, settings.clusterSpeedLimit), style = rowSub().copy(fontSize = 13.sp, lineHeight = 19.sp, color = c.text2))
        }
    }
}

@Composable
private fun BigStep(icon: ImageVector, label: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val c = Pitwall.colors
    Box(
        Modifier.size(56.dp).clip(CircleShape).background(c.bg2)
            .clickable(enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }.testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = if (enabled) c.text1 else c.text4, modifier = Modifier.size(22.dp)) }
}

/** One source's rules in a card under [heading], with [lead] on top of them. [onSwitchedOn] runs when the rider turns a rule on. */
@Composable
private fun RuleCard(src: String, heading: String, onSwitchedOn: () -> Unit, onOpenLowFuel: () -> Unit, lead: (@Composable ColumnScope.() -> Unit)? = null) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    DataLabel(heading)
    Spacer(Modifier.height(10.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1)) {
        if (lead != null) lead()
        Watch.rules.filter { it.source == src }.forEachIndexed { i, r ->
            if (i > 0 || lead != null) Box(Modifier.fillMaxWidth().padding(start = 70.dp).height(1.dp).background(c.text1.copy(alpha = 0.06f)))
            if (r.kind == AlertKind.FUEL_LOW && settings.model.sendsBars) {
                LowBarsRow(r, settings, onOpenLowFuel)
                return@forEachIndexed
            }
            val key = r.key
            var on by remember { mutableStateOf(key == null || settings.flag(key, r.onByDefault)) }
            val toggle = if (key != null) Modifier.toggleable(on, role = Role.Switch) { on = it; settings.setFlag(key, it); if (it) onSwitchedOn() } else Modifier.semantics(mergeDescendants = true) {}
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).then(toggle).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                KindIcon(r.kind, 36)
                Spacer(Modifier.width(14.dp))
                val t = r.threshold
                var level by remember { mutableIntStateOf(t?.let { settings.int(it.key, it.default) } ?: 0) }
                val chip: (@Composable () -> Unit)? = t?.let {
                    {
                        // Tapping steps to the next setting, round to the first.
                        Box(
                            Modifier.clip(Shapes.pill).background(c.bg3)
                                .clickable(role = Role.Button, onClickLabel = "Change") {
                                    level = t.steps[(t.steps.indexOf(level) + 1) % t.steps.size]
                                    settings.setInt(t.key, level)
                                }
                                .testTag("threshold-${r.kind}")
                                .heightIn(min = 36.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                "$level${t.unit}",
                                style = Pitwall.type.bodyStrong.copy(fontSize = 13.sp, color = c.text1),
                                maxLines = 1,
                            )
                        }
                    }
                }
                // At large text sizes the setting goes under the words, which would otherwise break mid-word beside it.
                val under = LocalDensity.current.fontScale > 1.15f
                Column(Modifier.weight(1f)) {
                    BasicText(r.name, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, lineHeight = 20.sp, color = c.text1))
                    val range = if (r.kind == AlertKind.FUEL_LOW) rangeAt(level, com.arunprakashg.pitwall.data.GaugePoint.litres(settings)) else null
                    BasicText(range?.let { "${r.desc} · ≈ ${Units.distText(it)} of range" } ?: if (settings.model.sendsBars) r.desc.substringBefore(", and when the chain") else r.desc, style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 16.sp, color = c.text3))
                    if (chip != null && under) {
                        Spacer(Modifier.height(8.dp))
                        chip()
                    }
                }
                if (chip != null && !under) {
                    Spacer(Modifier.width(8.dp))
                    chip()
                }
                Spacer(Modifier.width(10.dp))
                if (key != null) PitSwitch(on) else DataLabel("ALWAYS ON")
            }
        }
    }
    Spacer(Modifier.height(20.dp))
}

/** The low-fuel rule on a scooter: its level is a number of bars, picked on a page of its own. */
@Composable
private fun LowBarsRow(r: Watch.Rule, settings: Settings, onOpen: () -> Unit) {
    val c = Pitwall.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClickLabel = "Open low fuel", onClick = onOpen).testTag("open-low-fuel")
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KindIcon(r.kind, 36)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            BasicText(r.name, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, lineHeight = 20.sp, color = c.text1))
            BasicText(
                if (!settings.alertFuel) "Off" else "At ${Watch.bars(settings.lowFuelBars)}" + if (settings.lowFuelBars > 1) " or fewer" else "",
                style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 16.sp, color = c.text3),
            )
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = c.text3)
    }
}

/** Roughly how far the bike goes on [pct] of the gauge at [pointLitres] a point, from the cluster's own range when it has one. */
private fun rangeAt(pct: Int, pointLitres: Double): Int? {
    val fuel = Live.uprightFuelPct.intValue
    val range = Live.uprightRangeKm.intValue
    val kmPerPct = when {
        fuel > 0 && range > 0 -> range.toFloat() / fuel
        Live.avgKmpl.intValue > 0 -> (Live.avgKmpl.intValue * pointLitres).toFloat()
        else -> return null
    }
    return (kmPerPct * pct).toInt()
}

@Composable
private fun PitSwitch(on: Boolean) {
    val c = Pitwall.colors
    Box(
        Modifier.size(52.dp, 32.dp).clip(Shapes.pill).background(if (on) c.accentFill else c.bg3).padding(3.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) { Box(Modifier.size(26.dp).clip(CircleShape).background(if (on) c.bg0 else c.text3)) }
}
