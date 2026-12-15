package com.arunprakashg.pitwall.ui

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsBike
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.ViewDay
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arunprakashg.pitwall.account.Account
import com.arunprakashg.pitwall.account.RiderName
import com.arunprakashg.pitwall.cluster.Labs
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.surfaces.WearBridge
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.Status

/**
 * Where each integration stands, read fresh from settings and Android each time. The Integrations page and
 * its row in Settings both read this, so they can't disagree. A feature the rider never turned on is [Status.Off],
 * never [Status.NeedsYou]: amber is only for something switched on that can't work yet.
 */
class IntegrationStates(
    val cluster: Status,
    val groups: Status,
    val headset: Status,
    val nav: Status?,
    val music: Status?,
    val automations: Status,
) {
    val needsYou: Int get() = listOfNotNull(cluster, groups, headset, nav, music, automations).count { it == Status.NeedsYou }

    /** The one dot for the Settings row: amber if anything needs the rider, lime if anything is on. */
    val overall: Status get() = when {
        needsYou > 0 -> Status.NeedsYou
        listOfNotNull(cluster, groups, headset, nav, music, automations).any { it == Status.On } -> Status.On
        else -> Status.Off
    }

    companion object {
        fun read(context: Context): IntegrationStates {
            val s = Settings(context)
            val model = BikeRepository.model.value
            val listener = Labs.isListenerEnabled(context)
            fun needsListener(on: Boolean) = when {
                !on -> Status.Off
                listener -> Status.On
                else -> Status.NeedsYou
            }
            return IntegrationStates(
                cluster = if (s.bikeAddress != null && model.clusterFeatures) Status.On else Status.Off,
                groups = if (Account(context).exists) Status.On else Status.Off,
                headset = if (s.helmetVolume) Status.On else Status.Off,
                nav = if (model.clusterFeatures) needsListener(s.labsNav) else null,
                music = if (model.clusterFeatures) needsListener(s.labsMusic) else null,
                automations = if (s.automationEvents) Status.On else Status.Off,
            )
        }
    }
}

/** Twistgrip's Play listing, where the watch app installs from. */
private fun openPlayListing(context: Context) {
    val id = context.packageName.removeSuffix(".debug")
    val market = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=$id"))
    val web = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/apps/details?id=$id"))
    runCatching { context.startActivity(market) }.recoverCatching { context.startActivity(web) }
}

/** The words at the end of a row, so colour is never the only sign. */
private fun said(status: Status, on: String = "ON", off: String = "OFF", needs: String = "ALLOW") = when (status) {
    Status.On -> on
    Status.NeedsYou -> needs
    Status.Off -> off
}

/** Everything Twistgrip works with besides the bike, each row with a dot for where it stands. */
@Composable
fun IntegrationsScreen(
    onBack: () -> Unit,
    onOpenCluster: () -> Unit,
    onOpenGroups: () -> Unit,
    onOpenCallsMusic: () -> Unit,
    onOpenAutomations: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val model by BikeRepository.model.collectAsState()
    var states by remember { mutableStateOf(IntegrationStates.read(context)) }
    var refresh by remember { mutableIntStateOf(0) }
    // Notification access and the rest change in other screens and in Android's settings: read again on return.
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    LaunchedEffect(refresh, model) { states = IntegrationStates.read(context) }
    // One look for a connected watch when the page opens. Null until it answers.
    var watch by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { watch = WearBridge.linked(context) }
    val name = remember(refresh) { RiderName.get(context) }

    fun color(status: Status) = when (status) {
        Status.On -> c.accent
        Status.NeedsYou -> c.warn
        Status.Off -> c.text3
    }

    DetailScaffold(
        title = "Integrations",
        tag = "integrations-page",
        onBack = onBack,
        modifier = modifier,
        subtitle = "Things Twistgrip works with, besides your bike.",
    ) {
        SectionHeader("ON THE BIKE")
        GroupCard {
            val st = states.cluster
            NavRow(
                "Cluster display",
                when {
                    !model.clusterFeatures -> "This model's display doesn't take text from the phone"
                    st == Status.On -> "Your name at switch-on, calls, music and arrows"
                    else -> "Pair your bike to put your name on its display"
                },
                Icons.Outlined.ViewDay, "open-cluster", onOpenCluster, first = true,
                trailing = said(st), trailingColor = color(st), status = st,
            )
        }

        SectionHeader("RIDING TOGETHER")
        GroupCard {
            val st = states.groups
            NavRow(
                "Group rides",
                if (st == Status.On && name.isNotBlank()) "Riding as $name" else "Ride with friends. No sign-in needed",
                Icons.Outlined.Groups, "open-groups", onOpenGroups, first = true,
                trailing = said(st, off = "SET UP"), trailingColor = c.accent, status = st,
            )
        }

        SectionHeader("AUDIO")
        GroupCard {
            val st = states.headset
            NavRow(
                "Bluetooth headset",
                if (st == Status.On) "Volume follows your speed" else "Music can get louder as you speed up",
                Icons.Outlined.Headphones, "open-headset", onOpenCallsMusic, first = true,
                trailing = said(st), trailingColor = color(st), status = st,
            )
        }

        SectionHeader("ON YOUR WRIST")
        GroupCard {
            val st = if (watch == true) Status.On else Status.Off
            NavRow(
                "Wear OS watch",
                when (watch) {
                    null -> "Looking for your watch"
                    true -> "Speed, fuel and alerts on your wrist"
                    false -> "Install Twistgrip on your watch from Play"
                },
                Icons.Outlined.Watch, "integration-watch", { if (watch == false) openPlayListing(context) }, first = true, chevron = watch == false,
                trailing = when (watch) { null -> null; true -> "LINKED"; false -> "NOT LINKED" },
                trailingColor = color(st), status = if (watch == null) null else st,
            )
        }

        SectionHeader("FROM YOUR PHONE")
        GroupCard {
            var first = true
            states.nav?.let { st ->
                NavRow(
                    "Turn-by-turn arrows",
                    if (st == Status.NeedsYou) "Experimental · needs notification access" else "Experimental · Google Maps directions on the cluster",
                    Icons.Outlined.Navigation, "open-nav-arrows", onOpenCallsMusic, first = first,
                    trailing = said(st), trailingColor = color(st), status = st,
                )
                first = false
            }
            states.music?.let { st ->
                NavRow(
                    "Now playing",
                    if (st == Status.NeedsYou) "Experimental · needs notification access" else "Experimental · the playing song on the cluster",
                    Icons.Outlined.MusicNote, "open-now-playing", onOpenCallsMusic, first = first,
                    trailing = said(st), trailingColor = color(st), status = st,
                )
                first = false
            }
            val st = states.automations
            NavRow(
                "Automations",
                "Tells other apps when the bike connects and rides end",
                Icons.Outlined.AutoMode, "open-automations", onOpenAutomations, first = first,
                trailing = said(st), trailingColor = color(st), status = st,
            )
        }
    }
}

/** The Integrations row in Settings: one dot for all of them, and a count when something needs the rider. */
@Composable
internal fun IntegrationsRow(onOpen: () -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    var states by remember { mutableStateOf(IntegrationStates.read(context)) }
    LifecycleResumeEffect(Unit) {
        states = IntegrationStates.read(context)
        onPauseOrDispose { }
    }
    val n = states.needsYou
    NavRow(
        "Integrations", "Cluster, groups, headset, watch and more",
        Icons.AutoMirrored.Outlined.DirectionsBike, "open-integrations", onOpen, first = true,
        trailing = when (n) { 0 -> null; 1 -> "1 NEEDS YOU"; else -> "$n NEED YOU" },
        trailingColor = c.warn, status = states.overall,
    )
}
