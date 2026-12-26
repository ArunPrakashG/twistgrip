package com.arunprakashg.pitwall.ui.cockpit

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Touch
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.groups.GroupRide
import com.arunprakashg.pitwall.groups.GroupRideView
import com.arunprakashg.pitwall.groups.MySignal
import com.arunprakashg.pitwall.groups.RiderSignal
import com.arunprakashg.pitwall.groups.SignalKind
import com.arunprakashg.pitwall.groups.SignalNews
import com.arunprakashg.pitwall.ui.groups.SentCard
import com.arunprakashg.pitwall.ui.groups.SignalCard
import com.arunprakashg.pitwall.ui.groups.SignalLine
import com.arunprakashg.pitwall.ui.groups.SignalTiles
import com.arunprakashg.pitwall.ui.groups.gapText
import com.arunprakashg.pitwall.ui.groups.rememberElapsed
import com.arunprakashg.pitwall.ui.groups.signalColor
import com.arunprakashg.pitwall.ui.groups.signalIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The part of a group ride the cockpit shows. It changes far less often than the ride itself, which moves every 2 s. */
internal data class CockpitGroup(val others: List<Pair<String, RiderSignal>>, val mine: MySignal?, val news: SignalNews?, val newsWhere: String?)

private fun cockpitGroup(v: GroupRideView?): CockpitGroup? {
    if (v == null || v.ended || !v.takesSignals) return null
    val others = v.signals.map { (short, s) -> (v.riders.firstOrNull { it.short == short }?.name ?: "A rider") to s }
        .sortedWith(compareBy({ it.second.kind != SignalKind.Help }, { -it.second.atMs }))
    val news = v.news?.takeIf { it.fresh() }
    val where = news?.let { n -> v.riders.firstOrNull { it.short == n.short } }?.takeIf { it.gapM != null }?.let(::gapText)?.let {
        when {
            it.endsWith(" behind") -> "$it you"
            it.endsWith(" ahead") -> "$it of you"
            else -> it
        }
    }
    return CockpitGroup(others, v.mine, news, where)
}

/** Null when no group ride is on, or its server doesn't take signals. */
@Composable
internal fun rememberCockpitGroup(): CockpitGroup? {
    val flow = remember { GroupRide.state.map(::cockpitGroup).distinctUntilChanged() }
    val group by flow.collectAsState(remember { cockpitGroup(GroupRide.state.value) })
    LifecycleResumeEffect(Unit) {
        GroupRide.cockpitShowing = true
        onPauseOrDispose { GroupRide.cockpitShowing = false }
    }
    return group
}

/** Opens the four signals. A dot says another rider's signal is standing, red when it's a call for help. */
@Composable
internal fun GroupButton(group: CockpitGroup, open: Boolean, onClick: () -> Unit) {
    val c = Pitwall.colors
    val now = rememberElapsed()
    val standing = group.others.filter { it.second.stands(now) }
    val label = if (open) "Close" else "Tell the group"
    Box(Modifier.testTag("cockpit-group")) {
        Box(
            Modifier.size(Touch.cockpit).clip(CircleShape).background(c.bg2)
                .then(if (open) Modifier.border(2.dp, c.accent, CircleShape) else Modifier)
                .clickable(onClickLabel = label, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            val says = standing.joinToString { "${it.first} ${it.second.kind.says}" }
            Icon(Icons.Outlined.Group, contentDescription = if (says.isEmpty()) label else "$label. $says", tint = if (open) c.accent else c.text1)
        }
        if (standing.isNotEmpty()) {
            val tint = if (standing.any { it.second.kind == SignalKind.Help }) c.danger else c.warn
            Box(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp).size(12.dp).clip(CircleShape).background(tint).testTag("cockpit-group-dot"))
        }
    }
}

/** What has just come in from the group, or how this rider's own signal is doing. Nothing when neither is new. */
@Composable
internal fun SignalNote(group: CockpitGroup?, modifier: Modifier = Modifier) {
    var newsId by remember { mutableStateOf<Int?>(null) }
    val news = group?.news
    LaunchedEffect(news?.id) {
        newsId = news?.id
        if (news == null) return@LaunchedEffect
        delay((news.atMs + SignalNews.SHOWN_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        newsId = null
    }
    // One that's still waiting for a connection stays until it's gone. A sent one makes way for the gauge.
    var ownDone by remember { mutableStateOf(false) }
    val mine = group?.mine
    LaunchedEffect(mine?.id, mine?.sent) {
        ownDone = false
        if (mine?.sent != true) return@LaunchedEffect
        delay(SignalNews.SHOWN_MS)
        ownDone = true
    }
    Box(modifier.fillMaxWidth()) {
        if (news != null && newsId == news.id) SignalCard(
            signalIcon(news.kind), signalColor(news.kind), "${news.name} ${news.kind.says}", group.newsWhere,
            Modifier.padding(top = 12.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive }.testTag("signal-news"),
        ) else if (mine != null && !ownDone) SentCard(mine, GroupRide::takeBack, Modifier.padding(top = 12.dp))
    }
}

/** The four signals in place of the gauges, with the speed still there. It closes by itself. */
@Composable
internal fun SignalPanel(group: CockpitGroup, onClose: () -> Unit, modifier: Modifier = Modifier, wide: Boolean = false) {
    val c = Pitwall.colors
    val now = rememberElapsed()
    val access = LocalAccessibilityManager.current
    var left by remember { mutableIntStateOf(((access?.calculateRecommendedTimeoutMillis(PANEL_MS, containsControls = true) ?: PANEL_MS) / 1000).coerceAtMost(3_600).toInt()) }
    LaunchedEffect(Unit) {
        while (left > 0) { delay(1_000); left-- }
        onClose()
    }
    BackHandler(onBack = onClose)
    Column(modifier.verticalScroll(rememberScrollState()).padding(top = 14.dp, bottom = 16.dp).testTag("signal-panel"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        group.others.filter { it.second.stands(now) }.take(if (wide) 1 else 3).forEach { (name, s) -> SignalLine(s, now, name = name) }
        group.mine?.let { SentCard(it, GroupRide::takeBack) }
        SignalTiles({ GroupRide.tell(it); onClose() }, columns = if (wide) 4 else 2)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpeedReadout(44.sp)
            BasicText(Units.speedUnit, style = Pitwall.type.callout.copy(color = c.text3))
            BasicText(
                if (left > 60) "" else "Closes by itself in $left s", Modifier.weight(1f),
                style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3, textAlign = androidx.compose.ui.text.style.TextAlign.End, fontFeatureSettings = "tnum"),
            )
            if (wide) PillButton("Close", onClose, Modifier.width(176.dp), style = PillStyle.Secondary, minHeight = Touch.cockpit)
        }
        if (!wide) PillButton("Close", onClose, Modifier.fillMaxWidth(), style = PillStyle.Secondary, minHeight = Touch.cockpit)
    }
}

private const val PANEL_MS = 10_000L

/** Gives up [taken] pixels of height by drawing everything a little smaller, so nothing is cut or pushed together. */
internal fun Modifier.shrunkBy(taken: () -> Int) = layout { measurable, constraints ->
    val whole = constraints.maxHeight + taken()
    shrunk(measurable.measure(constraints.copy(minHeight = whole, maxHeight = whole)), constraints.maxHeight)
}

/** Fills the height, or is drawn a little smaller when it needs more than there is: a small phone with navigation buttons. */
internal fun Modifier.shrunkToFit() = layout { measurable, constraints ->
    shrunk(measurable.measure(constraints.copy(minHeight = constraints.maxHeight, maxHeight = Constraints.Infinity)), constraints.maxHeight)
}

private fun MeasureScope.shrunk(placeable: Placeable, room: Int) = layout(placeable.width, room) {
    placeable.placeWithLayer(0, 0) {
        transformOrigin = TransformOrigin(0.5f, 0f)
        scaleX = room.toFloat() / placeable.height
        scaleY = scaleX
    }
}
