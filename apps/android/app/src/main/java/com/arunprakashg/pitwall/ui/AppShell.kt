package com.arunprakashg.pitwall.ui

import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.outlined.Science
import androidx.compose.ui.text.style.TextOverflow
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.Touch
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.CompositionLocalProvider
import com.arunprakashg.pitwall.ui.common.LocalBarClearance
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Garage
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.ui.cockpit.CockpitLayout
import com.arunprakashg.pitwall.ui.cockpit.CockpitTheme
import com.arunprakashg.pitwall.ui.cockpit.CockpitScreen
import com.arunprakashg.pitwall.ui.alerts.AlertSettingsScreen
import com.arunprakashg.pitwall.ui.alerts.RainCheckScreen
import com.arunprakashg.pitwall.ui.alerts.SpokenAlertsScreen
import com.arunprakashg.pitwall.ui.alerts.AlertsScreen
import com.arunprakashg.pitwall.ui.findbike.FindBikeScreen
import com.arunprakashg.pitwall.ui.fuel.FuelScreen
import com.arunprakashg.pitwall.ui.garage.GarageScreen
import com.arunprakashg.pitwall.ui.groups.GroupDetailScreen
import com.arunprakashg.pitwall.ui.groups.GroupsScreen
import com.arunprakashg.pitwall.ui.groups.LiveRideScreen
import com.arunprakashg.pitwall.ui.health.HealthScreen
import com.arunprakashg.pitwall.ui.insights.InsightPage
import com.arunprakashg.pitwall.ui.insights.InsightPageScreen
import com.arunprakashg.pitwall.ui.insights.InsightsScreen
import com.arunprakashg.pitwall.ui.launch.LaunchScreen
import com.arunprakashg.pitwall.ui.logbook.LogbookScreen
import com.arunprakashg.pitwall.ui.logbook.RideDetailScreen
import com.arunprakashg.pitwall.ui.cluster.ClusterScreen
import com.arunprakashg.pitwall.ui.diagnostics.DiagnosticsScreen
import com.arunprakashg.pitwall.ui.learn.LearnScreen
import com.arunprakashg.pitwall.ui.live.LiveDataScreen
import com.arunprakashg.pitwall.ui.firstrun.PairingStep
import com.arunprakashg.pitwall.ui.firstrun.PersonalizeStep

/** Every place the app can be. Tabs sit at the root of the back stack. */
sealed interface Route {
    val tab: Boolean get() = false
    data object Garage : Route { override val tab get() = true }
    data object Logbook : Route { override val tab get() = true }
    data object Insights : Route { override val tab get() = true }
    data object Settings : Route { override val tab get() = true }
    data object Cockpit : Route
    data object LiveData : Route
    data object Trips : Route
    /** Route files to follow, the ones opened before first. */
    data object PlannedRoutes : Route
    data class PlannedRoute(val id: Long) : Route
    /** A GPX file another app handed over. Not kept over a restart: the permission to read it is gone by then. */
    data class OpenGpx(val uri: String) : Route
    /** The trip meters the rider starts and resets by hand. */
    data object TripMeters : Route
    data object Records : Route
    data object Fuel : Route
    data object FuelPrices : Route
    data object RunningCosts : Route
    /** What 1% of the fuel gauge holds, and the fill-ups that say so. */
    data object Gauge : Route
    data object Health : Route
    /** Every chain lube the rider logged. */
    data object PastLubes : Route
    data object Alerts : Route
    data object LaunchTimer : Route
    data object FindBike : Route
    data object Diagnostics : Route
    data object Cluster : Route
    data object Learn : Route
    data object Personalize : Route
    data object PairBike : Route
    data object AddBike : Route
    data object YourBike : Route
    data object BikeLook : Route
    /** A PDF of the bike's history, for a buyer or a workshop. */
    data object HistoryReport : Route
    data object CallsMusic : Route
    /** What the cluster may show but nobody has confirmed on a bike: directions, now playing, a message. */
    data object Experimental : Route
    /** The speed alert's old page; it now opens the alert settings, where its controls live. */
    data object SpeedAlert : Route
    /** What raises an alert, behind the gear on Alerts. */
    data object AlertSettings : Route
    /** Which of them are read out in the headset. */
    data object SpokenAlerts : Route
    data object LowFuel : Route
    /** The forecast looked up when the bike comes on, off by default. */
    data object RainCheck : Route
    data object YourData : Route
    data object Automations : Route
    data object ActionCamera : Route
    data object Integrations : Route
    /** [share] opens the share sheet once the ride loads (from the "Ride saved" notification). */
    data class RideDetail(val id: Long, val share: Boolean = false) : Route
    /** A route ridden again and again, by any ride on it. */
    data class RegularRoute(val rideId: Long) : Route
    /** One day from the logbook's calendar, as days since 1970. */
    data class LogDay(val day: Long) : Route
    /** Several days' rides as one; [EditLongTrip] with 0 makes a new one. */
    data class LongTrip(val id: Long) : Route
    data class EditLongTrip(val id: Long) : Route
    /** The regular routes the rider left out. */
    data object LeftOutRoutes : Route
    /** One worked-out trip, by its first ride's uuid. */
    data class TripDetail(val key: String) : Route
    /** A record in the record book, by its key. */
    data class RecordDetail(val kind: String) : Route
    /** The card for a month of riding, "2026-12". */
    /** A month's card, or with [year] the year's; the screen switches between the two. */
    /** A page behind one of Insights' tiles. */
    data class Insight(val page: InsightPage) : Route
    data class ShareMonth(val month: String, val year: Boolean = false) : Route
    /** The record a ride just set, opened as it is saved or from the notification. */
    data class NewRecord(val rideId: Long) : Route
    /** "Did you come off?", and what the rider adds once they said yes. */
    data class Crash(val uuid: String) : Route
    /** Adding a document under a bike's profile. */
    data class AddDocument(val bikeId: Long) : Route
    data class Document(val id: String) : Route
    data object Groups : Route
    data class Join(val token: String) : Route
    data class Group(val id: String) : Route
    data class LiveRide(val session: String) : Route

    companion object {
        fun save(r: Route): String = when (r) {
            is RideDetail -> "RideDetail:${r.id}"
            is RegularRoute -> "RegularRoute:${r.rideId}"
            is LogDay -> "LogDay:${r.day}"
            is LongTrip -> "LongTrip:${r.id}"
            is EditLongTrip -> "EditLongTrip:${r.id}"
            is RecordDetail -> "Record:${r.kind}"
            is TripDetail -> "Trip:${r.key}"
            is ShareMonth -> "ShareMonth:${r.month}${if (r.year) ":year" else ""}"
            is Insight -> "Insight:${r.page.name}"
            is NewRecord -> "NewRecord:${r.rideId}"
            is Crash -> "Crash:${r.uuid}"
            is AddDocument -> "AddDocument:${r.bikeId}"
            is Document -> "Document:${r.id}"
            is PlannedRoute -> "PlannedRoute:${r.id}"
            is OpenGpx -> PlannedRoutes.toString()
            is Join -> "Join:${r.token}"
            is Group -> "Group:${r.id}"
            is LiveRide -> "LiveRide:${r.session}"
            else -> r.toString()
        }
        fun restore(s: String): Route = when {
            s.startsWith("Join:") -> Join(s.substringAfter(':'))
            s.startsWith("Group:") -> Group(s.substringAfter(':'))
            s.startsWith("LiveRide:") -> LiveRide(s.substringAfter(':'))
            s == "Groups" -> Groups
            // The public leaderboard and profiles went with sign-in; a back stack saved before that lands on Groups.
            s == "Ranking" || s.startsWith("Profile:") -> Groups
            s.startsWith("RideDetail:") -> RideDetail(s.substringAfter(':').toLong())
            s.startsWith("Share:") -> RideDetail(s.substringAfter(':').toLong(), share = true)
            s.startsWith("RegularRoute:") -> RegularRoute(s.substringAfter(':').toLong())
            s.startsWith("LogDay:") -> LogDay(s.substringAfter(':').toLong())
            s.startsWith("LongTrip:") -> LongTrip(s.substringAfter(':').toLong())
            s.startsWith("EditLongTrip:") -> EditLongTrip(s.substringAfter(':').toLong())
            s.startsWith("Record:") -> RecordDetail(s.substringAfter(':'))
            s.startsWith("Trip:") -> TripDetail(s.substringAfter(':'))
            s.startsWith("ShareMonth:") -> s.split(':').let { ShareMonth(it[1], year = it.size > 2) }
            s.startsWith("Insight:") -> InsightPage.entries.firstOrNull { it.name == s.substringAfter(':') }?.let(::Insight) ?: Insights
            s.startsWith("NewRecord:") -> NewRecord(s.substringAfter(':').toLong())
            s.startsWith("Crash:") -> Crash(s.substringAfter(':'))
            s.startsWith("AddDocument:") -> AddDocument(s.substringAfter(':').toLong())
            s.startsWith("Document:") -> Document(s.substringAfter(':'))
            s.startsWith("PlannedRoute:") -> PlannedRoute(s.substringAfter(':').toLong())
            // A route this build doesn't know (an older or newer back stack) lands on Settings rather than crashing.
            else -> listOf(
                Garage, Logbook, Insights, Settings, Cockpit, LiveData, Trips, PlannedRoutes, TripMeters, Records, Fuel, FuelPrices, RunningCosts, Gauge, Health, PastLubes, Alerts, LaunchTimer, FindBike,
                Diagnostics, Cluster, Learn, Personalize, PairBike, AddBike, YourBike, BikeLook, HistoryReport, CallsMusic, Experimental, SpeedAlert, AlertSettings, SpokenAlerts, LowFuel, RainCheck, YourData, Automations, Integrations, ActionCamera, LeftOutRoutes,
            ).firstOrNull { it.toString() == s } ?: Settings
        }
    }
}

class ShellState(
    val paired: Boolean,
    val link: LinkState,
    val bikeName: String?,
    val bikeAddress: String?,
    val demoOn: Boolean,
    val cockpitLayout: CockpitLayout,
    val cockpitTheme: CockpitTheme,
)

class ShellActions(
    val onDemoToggle: (Boolean) -> Unit,
    val onBikeChanged: () -> Unit,
    val onCockpitLayout: (CockpitLayout) -> Unit,
    val onCockpitTheme: (CockpitTheme) -> Unit,
)

private const val SLIDE_MS = 320
/** How far the page underneath moves while the top one slides: a fraction of the width. */
private const val UNDER_SHIFT = 0.25f

/** Push: the new page slides in from the right while the old one eases left and dims. */
private fun pushSlide(): ContentTransform =
    (slideInHorizontally(tween(SLIDE_MS, easing = FastOutSlowInEasing)) { it }) togetherWith
        (slideOutHorizontally(tween(SLIDE_MS, easing = FastOutSlowInEasing)) { -(it * UNDER_SHIFT).toInt() } +
            fadeOut(tween(SLIDE_MS), targetAlpha = 0.6f))

/** Back, by button or gesture: the reverse, with the leaving page drawn on top as it slides away. */
private fun popSlide(): ContentTransform =
    ContentTransform(
        slideInHorizontally(tween(SLIDE_MS, easing = FastOutSlowInEasing)) { -(it * UNDER_SHIFT).toInt() } +
            fadeIn(tween(SLIDE_MS), initialAlpha = 0.6f),
        slideOutHorizontally(tween(SLIDE_MS, easing = FastOutSlowInEasing)) { it },
        targetContentZIndex = -1f,
    )

/** Switching tabs replaces the root, so it cross-fades instead of sliding. */
private val TAB_SWAP = NavDisplay.transitionSpec { fadeIn(tween(180)) togetherWith fadeOut(tween(180)) }

/** Space the floating bottom bar takes above the navigation bar; screens end their scroll area here. */
private val BAR_CLEARANCE = 96.dp

@Composable
fun AppShell(
    state: ShellState,
    actions: ShellActions,
    start: Route = Route.Garage,
    deepLink: Route? = null,
    onDeepLinkOpened: () -> Unit = {},
) {
    // NavDisplay keeps each entry's content from first composition; read the latest state through these.
    val stateRef = rememberUpdatedState(state)
    val actionsRef = rememberUpdatedState(actions)
    val backStack = rememberSaveable(
        saver = listSaver(save = { s -> s.map(Route::save) }, restore = { names -> mutableStateListOf(*names.map(Route::restore).toTypedArray()) }),
    ) { mutableStateListOf(start) }

    fun go(r: Route) {
        if (r.tab) { backStack.clear(); backStack.add(r) } else backStack.add(r)
    }
    fun back() { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) }

    // From a notification, widget or tile: the screen sits on top of the garage, so Back goes home.
    LaunchedEffect(deepLink) {
        val to = deepLink ?: return@LaunchedEffect
        backStack.clear()
        if (!to.tab) backStack.add(Route.Garage)
        backStack.add(to)
        onDeepLinkOpened()
    }

    // A hard knock while the app is on screen: the question goes over whatever is open, so Back returns to it.
    val screen = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(screen) {
        screen.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            com.arunprakashg.pitwall.alerts.CrashCheck.open.collect { go(Route.Crash(it)) }
        }
    }

    val current = backStack.last()
    ReviewAfterRide(calm = current == Route.Garage || current == Route.Logbook || current is Route.RideDetail)
    // The tab the bar highlights while it fades out over a pushed screen.
    val lastTab = backStack.lastOrNull { it.tab } ?: Route.Garage
    Box(Modifier.fillMaxSize().background(Pitwall.colors.bg0).semantics { testTagsAsResourceId = true }) {
        NavDisplay(
            backStack = backStack,
            onBack = { back() },
            transitionSpec = { pushSlide() },
            popTransitionSpec = { popSlide() },
            predictivePopTransitionSpec = { popSlide() },
            entryProvider = { route ->
                // Tabs swap in place; pushed screens slide in over the one below.
                NavEntry(route, metadata = if (route.tab) TAB_SWAP else emptyMap()) {
                    val state = stateRef.value
                    val actions = actionsRef.value
                    val pushed = Modifier.statusBarsPadding().navigationBarsPadding()
                    val clearance = if (route.tab) BAR_CLEARANCE + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp
                    // While the demo bike runs, the tab screens carry one banner above them. It takes the status bar
                    // inset, so the screen below doesn't pad for it again. The cockpit has its own DEMO chip.
                    val banner = route.tab && state.demoOn
                    Column(Modifier.fillMaxSize().background(Pitwall.colors.bg0)) {
                    if (banner) DemoBanner(onStop = { actionsRef.value.onDemoToggle(false) }, modifier = Modifier.statusBarsPadding())
                    Box(Modifier.fillMaxWidth().weight(1f).then(if (banner) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)) { CompositionLocalProvider(LocalBarClearance provides clearance) {
                    when (route) {
                        Route.Garage -> GarageScreen(
                            modifier = Modifier,
                            paired = state.paired, link = state.link, demoOn = state.demoOn,
                            onOpenCockpit = { go(Route.Cockpit) },
                            onDemoToggle = actions.onDemoToggle,
                            onOpenRide = { go(Route.RideDetail(it)) },
                            onOpenSettings = { go(Route.Settings) },
                            onOpenYourBike = { go(Route.YourBike) },
                            onAddBike = { go(if (state.paired) Route.AddBike else Route.PairBike) }, onBikeChanged = actions.onBikeChanged,
                            onOpenTrips = { go(Route.Trips) },
                            onOpenRecords = { go(Route.Records) },
                            onOpenFuel = { go(Route.Fuel) },
                            onOpenHealth = { go(Route.Health) },
                            onOpenAlerts = { go(Route.Alerts) },
                            onOpenLaunch = { go(Route.LaunchTimer) },
                            onOpenFindBike = { go(Route.FindBike) },
                            onOpenCluster = { go(Route.Cluster) },
                            onOpenLearn = { go(Route.Learn) },
                            onOpenCamera = { go(Route.ActionCamera) },
                            onOpenLook = { go(Route.BikeLook) },
                        )
                        Route.Insights -> InsightsScreen(
                            Modifier.statusBarsPadding(), onShareMonth = { month, year -> go(Route.ShareMonth(month.toString(), year)) },
                            onOpenHealth = { go(Route.Health) }, onOpen = { go(Route.Insight(it)) },
                        )
                        is Route.Insight -> InsightPageScreen(route.page, onBack = { back() }, modifier = pushed)
                        is Route.ShareMonth -> com.arunprakashg.pitwall.ui.insights.ShareMonthScreen(
                            java.time.YearMonth.parse(route.month), startWithYear = route.year, onBack = { back() }, modifier = pushed,
                        )
                        Route.Records -> com.arunprakashg.pitwall.ui.records.RecordsScreen(
                            onBack = { back() }, modifier = pushed,
                            onOpenRecord = { go(Route.RecordDetail(it.key)) }, onOpenLaunch = { go(Route.LaunchTimer) },
                        )
                        is Route.RecordDetail -> com.arunprakashg.pitwall.ui.records.Kind.of(route.kind)?.let { k ->
                            com.arunprakashg.pitwall.ui.records.RecordDetailScreen(
                                k, onBack = { back() }, onOpenRide = { go(Route.RideDetail(it)) }, onShareRide = { go(Route.RideDetail(it, share = true)) }, modifier = pushed,
                            )
                        } ?: LaunchedEffect(Unit) { back() }
                        is Route.NewRecord -> com.arunprakashg.pitwall.ui.records.NewRecordScreen(
                            route.rideId, onClose = { back() },
                            onShare = { go(Route.RideDetail(route.rideId, share = true)) }, onOpenRide = { go(Route.RideDetail(route.rideId)) }, modifier = pushed,
                        )
                        Route.Trips -> com.arunprakashg.pitwall.ui.trips.AutoTripsScreen(
                            onBack = { back() }, onOpenTrip = { go(Route.TripDetail(it)) }, onOpenMeters = { go(Route.TripMeters) },
                            onOpenPlanned = { go(com.arunprakashg.pitwall.routes.PlannedRide.following.value?.let { Route.PlannedRoute(it.id) } ?: Route.PlannedRoutes) }, modifier = pushed,
                        )
                        Route.PlannedRoutes -> com.arunprakashg.pitwall.ui.routes.PlannedRoutesScreen(null, onBack = { back() }, onOpen = { go(Route.PlannedRoute(it)) }, modifier = pushed)
                        is Route.OpenGpx -> com.arunprakashg.pitwall.ui.routes.PlannedRoutesScreen(
                            route.uri, onBack = { back() }, onOpen = { id -> if (backStack.lastOrNull() == route) { back(); go(Route.PlannedRoutes) }; go(Route.PlannedRoute(id)) }, modifier = pushed,
                        )
                        is Route.PlannedRoute -> com.arunprakashg.pitwall.ui.routes.PlannedRouteScreen(route.id, onBack = { back() }, modifier = pushed)
                        Route.TripMeters -> com.arunprakashg.pitwall.ui.trips.TripsScreen(onBack = { back() }, modifier = pushed)
                        is Route.TripDetail -> com.arunprakashg.pitwall.ui.trips.TripDetailScreen(
                            route.key, onBack = { back() }, onOpenRide = { go(Route.RideDetail(it)) }, modifier = pushed,
                        )
                        Route.Fuel -> FuelScreen(onBack = { back() }, modifier = pushed, onOpenPrices = { go(Route.FuelPrices) }, onOpenGauge = { go(Route.Gauge) }, onOpenCosts = { go(Route.RunningCosts) })
                        Route.RunningCosts -> com.arunprakashg.pitwall.ui.costs.RunningCostsScreen(onBack = { back() }, modifier = pushed)
                        Route.Gauge -> com.arunprakashg.pitwall.ui.fuel.GaugeScreen(onBack = { back() }, modifier = pushed)
                        Route.FuelPrices -> com.arunprakashg.pitwall.ui.fuel.FuelPricesScreen(onBack = { back() }, modifier = pushed)
                        Route.Health -> HealthScreen(
                            onBack = { back() }, modifier = pushed, onOpenPastLubes = { go(Route.PastLubes) },
                            onAddDocument = { go(Route.AddDocument(it)) }, onOpenDocument = { go(Route.Document(it)) },
                            onOpenAlertSettings = { go(Route.AlertSettings) },
                        )
                        Route.PastLubes -> com.arunprakashg.pitwall.ui.health.PastLubesScreen(onBack = { back() }, modifier = pushed)
                        Route.Alerts -> AlertsScreen(
                            onBack = { back() }, onOpenRide = { go(Route.RideDetail(it)) }, onOpenSettings = { go(Route.AlertSettings) }, onOpenCrash = { go(Route.Crash(it)) }, modifier = pushed,
                        )
                        is Route.Crash -> com.arunprakashg.pitwall.ui.alerts.CrashScreen(route.uuid, onBack = { back() }, modifier = pushed)
                        Route.LaunchTimer -> LaunchScreen(onBack = { back() }, modifier = pushed)
                        Route.FindBike -> FindBikeScreen(onBack = { back() }, modifier = pushed)
                        Route.Diagnostics -> DiagnosticsScreen(onBack = { back() }, onOpenLiveData = { go(Route.LiveData) }, modifier = pushed)
                        Route.Learn -> LearnScreen(onBack = { back() }, modifier = pushed)
                        Route.Cluster -> ClusterScreen(onBack = { back() }, onOpenInspector = { go(Route.Diagnostics) }, modifier = pushed)
                        Route.Logbook -> LogbookScreen(
                            onOpenRide = { go(Route.RideDetail(it)) },
                            onOpenRecord = { go(Route.RecordDetail(it.key)) },
                            onOpenLaunch = { go(Route.LaunchTimer) },
                            onOpenRoute = { go(Route.RegularRoute(it)) },
                            onOpenTrip = { go(Route.LongTrip(it)) },
                            onMakeTrip = { go(Route.EditLongTrip(0)) },
                            onOpenDay = { go(Route.LogDay(it)) },
                            modifier = Modifier.statusBarsPadding(),
                        )
                        is Route.RideDetail -> RideDetailScreen(route.id, onBack = { back() }, modifier = Modifier.statusBarsPadding().navigationBarsPadding(), autoShare = route.share, onOpenRoute = { go(Route.RegularRoute(it)) }, onOpenCrash = { go(Route.Crash(it)) })
                        is Route.RegularRoute -> com.arunprakashg.pitwall.ui.logbook.RegularRouteScreen(route.rideId, onBack = { back() }, modifier = pushed)
                        is Route.LogDay -> com.arunprakashg.pitwall.ui.logbook.LogDayScreen(route.day, onBack = { back() }, onOpenRide = { go(Route.RideDetail(it)) }, modifier = pushed)
                        is Route.LongTrip -> com.arunprakashg.pitwall.ui.longtrip.LongTripScreen(
                            route.id, onBack = { back() }, onOpenRide = { go(Route.RideDetail(it)) }, onEdit = { go(Route.EditLongTrip(route.id)) }, modifier = pushed,
                        )
                        is Route.EditLongTrip -> com.arunprakashg.pitwall.ui.longtrip.EditLongTripScreen(
                            route.id, onBack = { back() }, onSaved = { id -> back(); if (route.id == 0L) go(Route.LongTrip(id)) }, modifier = pushed,
                        )
                        Route.LeftOutRoutes -> com.arunprakashg.pitwall.ui.logbook.LeftOutRoutesScreen(onBack = { back() }, modifier = pushed)
                        Route.Settings -> SettingsScreen(
                            bikeName = state.bikeName, bikeAddress = state.bikeAddress, link = state.link,
                            theme = state.cockpitTheme,
                            onPair = { go(Route.PairBike) },   // no bike paired: the live connect screen
                            onOpenYourBike = { go(Route.YourBike) },
                            onOpenCallsMusic = { go(Route.CallsMusic) },
                            onOpenYourData = { go(Route.YourData) },
                            onOpenAlerts = { go(Route.Alerts) },
                            onOpenExperimental = { go(Route.Experimental) },
                            onOpenDiagnostics = { go(Route.Diagnostics) },
                            onOpenIntegrations = { go(Route.Integrations) },
                            onOpenFuelPrices = { go(Route.FuelPrices) },
                            onOpenLeftOutRoutes = { go(Route.LeftOutRoutes) },
                            onOpenPersonalize = { go(Route.Personalize) },
                            modifier = Modifier.statusBarsPadding(),
                        )
                        Route.YourBike -> YourBikeScreen(
                            link = state.link,
                            onBack = { back() }, onAddBike = { go(if (state.paired) Route.AddBike else Route.PairBike) }, onOpenLearn = { go(Route.Learn) },
                            onAddDocument = { go(Route.AddDocument(it)) }, onOpenDocument = { go(Route.Document(it)) },
                            onOpenReport = { go(Route.HistoryReport) }, onBikeChanged = actions.onBikeChanged, modifier = pushed,
                        )
                        Route.BikeLook -> com.arunprakashg.pitwall.ui.look.BikeLookScreen(onBack = { back() }, modifier = pushed)
                        Route.HistoryReport -> com.arunprakashg.pitwall.ui.report.HistoryReportScreen(onBack = { back() }, modifier = pushed)
                        is Route.AddDocument -> com.arunprakashg.pitwall.ui.documents.AddDocumentScreen(route.bikeId, onBack = { back() }, modifier = pushed)
                        is Route.Document -> com.arunprakashg.pitwall.ui.documents.DocumentScreen(route.id, onBack = { back() }, modifier = pushed)
                        Route.AddBike -> AddBikeScreen(
                            onBack = { back() }, onDone = { actions.onBikeChanged(); back() }, modifier = pushed,
                        )
                        Route.CallsMusic -> com.arunprakashg.pitwall.ui.cluster.CallsMusicScreen(
                            onBack = { back() }, onOpenExperimental = { go(Route.Experimental) }, modifier = pushed,
                        )
                        Route.Experimental -> com.arunprakashg.pitwall.ui.cluster.ExperimentalScreen(
                            onBack = { back() }, onOpenDiagnostics = { go(Route.Diagnostics) }, modifier = pushed,
                        )
                        Route.SpeedAlert, Route.AlertSettings -> AlertSettingsScreen(onBack = { back() }, modifier = pushed, onOpenSpoken = { go(Route.SpokenAlerts) }, onOpenRain = { go(Route.RainCheck) }, onOpenLowFuel = { go(Route.LowFuel) })
                        Route.LowFuel -> com.arunprakashg.pitwall.ui.alerts.LowFuelScreen(onBack = { back() }, modifier = pushed)
                        Route.SpokenAlerts -> SpokenAlertsScreen(onBack = { back() }, modifier = pushed)
                        Route.RainCheck -> RainCheckScreen(onBack = { back() }, modifier = pushed)
                        Route.YourData -> YourDataScreen(onBack = { back() }, modifier = pushed)
                        Route.Automations -> AutomationsScreen(onBack = { back() }, modifier = pushed)
                        Route.Integrations -> IntegrationsScreen(
                            onBack = { back() },
                            onOpenCluster = { go(Route.Cluster) },
                            onOpenGroups = { go(Route.Groups) },
                            onOpenCallsMusic = { go(Route.CallsMusic) },
                            onOpenExperimental = { go(Route.Experimental) },
                            onOpenAutomations = { go(Route.Automations) },
                            onOpenCamera = { go(Route.ActionCamera) },
                            modifier = pushed,
                        )
                        Route.ActionCamera -> ActionCameraScreen(onBack = { back() }, modifier = pushed)
                        Route.Personalize -> PersonalizeStep(
                            step = 0, theme = state.cockpitTheme, onTheme = actions.onCockpitTheme,
                            onBack = { back() }, onDone = { back() },
                        )
                        Route.PairBike -> PairingStep(
                            step = 0, onBack = { actions.onBikeChanged(); back() },
                            onDone = { actions.onBikeChanged(); back() }, onSkip = { actions.onBikeChanged(); back() },
                        )
                        Route.Groups -> GroupsScreen(onBack = { back() }, onOpenGroup = { go(Route.Group(it)) }, modifier = pushed)
                        is Route.Join -> GroupsScreen(onBack = { back() }, onOpenGroup = { back(); go(Route.Group(it)) }, joinToken = route.token, modifier = pushed)
                        is Route.Group -> GroupDetailScreen(route.id, onBack = { back() }, onOpenLive = { go(Route.LiveRide(it)) }, modifier = pushed)
                        is Route.LiveRide -> LiveRideScreen(route.session, onBack = { back() }, modifier = pushed)
                        Route.LiveData -> LiveDataScreen(onBack = { back() }, onOpenInspector = { go(Route.Diagnostics) }, modifier = pushed)
                        Route.Cockpit -> CockpitScreen(
                            layout = state.cockpitLayout, theme = state.cockpitTheme,
                            onLayoutChange = actions.onCockpitLayout, onThemeChange = actions.onCockpitTheme,
                            onLeave = { back() },
                        )
                    }
                    } }
                    }
                }
            },
        )
        // Fades with the page slide instead of vanishing the moment a screen is pushed.
        AnimatedVisibility(
            current.tab, Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(SLIDE_MS)), exit = fadeOut(tween(SLIDE_MS / 2)),
        ) {
            BottomBar(if (current.tab) current else lastTab, onSelect = { go(it) })
        }
    }
}

/** One thin line at the top of the tabs while the demo bike runs, with a way to stop it. */
@Composable
private fun DemoBanner(onStop: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    Row(
        modifier
            .fillMaxWidth()
            .background(c.bg1)
            .heightIn(min = Touch.standard + 8.dp)
            .padding(start = 24.dp, end = 12.dp)
            .testTag("demo-banner"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Science, contentDescription = null, tint = c.text2, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        BasicText(
            "Demo bike · invented data",
            Modifier.weight(1f).padding(vertical = 8.dp),
            style = Pitwall.type.bodyStrong.copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text1),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .heightIn(min = Touch.standard)
                .clip(Shapes.pill)
                .clickable(role = Role.Button, onClickLabel = "Stop the demo bike", onClick = onStop)
                .padding(horizontal = 4.dp)
                .testTag("demo-banner-stop"),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.clip(Shapes.pill).background(c.bg3).padding(horizontal = 14.dp, vertical = 6.dp)) {
                BasicText("Stop", style = Pitwall.type.bodyStrong.copy(fontSize = 13.sp, color = c.text1), maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun BottomBar(current: Route, onSelect: (Route) -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    Row(
        modifier
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
            .fillMaxWidth()
            .height(64.dp)
            .shadow(24.dp, RoundedCornerShape(24.dp), ambientColor = Color.Black, spotColor = Color.Black)
            .clip(RoundedCornerShape(24.dp))
            // Glass: content scrolls under the bar and shows through, tinted so the labels stay readable.
            .background(Brush.verticalGradient(listOf(c.bg2.copy(alpha = 0.92f), c.bg1.copy(alpha = 0.96f))))
            .border(1.dp, c.text1.copy(alpha = 0.10f), RoundedCornerShape(24.dp))
            .padding(6.dp)
            .testTag("bottom-bar"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab("Garage", Icons.Outlined.Garage, current == Route.Garage) { onSelect(Route.Garage) }
        Tab("Logbook", Icons.Outlined.Description, current == Route.Logbook) { onSelect(Route.Logbook) }
        Box(
            Modifier.weight(1f).height(52.dp).clickable(role = Role.Button, onClickLabel = "Open the cockpit") { onSelect(Route.Cockpit) },
            contentAlignment = Alignment.Center,
        ) {
            // The cockpit, not a start button: rides record on their own. A red mark shows one is recording.
            val recording by com.arunprakashg.pitwall.rides.Recorder.recording.collectAsState()
            Box(Modifier.size(48.dp).clip(CircleShape).background(c.accentFill), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Speed, contentDescription = "Cockpit", tint = c.onAccent, modifier = Modifier.size(24.dp))
                if (recording != null) {
                    Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp).size(10.dp).clip(CircleShape).background(c.danger).border(1.5.dp, c.accentFill, CircleShape))
                }
            }
        }
        Tab("Insights", Icons.Outlined.BarChart, current == Route.Insights) { onSelect(Route.Insights) }
        Tab("Settings", Icons.Outlined.Tune, current == Route.Settings) { onSelect(Route.Settings) }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Tab(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val c = Pitwall.colors
    Column(
        Modifier
            .weight(1f)
            .height(52.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) c.text1.copy(alpha = 0.06f) else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        val tint = if (selected) c.accent else c.text3
        Icon(icon, contentDescription = null, tint = tint)
        // The bar keeps its height, so the label grows with the phone's text size only up to [MAX_LABEL_SCALE],
        // then shrinks to fit the tab's width: "Settings" whole rather than "Setting".
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(density.fontScale, MAX_LABEL_SCALE))) {
            BasicText(
                label,
                // Clear of the tab's rounded corners, which would trim the first and last letter.
                Modifier.padding(horizontal = 4.dp),
                style = Pitwall.type.bodyStrong.copy(fontSize = 11.sp, lineHeight = 13.sp, letterSpacing = 0.sp, color = tint),
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.sp, stepSize = 0.5.sp),
            )
        }
    }
}

/** How far the tab labels follow the phone's text size; past this they would not fit under the icon. */
private const val MAX_LABEL_SCALE = 1.5f
