package com.arunprakashg.pitwall.ui.groups

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Touch
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.designsystem.component.holdToConfirm
import com.arunprakashg.pitwall.designsystem.component.rememberHold
import com.arunprakashg.pitwall.groups.MySignal
import com.arunprakashg.pitwall.groups.RiderSignal
import com.arunprakashg.pitwall.groups.SignalKind
import kotlinx.coroutines.delay
import java.util.Locale

// What a rider tells the group, and what the others see of it. Shared by the cockpit and the ride's page.

internal fun signalName(kind: SignalKind) = when (kind) {
    SignalKind.Fuel -> "Fuel"
    SignalKind.Break -> "Break"
    SignalKind.Wait -> "Wait"
    SignalKind.Help -> "Need help"
}

private fun signalHint(kind: SignalKind) = when (kind) {
    SignalKind.Fuel -> "I need to fill up"
    SignalKind.Break -> "Stop soon?"
    SignalKind.Wait -> "I've dropped back"
    SignalKind.Help -> "Hold to send"
}

internal fun signalIcon(kind: SignalKind): ImageVector = when (kind) {
    SignalKind.Fuel -> Icons.Outlined.LocalGasStation
    SignalKind.Break -> Icons.Outlined.LocalCafe
    SignalKind.Wait -> Icons.Outlined.PauseCircle
    SignalKind.Help -> Icons.Outlined.WarningAmber
}

@Composable
internal fun signalColor(kind: SignalKind): Color = when (kind) {
    SignalKind.Fuel -> Pitwall.colors.warn
    SignalKind.Help -> Pitwall.colors.danger
    else -> Pitwall.colors.text1
}

/** Elapsed time that moves on every few seconds, for "2 min ago" and for a signal running out. */
@Composable
internal fun rememberElapsed(): Long {
    val now by produceState(SystemClock.elapsedRealtime()) {
        while (true) { delay(5_000); value = SystemClock.elapsedRealtime() }
    }
    return now
}

private fun ago(atMs: Long, now: Long): String {
    val min = (now - atMs) / 60_000
    return when {
        min < 1 -> "just now"
        min < 60 -> "$min min ago"
        else -> "${min / 60} h ago"
    }
}

/** "Needs fuel · 2 min ago", with [name] in front where the rider isn't named beside it. */
@Composable
internal fun SignalLine(signal: RiderSignal, now: Long, modifier: Modifier = Modifier, name: String? = null) {
    val tint = signalColor(signal.kind)
    val says = if (name != null) "$name ${signal.kind.says}" else signal.kind.says.replaceFirstChar { it.titlecase(Locale.ENGLISH) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(signalIcon(signal.kind), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        BasicText("$says · ${ago(signal.atMs, now)}", style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, lineHeight = 20.sp, color = tint))
    }
}

/** The four signals, large enough for a glove. "Need help" takes a hold, so a bump can't send it. */
@Composable
internal fun SignalTiles(onTell: (SignalKind) -> Unit, modifier: Modifier = Modifier, columns: Int = 2) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SignalKind.entries.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { SignalTile(it) { onTell(it) } }
            }
        }
    }
}

@Composable
private fun RowScope.SignalTile(kind: SignalKind, onTell: () -> Unit) {
    val c = Pitwall.colors
    val hold = if (kind == SignalKind.Help) rememberHold("Send", onTell) else null
    Column(
        Modifier.weight(1f).fillMaxHeight().heightIn(min = 112.dp).clip(RoundedCornerShape(28.dp)).background(c.bg2)
            .then(if (hold != null) Modifier.holdToConfirm(hold) else Modifier.clickable(role = Role.Button, onClickLabel = "Send", onClick = onTell))
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("signal-${kind.name.lowercase(Locale.ENGLISH)}"),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Icon(signalIcon(kind), contentDescription = null, tint = signalColor(kind), modifier = Modifier.size(30.dp))
        Column(Modifier.padding(top = 10.dp)) {
            BasicText(signalName(kind), style = Pitwall.type.bodyStrong.copy(fontSize = 18.sp, lineHeight = 24.sp, color = c.text1))
            BasicText(if (hold?.holding == true) "Keep holding" else signalHint(kind), style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text3))
        }
    }
}

/** The card a signal is told in: an icon, two lines, and what to do about it. */
@Composable
internal fun SignalCard(icon: ImageVector, tint: Color, title: String, sub: String?, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val c = Pitwall.colors
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier.fillMaxWidth().heightIn(min = 72.dp).clip(shape).background(c.bg2).border(1.5.dp, tint.copy(alpha = 0.4f), shape)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(30.dp))
        Column(Modifier.weight(1f)) {
            BasicText(title, style = Pitwall.type.bodyStrong.copy(fontSize = 19.sp, lineHeight = 24.sp, color = c.text1))
            if (sub != null) BasicText(sub, style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text2))
        }
        action?.invoke()
    }
}

/** This rider's own signal, with a way to take it back. "Seen by" counts phones that have it, not riders who looked. */
@Composable
internal fun SentCard(mine: MySignal, onTakeBack: () -> Unit, modifier: Modifier = Modifier) {
    val sub = when {
        !mine.sent -> "Not sent yet"
        mine.outOf == 0 -> "Nobody else is on the ride yet"
        else -> "Seen by ${mine.gotBy} of ${mine.outOf}"
    }
    SignalCard(
        signalIcon(mine.kind), if (mine.sent) Pitwall.colors.accent else Pitwall.colors.text3,
        if (mine.sent) "${signalName(mine.kind)} sent" else signalName(mine.kind), sub, modifier.testTag("signal-sent"),
    ) { PillButton("Take back", onTakeBack, Modifier.testTag("signal-take-back"), style = PillStyle.Secondary, minHeight = Touch.cockpit) }
}
