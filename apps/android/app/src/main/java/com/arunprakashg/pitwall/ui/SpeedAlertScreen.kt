package com.arunprakashg.pitwall.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.Switchable
import com.arunprakashg.pitwall.ui.common.rowSub

private val PRESETS = listOf(60, 80, 100, 120)

/**
 * The speed alert on a page of its own: on or off, the speed, and what happens when the rider passes it.
 * Off, or 60 to 150 km/h in fives; lowering past 60 turns it off, and switching it on returns to the last speed.
 */
@Composable
fun SpeedAlertScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var kmh by remember { mutableIntStateOf(settings.speedAlertKmh) }
    val on = kmh > 0
    fun set(v: Int) { kmh = v; settings.speedAlertKmh = v }

    DetailScaffold(
        title = "Speed alert",
        tag = "speed-alert-page",
        onBack = onBack,
        modifier = modifier,
        subtitle = "A chime and a flash when you pass a speed you pick.",
        trailing = {
            Switchable("", null, on, "speed-alert-toggle", Modifier.width(64.dp).semantics { contentDescription = "Speed alert" }) {
                set(if (it) settings.speedAlertLastKmh else 0)
            }
        },
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.bg1).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            DataLabel("ALERT AT")
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().semantics { stateDescription = if (on) "$kmh km/h" else "Off" }.testTag("speed-alert"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BigStep(Icons.Outlined.Remove, "Lower", enabled = on, tag = "speed-alert-lower") {
                    set(if (kmh <= Settings.SPEED_ALERT_MIN) 0 else kmh - Settings.SPEED_ALERT_STEP)
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Bottom) {
                    BasicText(
                        if (on) "$kmh" else "OFF",
                        Modifier.testTag("speed-alert-value"),
                        style = Pitwall.type.numL.copy(fontSize = 72.sp, lineHeight = 72.sp, color = if (on) c.accent else c.text3),
                    )
                    if (on) { Spacer(Modifier.width(6.dp)); DataLabel("KM/H", Modifier.padding(bottom = 10.dp)) }
                }
                BigStep(Icons.Outlined.Add, "Raise", enabled = kmh < Settings.SPEED_ALERT_MAX, tag = "speed-alert-raise") {
                    set(if (on) kmh + Settings.SPEED_ALERT_STEP else Settings.SPEED_ALERT_MIN)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PRESETS.forEach { p ->
                    val picked = on && kmh == p
                    BasicText(
                        "$p",
                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (picked) c.bg3 else c.bg2)
                            .clickable(role = Role.RadioButton, onClickLabel = "Alert at $p km/h") { set(p) }
                            .semantics { selected = picked }
                            .padding(vertical = 12.dp).testTag("speed-alert-preset-$p"),
                        style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = if (picked) c.text1 else c.text2, textAlign = TextAlign.Center),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            BasicText(
                if (on) "Chime and flash at $kmh km/h" else "Off",
                Modifier.padding(top = 6.dp),
                style = rowSub(),
            )
        }

        SectionHeader("WHAT HAPPENS")
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.bg1).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                Modifier.weight(1f).heightIn(min = 150.dp).clip(RoundedCornerShape(16.dp)).background(c.bg0)
                    .border(2.dp, c.danger, RoundedCornerShape(16.dp)).padding(14.dp),
            ) {
                DataLabel("COCKPIT", color = c.danger)
                Spacer(Modifier.height(6.dp))
                BasicText(if (on) "${kmh + 4}" else "--", style = Pitwall.type.numM.copy(fontSize = 34.sp, lineHeight = 36.sp, color = c.text1))
                Spacer(Modifier.height(6.dp))
                BasicText("The screen edge flashes red three times", style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text2))
            }
            Column(Modifier.weight(1f).heightIn(min = 150.dp).clip(RoundedCornerShape(16.dp)).background(c.bg2).padding(14.dp)) {
                DataLabel("PHONE OR HELMET")
                Spacer(Modifier.height(10.dp))
                Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = null, tint = c.text1, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(10.dp))
                BasicText(
                    "One chime as you cross it. It rings again once you drop 5 km/h below",
                    style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text3),
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).testTag("speed-alert-note"), verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = c.text3, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(10.dp))
            BasicText(speedAlertNote(kmh, settings.clusterSpeedLimit), style = rowSub().copy(fontSize = 13.sp, lineHeight = 19.sp, color = c.text2))
        }
    }
}

@Composable
private fun BigStep(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val c = Pitwall.colors
    Box(
        Modifier.size(56.dp).clip(CircleShape).background(c.bg2)
            .clickable(enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }.testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = if (enabled) c.text1 else c.text4, modifier = Modifier.size(22.dp)) }
}
