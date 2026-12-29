package com.arunprakashg.pitwall.ui.health

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.live.Tyre
import com.arunprakashg.pitwall.protocol.ModelProfile
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.common.Chip
import com.arunprakashg.pitwall.ui.common.Panel
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle

/** "today 8:12 AM", "yesterday 8:12 AM", "21 Dec 8:12 AM". */
private fun whenRead(ms: Long) = "${Clock.day(ms) ?: "today"} ${Clock.time(ms)}"

/**
 * Both tyres' pressure and temperature: live, or the last the bike gave with when that was. Nothing at all for a model
 * that never sends them, and nothing before there is a bike.
 */
@Composable
internal fun TyresSection(onOpenAlertSettings: () -> Unit) {
    val context = LocalContext.current
    val settings = Settings(context)
    val model by BikeRepository.model.collectAsState()
    val front = Tyre.of(rear = false)
    val rear = Tyre.of(rear = true)
    val none = front == null && rear == null
    if (none && (model.frames == ModelProfile.Frames.RONIN || model.sendsBars || (Live.source == Source.None && settings.bikeAddress == null))) return
    val alertPsi = settings.tyreLowPsi
    val frontLow = front?.low(alertPsi) == true
    val rearLow = rear?.low(alertPsi) == true
    val live = front?.live == true || rear?.live == true
    val lastAt = listOfNotNull(front, rear).maxOfOrNull { it.atMs } ?: 0L
    val c = Pitwall.colors
    SectionHeader("TYRES")
    Panel(null, Modifier.testTag("tyres-card")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                when {
                    none -> "No reading yet"
                    frontLow && rearLow -> "Both tyres are low"
                    frontLow -> "Front tyre is low"
                    rearLow -> "Rear tyre is low"
                    !live -> "Last reading"
                    front == null || rear == null -> "${if (front == null) "Rear" else "Front"} tyre is fine"
                    else -> "Both tyres fine"
                },
                Modifier.weight(1f).semantics { heading() }.testTag("tyres-title"),
                style = Pitwall.type.bodyStrong.copy(fontSize = 17.sp, lineHeight = 22.sp, color = c.text1),
            )
            Spacer(Modifier.width(12.dp))
            Chip(if (none) "NOT SENT" else if (live) "LIVE" else whenRead(lastAt).uppercase(), if (live) c.ok else c.text3, Modifier.testTag("tyres-when"))
        }
        Spacer(Modifier.height(12.dp))
        if (none) {
            BasicText(
                "Your bike hasn't sent a tyre pressure. If it has tyre sensors, ride a little: they can sleep until the wheels turn.",
                style = rowSub().copy(fontSize = 14.sp, lineHeight = 20.sp),
            )
            return@Panel
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Wheel("Front", front, alertPsi, live, Modifier.weight(1f).fillMaxHeight().testTag("tyre-front"))
            Wheel("Rear", rear, alertPsi, live, Modifier.weight(1f).fillMaxHeight().testTag("tyre-rear"))
        }
        if (!live) {
            Spacer(Modifier.height(12.dp))
            BasicText("From when the bike was last on. Tyres read a few psi higher after a ride.", style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp))
        }
        Spacer(Modifier.height(12.dp))
        RowDivider()
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .clickable(role = Role.Button, onClickLabel = "Open alert settings", onClick = onOpenAlertSettings)
                .semantics(mergeDescendants = true) {}.testTag("tyres-alert-level"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                BasicText("Warn me below", style = rowTitle())
                BasicText(if (settings.alertTyre) "Set in Alerts" else "The alert is off in Alerts", style = rowSub())
            }
            Spacer(Modifier.width(12.dp))
            BasicText("$alertPsi psi", style = Pitwall.type.numM.copy(fontSize = 18.sp, lineHeight = 22.sp, color = c.text1))
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = c.text3, modifier = Modifier.size(20.dp))
        }
    }
    Spacer(Modifier.height(12.dp))
}

/** One wheel's tile. Beside a live one, a reading from before says when it's from. */
@Composable
private fun Wheel(label: String, t: Tyre?, alertPsi: Int, otherLive: Boolean, modifier: Modifier) {
    val c = Pitwall.colors
    val low = t?.low(alertPsi) == true
    val under = listOfNotNull(
        t?.tempC?.takeIf { it != Telemetry.UNKNOWN }?.let { "$it\u00A0°C" },
        if (low) "under\u00A0$alertPsi" else null,
        if (t != null && !t.live && otherLive) whenRead(t.atMs) else null,
    ).joinToString(" · ")
    val said = if (t == null) "$label tyre, no reading" else "$label tyre, ${t.psi} psi${if (low) ", low" else ""}${if (under.isEmpty()) "" else ", $under"}"
    Column(
        modifier.clip(Shapes.card).background(c.bg0).border(1.dp, c.bg3, Shapes.card).padding(14.dp)
            .semantics(mergeDescendants = true) { contentDescription = said },
    ) {
        DataLabel(label)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(
                t?.psi?.toString() ?: "--",
                style = Pitwall.type.numL.copy(fontSize = 44.sp, lineHeight = 46.sp, color = if (low) c.warn else if (t?.live == true) c.text1 else c.text3), maxLines = 1,
            )
            if (t != null) BasicText("psi", Modifier.padding(start = 4.dp, bottom = 6.dp), style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = c.text3), maxLines = 1)
        }
        Spacer(Modifier.height(4.dp))
        BasicText(under.ifEmpty { if (t == null) "No reading" else " " }, style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp))
    }
}
