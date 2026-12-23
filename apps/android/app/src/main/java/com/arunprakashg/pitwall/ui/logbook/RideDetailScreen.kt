package com.arunprakashg.pitwall.ui.logbook

import com.arunprakashg.pitwall.data.Clock
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.draw.CacheDrawScope
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.data.GaugePoint
import com.arunprakashg.pitwall.data.FuelPrice
import com.arunprakashg.pitwall.data.priceSource
import androidx.compose.material.icons.outlined.LocalGasStation
import com.arunprakashg.pitwall.designsystem.ReduceMotion
import com.arunprakashg.pitwall.designsystem.Motion
import androidx.compose.ui.geometry.lerp
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.common.EconomyText
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.alerts.CrashAnswer
import com.arunprakashg.pitwall.alerts.CrashChecks
import com.arunprakashg.pitwall.data.garage.AlertEvent
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.ui.fuel.FillUpSheet
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.Reads
import com.arunprakashg.pitwall.ui.common.peekLast
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.common.rememberLast
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.HoldButton
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.rides.RideJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Playback rates: ride seconds per real second. */
private val RATES = listOf(30, 60, 120)

/**
 * Something worth jumping to on the timeline. Moments of the same [kind] share one row in the list, headed [group]
 * ("Firm stops"), and open to show each one.
 */
private class Moment(val atMs: Long, val icon: ImageVector, val tone: Color, val title: String, val detail: String, val kind: String, val group: String, val stop: Boolean = false)

@Composable
fun RideDetailScreen(rideId: Long, onBack: () -> Unit, modifier: Modifier = Modifier, autoShare: Boolean = false, onOpenRoute: (Long) -> Unit = {}, onOpenCrash: (String) -> Unit = {}) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val db = remember { PitwallDb.get(context) }
    val dao = db.rides()
    // Opened from a list, the ride is already known: it draws at once, and the row from the database follows.
    val ride by remember(rideId) { dao.observe(rideId) }
        .collectAsState(initial = peekLast<List<Ride>>(Reads.RIDES)?.firstOrNull { it.id == rideId })
    val alerts = rememberLast(Reads.ALERTS) { db.garage().alerts() }.orEmpty()
    // However old: the alerts above stop at the newest 200.
    val knocks by remember { db.garage().alertsOf(AlertKind.CRASH) }.collectAsState(initial = alerts.filter { it.kind == AlertKind.CRASH })
    val spots = rememberLast(Reads.SPOTS) { db.garage().spots() }.orEmpty()
    val every = rememberLast(Reads.RIDES) { dao.finished() }
    val allRides = every.orEmpty()
    val bikes = rememberBikeScope()
    val priced by remember { db.garage().lastPriced(Settings(context).usualFuel) }.collectAsState(initial = null)
    val fills = rememberLast(Reads.FILLS) { db.garage().fillUps() }.orEmpty()
    var fixing by remember { mutableStateOf<Pair<FillUp, String>?>(null) }   // the fill-up open in the sheet, and its heading
    var samples by remember { mutableStateOf<List<Sample>>(emptyList()) }
    var replay by remember { mutableStateOf<Replay?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var splits by remember { mutableIntStateOf(0) }   // loads the samples again after the ride was split
    val sweet = remember(ride?.bikeId) { Settings(context).sweetKmh(ride?.bikeId).takeIf { it > 0 } ?: com.arunprakashg.pitwall.analytics.Eco.DEFAULT_SWEET_KMH }
    LaunchedEffect(rideId, splits) {
        val list = dao.samples(rideId)
        val km = dao.observe(rideId).first()?.distanceKm ?: 0.0
        // A long ride is thousands of samples: everything derived from them is worked out once, off the main thread.
        replay = if (list.isEmpty()) null else withContext(Dispatchers.Default) { Replay.of(list, km, sweet) }
        samples = list; loaded = true
    }
    val scope = rememberCoroutineScope()
    var sharing by rememberSaveable { mutableStateOf(autoShare) }

    val r = ride ?: run {
        Column(
            modifier.fillMaxSize().background(c.bg0).statusBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { LoadingBlock(64.dp); LoadingBlock(240.dp); LoadingBlock(160.dp) }
        return
    }
    if (sharing) {
        BackHandler { sharing = false }
        ShareRideScreen(r, samples, onBack = { sharing = false }, modifier = modifier)
        return
    }

    val gpx = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { RideFiles.writeGpx(r, samples, it) } }
    }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { RideFiles.writeCsv(samples, it) } }
    }
    val video = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val input = VideoExport.load(context, r)
            context.contentResolver.openOutputStream(uri)?.use { VideoExport.write(input, it) }
        }
    }
    val baseName = "ride-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(r.startMs))
    val route = rememberRegularRoutes(every, r.bikeId ?: bikes?.active)?.firstOrNull { it.rides.any { o -> o.id == rideId } }
    val moments = remember(replay, alerts, spots) { replay?.let { moments(r, it, alerts, spots, c) } ?: emptyList() }

    Column(
        modifier.fillMaxSize().background(c.bg0).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).testTag("ride-detail"),
    ) {
        val stops = replay?.stops ?: emptyList()
        val legs = replay?.legs?.takeIf { it.size >= 2 }
        // One stray fix is not a route; older rides were marked as having one all the same.
        val outline = remember(replay) { replay?.let { rp -> rp.route?.takeIf { r.hasRoute }?.let(RideOutline::route) ?: RideOutline.speed(rp.samples) } }
        val heroStops = remember(outline) { replay?.let { rp -> outline?.takeIf { it.isRoute }?.let { o -> rp.stops.map { o.pointAt(indexAt(rp.samples, it.fromMs)) } } } ?: emptyList() }
        RideHero(r, rideTitle(r), outline, heroStops, sidePadding = 24.dp, onBack = onBack) {
            HeroButton(Icons.Outlined.IosShare, "Share this ride") { sharing = true }
            var menu by remember { mutableStateOf(false) }
            Box {
                HeroButton(Icons.Outlined.FileDownload, "Export the ride") { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Export GPX") }, enabled = r.hasRoute, onClick = { menu = false; gpx.launch("$baseName.gpx") })
                    DropdownMenuItem(text = { Text("Export CSV") }, onClick = { menu = false; csv.launch("$baseName.csv") })
                    DropdownMenuItem(text = { Text("Export for video editing") }, onClick = { menu = false; video.launch("$baseName-video.json") })
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HeroStat("Distance", km(r.distanceKm), Units.distUnit, Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "${km(r.distanceKm)} ${Units.distSpoken} ridden" })
            val (ridV, ridU) = hoursOrMinutes(r.durationS.toLong())
            HeroStat("Riding", ridV, ridU, Modifier.weight(1f))
            val (stV, stU) = hoursOrMinutes(stops.sumOf { it.seconds })
            HeroStat("Stopped", stV, stU, Modifier.weight(1f).let { if (stops.isNotEmpty() && legs == null) it.testTag("ride-stops") else it })
        }
        Spacer(Modifier.height(12.dp))
        replay?.unheard?.takeIf { it.isNotEmpty() }?.let { gaps ->
            val (v, u) = hoursOrMinutes(gaps.sumOf { it.seconds })
            BasicText(
                "%.1f %s of this was ridden while the phone wasn't connected, over %s %s. The distance and riding time count it; %s leave it out."
                    .format(Locale.UK, Units.dist(gaps.sumOf { it.km }), Units.distUnit, v, u, if (r.hasRoute) "the speeds, charts and route" else "the speeds and charts"),
                Modifier.padding(bottom = 12.dp).testTag("ride-unheard"), style = Pitwall.type.callout.copy(color = c.text3),
            )
        }
        FuelLine(FuelCost.of(r, allRides, fills, FuelPrice.current(Settings(context), priced)), EconomyText.ofRide(r), GaugePoint.of(r))
        route?.let {
            Spacer(Modifier.height(12.dp))
            RegularRouteCard(r, it) { onOpenRoute(r.id) }
        }

        // The cursor is only read where it is drawn, never here: a replay tick or a scrub redraws the route, timeline and
        // charts, and recomposes the small readouts, but not the page.
        val cursorState = remember { mutableFloatStateOf(1f) }   // 0..1 through the ride
        var cursor by cursorState
        val cursorNow = remember { { cursorState.floatValue } }
        var playing by remember { mutableStateOf(false) }
        var rate by rememberSaveable { mutableIntStateOf(60) }
        // Where the replay stops by itself: the end of the ride, or the end of the leg that was tapped.
        var playTo by remember { mutableFloatStateOf(1f) }
        var legTaps by remember { mutableIntStateOf(0) }   // restarts a replay already running from the tapped leg
        val replayView = remember { BringIntoViewRequester() }
        val rp = replay
        knocks.filter { it.rideId == r.id }.mapNotNull { CrashChecks.of(it.uuid) }.sortedBy { it.atMs }.forEach { k ->
            key(k.uuid) {
                Spacer(Modifier.height(12.dp))
                CrashCard(
                    k, samples, onOpen = { onOpenCrash(k.uuid) },
                    onMap = rp?.takeIf { r.hasRoute && it.route != null }?.let {
                        {
                            cursor = ((k.atMs - it.t0).toFloat() / it.total).coerceIn(0f, 1f)
                            playing = false
                            scope.launch { replayView.bringIntoView() }
                        }
                    },
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        if (legs != null && rp != null) {
            val fuel = remember(legs, fills) { RideMath.fuelStops(RideMath.between(legs), fills.filter { RideMath.duringRide(r, it) }) }
            LegsSection(
                legs,
                fuel = fuel,
                onFill = { f, stop -> fixing = f to "FUEL STOP · ${hm(stop.fromMs)}" },
                onLeg = { leg ->
                    cursor = ((leg.fromMs - rp.t0).toFloat() / rp.total).coerceIn(0f, 1f)
                    playTo = ((leg.toMs - rp.t0).toFloat() / rp.total).coerceIn(0f, 1f)
                    playing = true
                    legTaps++
                    scope.launch { replayView.bringIntoView() }
                },
                onSplit = { stop ->
                    playing = false
                    scope.launch {
                        withContext(Dispatchers.IO) { RideJoin.split(context.applicationContext, r, stop.toMs) }
                        cursor = 1f
                        splits++
                    }
                },
            )
            Spacer(Modifier.height(20.dp))
        }
        if (rp != null && rp.samples.size >= 2) {
            // One stray fix is not a route; older rides were marked as having one all the same.
            val route = rp.route.takeIf { r.hasRoute }
            val total = rp.total
            LaunchedEffect(playing, rate, legTaps) {
                if (!playing) { playTo = 1f; return@LaunchedEffect }
                val end = playTo
                var at = if (cursor >= end - 0.001f) 0f else cursor
                while (at < end) {
                    cursor = at
                    delay(50)
                    at += 50f * rate / total
                    // Nothing happens while the bike is silent: jump to where it was heard again.
                    val now = rp.t0 + total * at
                    rp.silences.firstOrNull { (from, to) -> now >= from && now < to }?.let { (_, to) -> at = (to - rp.t0).toFloat() / total }
                }
                cursor = end
                playing = false
            }
            val pins = remember(rp, moments) { moments.filter { !it.stop }.map { indexAt(rp.samples, it.atMs) to it.tone } }
            val stopPins = remember(rp) { rp.stops.map { indexAt(rp.samples, it.fromMs) to it.seconds } }

            val card = Modifier.fillMaxWidth().bringIntoViewRequester(replayView).clip(RoundedCornerShape(20.dp)).background(c.bg1)
            if (route != null) {
                Box(card) {
                    RouteMap(rp, route, cursorNow, pins, stopPins)
                    ReplayHead(rp, cursorNow)
                }
            } else {
                // The header already says there is no route: no empty map, only the readout and one line on why.
                NoRouteReplay(rp, cursorNow, remember(rp) { noRouteReason(rp.samples, rp.route) }, card)
            }
            Spacer(Modifier.height(16.dp))
            Timeline(rp, cursorNow, moments, onCursor = { cursor = it; playing = false })
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Outlined.FastRewind, "Back 30 seconds", Modifier) { cursor = (cursor - 30_000f / total).coerceAtLeast(0f) }
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(c.accentFill)
                        .clickable(onClickLabel = if (playing) "Pause replay" else "Play replay") { playing = !playing }.testTag("replay-play"),
                    contentAlignment = Alignment.Center,
                ) { Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = if (playing) "Pause replay" else "Play replay", tint = c.onAccent) }
                Spacer(Modifier.width(10.dp))
                RoundButton(Icons.Outlined.FastForward, "Forward 30 seconds", Modifier) { cursor = (cursor + 30_000f / total).coerceAtMost(1f) }
                Spacer(Modifier.weight(1f))
                Row(Modifier.clip(Shapes.pill).background(c.bg1).padding(4.dp)) {
                    RATES.forEach { x ->
                        Box(
                            Modifier.height(36.dp).width(44.dp).clip(Shapes.pill).background(if (x == rate) c.bg3 else Color.Transparent)
                                .clickable(onClickLabel = "Play at $x times") { rate = x },
                            contentAlignment = Alignment.Center,
                        ) { BasicText("×$x", style = Pitwall.type.label.copy(fontSize = 11.sp, color = if (x == rate) c.text1 else c.text3)) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Charts(rp, cursorNow, onCursor = { cursor = it; playing = false })
        } else if (!loaded) {
            // The replay and its charts hold their place while the samples are read.
            LoadingBlock(320.dp)
        } else {
            BasicText("This ride has no samples to replay.", style = Pitwall.type.callout.copy(color = c.text3))
        }

        val style = replay?.style
        style?.overall?.let { score ->
            Spacer(Modifier.height(20.dp))
            DataLabel("HOW YOU RODE")
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.bg1).padding(horizontal = 14.dp, vertical = 12.dp)
                    .semantics(mergeDescendants = true) { contentDescription = "Rider score $score out of 100" }.testTag("ride-score"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText("$score", style = Pitwall.type.numM.copy(color = c.text1))
                BasicText(" / 100", Modifier.padding(end = 12.dp), style = Pitwall.type.callout.copy(color = c.text3))
                val best = listOfNotNull(style.smooth?.let { "smoothness" to it }, style.anticipation?.let { "anticipation" to it }, style.steady?.let { "steady cruising" to it }, style.gearFit?.let { "gear choice" to it }, style.eco?.let { "economy" to it })
                val strong = best.maxByOrNull { it.second }; val weak = best.minByOrNull { it.second }
                BasicText(
                    if (strong != null && weak != null && strong.first != weak.first) "Best: ${strong.first}. Work on: ${weak.first}." else "A guide from speed, throttle, gear and brake.",
                    Modifier.weight(1f), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text2),
                )
            }
        }

        if (moments.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                DataLabel("MOMENTS")
                Spacer(Modifier.weight(1f))
                DataLabel("Tap one to replay from there", color = c.text2)
            }
            Spacer(Modifier.height(10.dp))
            val t0 = samples.firstOrNull()?.tMs ?: r.startMs
            val total = ((samples.lastOrNull()?.tMs ?: r.startMs) - t0).coerceAtLeast(1)
            // Same-kind moments share a row, placed at the first of them; the timeline and map still pin each one.
            val groups = remember(moments) { moments.groupBy { it.kind }.values.toList() }
            val pointOf = { m: Moment -> outline?.let { o -> replay?.let { o.pointAt(indexAt(it.samples, m.atMs)) } } }
            val jump = { m: Moment -> cursor = ((m.atMs - t0).toFloat() / total).coerceIn(0f, 1f); playing = false }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(horizontal = 12.dp).testTag("moments")) {
                groups.forEachIndexed { i, group ->
                    if (i > 0) MomentDivider()
                    if (group.size == 1) MomentRow(group[0], outline, pointOf(group[0])) { jump(group[0]) }
                    else MomentGroup(group, outline, pointOf, jump)
                }
            }
        }
        if (replay?.hasGear == true) {
            Spacer(Modifier.height(20.dp))
            DataLabel("TIME IN GEAR")
            Spacer(Modifier.height(10.dp))
            replay?.let { TimeInGear(it) }
        }

        Spacer(Modifier.height(20.dp))
        HoldButton("Hold to delete ride", "Keep holding", onConfirm = {
            scope.launch {
                withContext(Dispatchers.IO) {
                    dao.delete(r.id)
                    CrashChecks.rideDeleted(context, r.id)
                    r.framesFile?.let { File(Recorder.ridesDir(context), it).delete() }
                }
                onBack()
            }
        }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(24.dp))
    }
    fixing?.let { (f, heading) ->
        val garage = db.garage()
        FillUpSheet(
            f, heading,
            onDismiss = { fixing = null },
            onSave = { scope.launch(Dispatchers.IO) { garage.update(it) }; fixing = null },
            onRemove = { scope.launch(Dispatchers.IO) { garage.deleteFillUp(it.id) }; fixing = null },
        )
    }
}

/** Everything the replay shows, worked out once from the samples, off the main thread. */
private class Replay(
    val samples: List<Sample>,
    val stops: List<RideMath.Stop>,
    /** Where the bike rode on with the link down. */
    val unheard: List<RideMath.Unheard>,
    /** The stretches between stops worth showing; one for a ride that never stopped. */
    val legs: List<RideMath.Leg>,
    val brakes: List<com.arunprakashg.pitwall.analytics.HardBrake>,
    /** Null without at least two GPS fixes. */
    val route: RouteShape?,
    val startOdo: Double?,
    val topSpeed: Int,
    val topRpm: Int,
    val topGear: Int,
    /** Seconds moving in each gear, 1 to 6. */
    val perGear: IntArray,
    val style: com.arunprakashg.pitwall.analytics.RiderMetrics?,
) {
    val t0 = samples.first().tMs
    val total = (samples.last().tMs - t0).coerceAtLeast(1)
    val hasGear get() = topGear > 0
    /** From when to when nothing was heard, stopped or riding. */
    val silences = stops.map { it.fromMs to it.toMs } + unheard.map { it.fromMs to it.toMs }
    fun sampleAt(cursor: Float) = samples[indexAt(samples, t0 + (total * cursor).toLong())]

    companion object {
        fun of(samples: List<Sample>, km: Double, sweetKmh: Int): Replay {
            val gearMs = LongArray(7)
            for (k in 1 until samples.size) {
                val g = samples[k - 1].gear ?: continue
                if (g in 1..6 && (samples[k - 1].speedKmh ?: 0) > 0) gearMs[g] += RideMath.heldMs(samples[k - 1], samples[k])
            }
            val unheard = RideMath.unheard(samples)
            return Replay(
                samples, RideMath.stops(samples), unheard, RideMath.legs(samples), com.arunprakashg.pitwall.analytics.Braking.detect(samples), RouteShape.of(samples),
                samples.firstNotNullOfOrNull { it.odoKm },
                samples.maxOf { it.speedKmh ?: 0 }, samples.maxOf { it.rpm ?: 0 }, samples.maxOf { it.gear ?: 0 },
                IntArray(7) { (gearMs[it] / 1000).toInt() }, com.arunprakashg.pitwall.analytics.RiderMetrics.of(samples, km - unheard.sumOf { it.km }, sweetKmh),
            )
        }
    }
}

/**
 * The route as flat x/y (east, south) relative to its top-left corner, thinned to about what a phone can show:
 * a point is kept when it is a visible step from the last one or the speed colour changes.
 */
internal class RouteShape(val xs: FloatArray, val ys: FloatArray, val idx: IntArray, val band: ByteArray, val w: Float, val h: Float) {
    val size get() = xs.size

    /** The last route point at or before sample [i]. */
    fun pointAt(i: Int): Int {
        var lo = 0; var hi = idx.lastIndex
        while (lo < hi) { val mid = (lo + hi + 1) / 2; if (idx[mid] <= i) lo = mid else hi = mid - 1 }
        return lo
    }

    companion object {
        private const val STEPS = 700
        private const val MIN_EXTENT_DEG = 1e-4

        fun of(samples: List<Sample>): RouteShape? {
            val geo = samples.indices.filter { samples[it].lat != null && samples[it].lon != null }
            if (geo.size < 2) return null
            val cosLat = kotlin.math.cos(Math.toRadians(samples[geo.first()].lat!!))
            val x = DoubleArray(geo.size) { samples[geo[it]].lon!! * cosLat }
            val y = DoubleArray(geo.size) { -samples[geo[it]].lat!! }
            val minX = x.min(); val minY = y.min()
            val w = (x.max() - minX).coerceAtLeast(1e-9); val h = (y.max() - minY).coerceAtLeast(1e-9)
            // Fixes all within about 10 m are a parked phone, not a route: drawn, it is a dot on an empty grid.
            if (maxOf(w, h) < MIN_EXTENT_DEG) return null
            val step = maxOf(w, h) / STEPS
            val keep = ArrayList<Int>()
            var last = 0
            keep += 0
            for (k in 1 until geo.size) {
                val changes = band(samples[geo[k]].speedKmh ?: 0) != band(samples[geo[last]].speedKmh ?: 0)
                if (k == geo.lastIndex || changes || kotlin.math.hypot(x[k] - x[last], y[k] - y[last]) >= step) { keep += k; last = k }
            }
            return RouteShape(
                FloatArray(keep.size) { (x[keep[it]] - minX).toFloat() }, FloatArray(keep.size) { (y[keep[it]] - minY).toFloat() },
                IntArray(keep.size) { geo[keep[it]] }, ByteArray(keep.size) { band(samples[geo[keep[it]]].speedKmh ?: 0).toByte() },
                w.toFloat(), h.toFloat(),
            )
        }
    }
}

/** The last sample at or before [t]. */
private fun indexAt(samples: List<Sample>, t: Long): Int {
    var lo = 0; var hi = samples.lastIndex
    while (lo < hi) { val mid = (lo + hi + 1) / 2; if (samples[mid].tMs <= t) lo = mid else hi = mid - 1 }
    return lo
}

private fun hm(ms: Long) = Clock.time(ms)

/** "Today", "Yesterday" or "Mon 12 Oct". */
internal fun dayWords(ms: Long): String {
    val day = 24 * 3600 * 1000L
    val cal = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
    val today = cal.timeInMillis
    return when {
        ms >= today -> "Today"
        ms >= today - day -> "Yesterday"
        else -> SimpleDateFormat("EEE d MMM", Locale.UK).format(Date(ms))
    }
}

/** Between parts of a moment's detail; the dot stays on the line before it. */
private const val SEP = "\u00A0· "

private fun moments(r: Ride, rp: Replay, alerts: List<AlertEvent>, spots: List<ParkingSpot>, c: com.arunprakashg.pitwall.designsystem.PitwallColors): List<Moment> {
    val samples = rp.samples
    val startOdo = rp.startOdo
    fun kmAt(t: Long) = samples[indexAt(samples, t)].odoKm?.let { o -> startOdo?.let { Units.mark(o - it) } }
    val out = ArrayList<Moment>()
    alerts.filter { it.rideId == r.id }.forEach { a ->
        val name = com.arunprakashg.pitwall.alerts.Watch.groupName(a.kind, a.title)
        if (a.kind == AlertKind.CRASH) {
            // Amber only once the rider has said they came off.
            out += Moment(a.atMs, Icons.Outlined.WarningAmber, if (a.title == CrashAnswer.CameOff.title) c.warn else c.text2, a.title, listOfNotNull(a.detail, kmAt(a.atMs)).joinToString(SEP), "crash-${a.title}", name)
            return@forEach
        }
        out += Moment(a.atMs, Icons.Outlined.WarningAmber, c.warn, a.title, listOfNotNull(a.detail.takeIf { it.isNotBlank() }, kmAt(a.atMs)).joinToString(SEP), "alert-${a.kind}", name)
    }
    val end = r.endMs ?: samples.last().tMs
    spots.filter { it.rideId == r.id && it.atMs < end - 5_000 }.forEach { s ->
        out += Moment(s.atMs, Icons.Outlined.Place, c.accent, "Location tag", listOfNotNull("Marked from the notification", kmAt(s.atMs)).joinToString(SEP), "tag", "Location tags")
    }
    rp.brakes.forEach { b ->
        out += Moment(b.atMs, Icons.Outlined.WarningAmber, if (b.level == com.arunprakashg.pitwall.analytics.BrakeLevel.FIRM) c.warn else c.danger,
            "${b.level.label} stop, %.2f g".format(Locale.US, b.peakG), listOfNotNull("${Units.speed(b.fromKmh)} to ${Units.speedText(b.toKmh, " ")} in ${b.seconds} s, ${b.distanceM} m", kmAt(b.atMs)).joinToString(SEP),
            "brake-${b.level.name}", "${b.level.label} stops")
    }
    rp.stops.forEach { st ->
        val m = st.seconds / 60
        out += Moment(st.fromMs, Icons.Outlined.Pause, c.warn, "Stopped for ${if (m >= 1) "$m min" else "${st.seconds} s"}", listOfNotNull(kmAt(st.fromMs), "Off the bike until ${Clock.time(st.toMs)}").joinToString(SEP), "break", "Breaks", stop = true)
    }
    samples.maxByOrNull { it.speedKmh ?: 0 }?.takeIf { (it.speedKmh ?: 0) > 0 }?.let { top ->
        out += Moment(top.tMs, Icons.Outlined.Speed, c.danger, "Top speed, ${Units.speed(maxOf(r.maxSpeedKmh, top.speedKmh ?: 0))}\u00A0${Units.speedUnit.replace("/", "\u2060/\u2060")}", kmAt(top.tMs) ?: "", "top", "Top speed")
    }
    return out.sortedBy { it.atMs }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val c = Pitwall.colors
    Box(
        modifier.size(44.dp).clip(CircleShape).background(c.bg2).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = c.text1, modifier = Modifier.size(20.dp)) }
}

/** Litres the ride burned and what they cost at the rider's current price. */
/** "3:40" h over an hour, else "40" min. */
private fun hoursOrMinutes(s: Long): Pair<String, String> =
    if (s >= 3600) String.format(Locale.US, "%d:%02d", s / 3600, (s % 3600) / 60) to "h" else ((s + 30) / 60).toString() to "min"

@Composable
private fun FuelLine(f: FuelCost, kmpl: Double?, gauge: GaugePoint.Point?) {
    val c = Pitwall.colors
    val litres = f.litres ?: return
    val cost = f.costRs
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.bg1).padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) {}.testTag("ride-fuel"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.LocalGasStation, contentDescription = null, tint = c.accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                "≈ %.2f L burned".format(Locale.US, litres) + (cost?.let { " · ${CostText.about(it)}" } ?: ""),
                style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1),
            )
            BasicText(
                f.atKmpl?.let { "The gauge barely moved, so the litres are the distance at ${EconomyText.text(it)}." }
                    ?: gauge?.let { "Litres from your gauge, measured from ${it.fillUps} fill-ups." } ?: "Litres from the fuel gauge.",
                style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3),
            )
            BasicText(
                "At ${CostText.perLitre(f.price.perLitre)} a litre, ${priceSource(f.price)}",
                style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3),
            )
        }
        // Only when the gauge moved enough to measure it.
        kmpl?.let {
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                DataLabel(EconomyText.unit)
                BasicText(EconomyText.value(it), style = Pitwall.type.numM.copy(fontSize = 20.sp, color = c.text1), maxLines = 1)
            }
        }
    }
}

/** Colour for a speed on the map: cool when slow, red when fast. */
@Composable
private fun speedTones(): List<Color> = Pitwall.colors.let { listOf(it.coolant, it.accent, it.warn, it.danger) }
private val BANDS_KMH = listOf(30, 60, 90)
private fun band(kmh: Int) = BANDS_KMH.count { kmh >= it }

@Composable
private fun SpeedLegend() {
    val c = Pitwall.colors
    Column(
        Modifier.clip(RoundedCornerShape(10.dp)).background(c.bg0.copy(alpha = 0.8f)).border(1.dp, c.text1.copy(alpha = 0.08f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DataLabel(Units.speedUnit.uppercase())
            Spacer(Modifier.width(8.dp))
            speedTones().forEach { Box(Modifier.padding(end = 2.dp).size(14.dp, 3.dp).clip(Shapes.pill).background(it)) }
        }
        BasicText(BANDS_KMH.joinToString(" ") { Units.speed(it).toString() }, Modifier.align(Alignment.End), style = Pitwall.type.label.copy(fontSize = 9.sp, color = c.text3))
    }
}

/** The route coloured by speed, with the replay position and the moments pinned on it. */
@Composable
private fun RouteMap(rp: Replay, route: RouteShape, cursor: () -> Float, pins: List<Pair<Int, Color>>, stopPins: List<Pair<Int, Long>>) {
    val c = Pitwall.colors
    val tones = speedTones()
    val pinPts = remember(route, pins) { pins.map { (i, tone) -> route.pointAt(i) to tone } }
    val stopPts = remember(route, stopPins) { stopPins.map { (i, secs) -> route.pointAt(i) to secs } }
    // The route draws itself on once, the first time the ride opens.
    val reduced = ReduceMotion.on()
    val drawn = remember(route) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(drawn) { drawn.animateTo(1f, tween(ROUTE_DRAW_MS, easing = Motion.Standard)) }
    Box(
        Modifier.fillMaxWidth().aspectRatio(0.95f).semantics { contentDescription = "Route of the ride" }
            .drawWithCache {
                val pad = 36.dp.toPx()
                val top = pad + 24.dp.toPx(); val bw = size.width - 2 * pad; val bh = size.height - top - pad - 56.dp.toPx()
                val scale = minOf(bw / route.w, bh / route.h)
                val ox = pad + (bw - route.w * scale) / 2; val oy = top + (bh - route.h * scale) / 2
                val pts = Array(route.size) { Offset(ox + route.xs[it] * scale, oy + route.ys[it] * scale) }
                // One path per speed colour, so the finished route is four draws however long the ride.
                val bands = Array(tones.size) { Path() }
                val endAt = IntArray(tones.size) { -2 }
                for (k in 1 until pts.size) {
                    val b = route.band[k].toInt()
                    if (endAt[b] != k - 1) bands[b].moveTo(pts[k - 1].x, pts[k - 1].y)
                    bands[b].lineTo(pts[k].x, pts[k].y); endAt[b] = k
                }
                val stroke = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val grid = c.text1.copy(alpha = 0.03f)
                onDrawBehind {
                    for (k in 1..5) {
                        drawLine(grid, Offset(0f, size.height * k / 6), Offset(size.width, size.height * k / 6 - 40f), 1.dp.toPx())
                        drawLine(grid, Offset(size.width * k / 6, 0f), Offset(size.width * k / 6 + 30f, size.height), 1.dp.toPx())
                    }
                    val progress = drawn.value
                    if (progress >= 1f) {
                        bands.forEachIndexed { b, path -> drawPath(path, tones[b], style = stroke) }
                    } else {
                        val upTo = progress * (pts.size - 1)
                        for (k in 1 until pts.size) {
                            if (k - 1 >= upTo) break
                            val end = if (k <= upTo) pts[k] else lerp(pts[k - 1], pts[k], upTo - (k - 1))
                            drawLine(tones[route.band[k].toInt()], pts[k - 1], end, 4.dp.toPx(), StrokeCap.Round)
                        }
                    }
                    val start = pts.first()
                    drawCircle(c.bg1, 7.dp.toPx(), start); drawCircle(c.text1, 7.dp.toPx(), start, style = Stroke(2.dp.toPx()))
                    pinPts.forEach { (k, tone) -> drawCircle(c.bg1, 6.dp.toPx(), pts[k]); drawCircle(tone, 4.dp.toPx(), pts[k]) }
                    // Where the rider stopped: a ring and pause bars, sized a little by how long the break was.
                    stopPts.forEach { (k, secs) ->
                        val r = (11 + (secs / 600).coerceAtMost(4L).toInt()).dp.toPx()
                        drawCircle(c.warn.copy(alpha = 0.22f), r + 6.dp.toPx(), pts[k])
                        drawCircle(c.warn, r, pts[k])
                        val bar = 2.5.dp.toPx(); val h = 6.dp.toPx()
                        drawLine(c.bg0, Offset(pts[k].x - 2.5.dp.toPx(), pts[k].y - h), Offset(pts[k].x - 2.5.dp.toPx(), pts[k].y + h), bar, StrokeCap.Round)
                        drawLine(c.bg0, Offset(pts[k].x + 2.5.dp.toPx(), pts[k].y - h), Offset(pts[k].x + 2.5.dp.toPx(), pts[k].y + h), bar, StrokeCap.Round)
                    }
                    val k = route.pointAt(indexAt(rp.samples, rp.t0 + (rp.total * cursor()).toLong()))
                    drawCircle(c.accent.copy(alpha = 0.25f), 16.dp.toPx(), pts[k])
                    drawCircle(c.bg0, 9.dp.toPx(), pts[k])
                    drawCircle(c.accent, 6.dp.toPx(), pts[k])
                }
            },
    )
}

private const val ROUTE_DRAW_MS = 1_600

/** Why there is no map, from what the samples hold. Location off, no permission and an import all look the same here, so it doesn't guess which. */
private fun noRouteReason(samples: List<Sample>, route: RouteShape?): String {
    val fixes = samples.count { it.lat != null && it.lon != null }
    return when {
        fixes == 0 -> "No location was recorded on this ride."
        route == null && fixes >= 2 -> "You didn't move far enough to draw a route."
        else -> "Too few location fixes to draw a route."
    }
}

/** The replay without a map: the clock, the readout and why there is no route, in one short card. */
@Composable
private fun NoRouteReplay(rp: Replay, cursor: () -> Float, reason: String, modifier: Modifier) {
    val c = Pitwall.colors
    val s = rp.sampleAt(cursor())
    Column(modifier.padding(12.dp)) {
        ReplayClock(rp, s)
        Spacer(Modifier.height(8.dp))
        Readout(s, Modifier)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.padding(horizontal = 2.dp).semantics(mergeDescendants = true) {}.testTag("no-route"), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.LocationOff, contentDescription = null, tint = c.text3, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            BasicText(reason, style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
        }
    }
}

/** The clock and distance at the top of the route card, and the readout at its foot. */
@Composable
private fun BoxScope.ReplayHead(rp: Replay, cursor: () -> Float) {
    val s = rp.sampleAt(cursor())
    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Top) {
        ReplayClock(rp, s)
        Spacer(Modifier.weight(1f))
        SpeedLegend()
    }
    Readout(s, Modifier.align(Alignment.BottomStart).padding(12.dp))
}

/** The time of the replay position, and how far into the ride it is when the odometer was read. */
@Composable
private fun ReplayClock(rp: Replay, s: Sample) {
    val c = Pitwall.colors
    Column(Modifier.clip(RoundedCornerShape(10.dp)).background(c.bg0.copy(alpha = 0.8f)).border(1.dp, c.text1.copy(alpha = 0.08f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp)) {
        BasicText(Clock.format(Clock.hms, s.tMs), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1, fontFeatureSettings = "tnum"))
        if (rp.startOdo != null && s.odoKm != null) DataLabel(Units.mark(s.odoKm!! - rp.startOdo).uppercase())
    }
}

/** Speed, gear and rpm at the replay position. */
@Composable
private fun Readout(s: Sample, modifier: Modifier) {
    val c = Pitwall.colors
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(c.bg0.copy(alpha = 0.85f)).border(1.dp, c.text1.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Replay ${Units.speed(s.speedKmh ?: 0)} ${Units.speedSpoken}" }
            .testTag("replay-readout"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            BasicText(s.speedKmh?.let { Units.speed(it).toString() } ?: "--", style = Pitwall.type.numM.copy(fontSize = 28.sp, lineHeight = 30.sp, color = c.text1))
            DataLabel(Units.speedUnit.uppercase())
        }
        Box(Modifier.padding(horizontal = 14.dp).width(1.dp).height(36.dp).background(c.text1.copy(alpha = 0.1f)))
        Column {
            BasicText(s.gear?.let { if (it == 0) "N" else it.toString() } ?: "--", style = Pitwall.type.bodyStrong.copy(fontSize = 20.sp, color = c.text1))
            DataLabel("GEAR")
        }
        Spacer(Modifier.width(16.dp))
        Column {
            BasicText(s.rpm?.let { "%,d".format(it) } ?: "--", style = Pitwall.type.bodyStrong.copy(fontSize = 20.sp, color = c.text1, fontFeatureSettings = "tnum"))
            DataLabel("RPM")
        }
    }
}

/** A scrubber with a dot per moment above it. Tap or drag to move through the ride. */
@Composable
private fun Timeline(rp: Replay, cursor: () -> Float, moments: List<Moment>, onCursor: (Float) -> Unit) {
    val c = Pitwall.colors
    val samples = rp.samples
    val t0 = rp.t0
    val total = rp.total
    Column {
        Canvas(
            Modifier.fillMaxWidth().height(40.dp).testTag("replay-chart")
                .pointerInput(samples) { detectTapGestures { onCursor((it.x / size.width).coerceIn(0f, 1f)) } }
                .pointerInput(samples) { detectHorizontalDragGestures { change, _ -> onCursor((change.position.x / size.width).coerceIn(0f, 1f)) } },
        ) {
            val y = size.height * 0.68f
            val at = cursor()
            moments.forEach { m -> drawCircle(m.tone, 3.dp.toPx(), Offset(size.width * (m.atMs - t0) / total, 6.dp.toPx())) }
            drawLine(c.bg3, Offset(0f, y), Offset(size.width, y), 4.dp.toPx(), StrokeCap.Round)
            drawLine(c.accent, Offset(0f, y), Offset(size.width * at, y), 4.dp.toPx(), StrokeCap.Round)
            drawCircle(c.accent, 11.dp.toPx(), Offset(size.width * at, y))
            drawCircle(c.bg0, 11.dp.toPx(), Offset(size.width * at, y), style = Stroke(2.dp.toPx()))
        }
        Row {
            DataLabel(hm(t0))
            Spacer(Modifier.weight(1f))
            DataLabel(hm(samples.last().tMs))
        }
    }
}

/** Speed, rpm (with the shift light) and gear, stacked on one time axis. */
@Composable
private fun Charts(rp: Replay, cursor: () -> Float, onCursor: (Float) -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val shift = remember { Settings(context).shiftRpm }
    val samples = rp.samples
    val t0 = rp.t0
    val total = rp.total
    val topSpeed = rp.topSpeed.coerceAtLeast(1)
    val topRpm = maxOf(rp.topRpm, shift).coerceAtLeast(1)
    val topGear = rp.topGear.coerceAtLeast(1)
    val scrub = Modifier
        .pointerInput(samples) { detectTapGestures { onCursor((it.x / size.width).coerceIn(0f, 1f)) } }
        .pointerInput(samples) { detectHorizontalDragGestures { change, _ -> onCursor((change.position.x / size.width).coerceIn(0f, 1f)) } }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(14.dp).testTag("replay-charts")) {
        ChartHead("SPEED", rp, cursor) { s -> "${s.speedKmh?.let { Units.speed(it) } ?: "--"} ${Units.speedUnit.uppercase()}" }
        Spacer(Modifier.fillMaxWidth().height(80.dp).then(scrub).drawWithCache {
            val (line, area) = trace(samples, t0, total, fill = true) { (it.speedKmh ?: 0).toFloat() / topSpeed }
            val stroke = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round)
            onDrawBehind {
                drawPath(area!!, c.accent.copy(alpha = 0.12f)); drawPath(line, c.accent, style = stroke)
                cursorLine(cursor(), c.text2)
            }
        })
        Spacer(Modifier.height(12.dp))
        ChartHead("RPM", rp, cursor) { s -> s.rpm?.let { "%,d".format(it) } ?: "--" }
        if (shift > 0) BasicText("SHIFT LIGHT ${"%,d".format(shift)}", style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.warn))
        Spacer(Modifier.fillMaxWidth().height(64.dp).then(scrub).drawWithCache {
            val (line, _) = trace(samples, t0, total) { (it.rpm ?: 0).toFloat() / topRpm }
            val stroke = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round)
            val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
            onDrawBehind {
                if (shift > 0) {
                    val y = size.height * (1 - shift.toFloat() / topRpm)
                    drawLine(c.warn, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = dash)
                }
                drawPath(line, c.text1, style = stroke)
                cursorLine(cursor(), c.text2)
            }
        })
        Spacer(Modifier.height(12.dp))
        ChartHead("GEAR", rp, cursor) { s -> s.gear?.let { if (it == 0) "N" else it.toString() } ?: "--" }
        Spacer(Modifier.fillMaxWidth().height(44.dp).then(scrub).drawWithCache {
            val (line, _) = trace(samples, t0, total, steps = true) { (it.gear ?: 0).toFloat() / topGear }
            val stroke = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round)
            onDrawBehind { drawPath(line, c.text2, style = stroke); cursorLine(cursor(), c.text2) }
        })
        Spacer(Modifier.height(8.dp))
        Row {
            (0..4).forEach { k ->
                // AM/PM only on the two ends, so five labels still fit a phone at a large font.
                val at = t0 + total * k / 4
                BasicText(if (k == 0 || k == 4) hm(at) else Clock.format(Clock.hmBare, at), Modifier.weight(1f), maxLines = 1, style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.text3, textAlign = if (k == 4) TextAlign.End else if (k == 0) TextAlign.Start else TextAlign.Center))
            }
        }
    }
}

/** A chart's label and its value at the replay position. Only this recomposes as the replay moves. */
@Composable
private fun ChartHead(label: String, rp: Replay, cursor: () -> Float, value: (Sample) -> String) = ChartHead(label, value(rp.sampleAt(cursor())))

@Composable
private fun ChartHead(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        DataLabel(label)
        Spacer(Modifier.weight(1f))
        DataLabel(value, color = Pitwall.colors.text1)
    }
}

/** The line through [samples], and the area under it when [fill] is on. Both have a hole where the bike was silent. */
private fun CacheDrawScope.trace(samples: List<Sample>, t0: Long, total: Long, fill: Boolean = false, steps: Boolean = false, v: (Sample) -> Float): Pair<Path, Path?> {
    val line = Path()
    val area = if (fill) Path() else null
    var started = false
    var lastY = 0f
    var drawnX = 0f
    var col = Int.MIN_VALUE; var lo = 0f; var hi = 0f
    fun to(x: Float, y: Float) {
        if (!started) { line.moveTo(x, y); area?.moveTo(x, size.height); started = true } else { if (steps) line.lineTo(x, lastY); line.lineTo(x, y) }
        area?.lineTo(x, y)
        lastY = y; drawnX = x
    }
    fun lift() {
        if (started) area?.run { lineTo(drawnX, size.height); close() }
        started = false; col = Int.MIN_VALUE
    }
    var lastX = 0f; var lastSampleY = 0f; var emitted = false
    var lastMs = t0
    for (p in samples) {
        val x = size.width * (p.tMs - t0) / total
        if (p.tMs - lastMs > RideMath.STOP_GAP_MS) { if (!emitted) to(lastX, lastSampleY); lift() }
        lastMs = p.tMs
        val y = size.height * (1 - v(p).coerceIn(0f, 1f)) * 0.92f + size.height * 0.04f
        emitted = true
        when {
            x.toInt() != col -> { col = x.toInt(); lo = y; hi = y; to(x, y) }
            y < lo -> { lo = y; to(x, y) }
            y > hi -> { hi = y; to(x, y) }
            else -> emitted = false
        }
        lastX = x; lastSampleY = y
    }
    if (!emitted) to(lastX, lastSampleY)
    lift()
    return line to area
}

private fun DrawScope.cursorLine(cursor: Float, color: Color) {
    val x = size.width * cursor
    drawLine(color, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
}

@Composable
private fun MomentRow(m: Moment, outline: RideOutline?, point: Int?, onClick: () -> Unit) {
    val c = Pitwall.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(onClickLabel = "Jump to ${m.title}", onClick = onClick).padding(vertical = 10.dp).testTag("moment"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (outline != null && point != null) {
            MomentThumb(outline, point)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(m.icon, contentDescription = null, tint = m.tone, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                // Two lines at most: a cut title would hide its number ("Top speed, 53 …").
                BasicText(m.title, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (m.detail.isNotEmpty()) BasicText(m.detail, style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        BasicText(hm(m.atMs), maxLines = 1, softWrap = false, style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2, fontFeatureSettings = "tnum"))
    }
}

@Composable
private fun MomentDivider() = Box(Modifier.fillMaxWidth().height(1.dp).background(Pitwall.colors.text1.copy(alpha = 0.06f)))

/** Several moments of one kind as one row with a count ("Firm stops ×13"); a tap opens each of them, and each still jumps the replay. */
@Composable
private fun MomentGroup(group: List<Moment>, outline: RideOutline?, pointOf: (Moment) -> Int?, onJump: (Moment) -> Unit) {
    val c = Pitwall.colors
    val first = group.first()
    var open by rememberSaveable(first.kind) { mutableStateOf(false) }
    val point = pointOf(first)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp)
            .clickable(onClickLabel = if (open) "Hide the ${group.size} ${first.group.lowercase()}" else "Show the ${group.size} ${first.group.lowercase()}") { open = !open }
            .semantics { stateDescription = if (open) "Open" else "Closed" }
            .padding(vertical = 10.dp).testTag("moment-group"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (outline != null && point != null) {
            MomentThumb(outline, point)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(first.icon, contentDescription = null, tint = first.tone, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                BasicText("${first.group}\u00A0×${group.size}", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            BasicText("${hm(first.atMs)} to ${hm(group.last().atMs)}", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null, tint = c.text3, modifier = Modifier.size(20.dp))
    }
    if (open) Column(Modifier.padding(start = 12.dp)) {
        group.forEach { m ->
            MomentDivider()
            MomentRow(m, outline, pointOf(m)) { onJump(m) }
        }
    }
}

/** Minutes spent in each gear while moving, the most-used one picked out. */
@Composable
private fun TimeInGear(rp: Replay) {
    val c = Pitwall.colors
    // The model's gear count, or more if the ride was recorded on a bike with more.
    val gears = maxOf(Settings(LocalContext.current).model.gears, rp.topGear.coerceAtMost(6))
    val perGear = rp.perGear
    val moving = perGear.sum()
    val most = (1..gears).maxBy { perGear[it] }
    val max = perGear.max().coerceAtLeast(1)
    val ord = listOf("", "1st", "2nd", "3rd", "4th", "5th", "6th")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(14.dp)) {
        BasicText("Moving for ${moving / 60} min, most of it in ${ord[most]}.", style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().height(110.dp), verticalAlignment = Alignment.Bottom) {
            (1..gears).forEach { g ->
                val secs = perGear[g]
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    BasicText(clock(secs * 1000L), style = Pitwall.type.label.copy(fontSize = 10.sp, color = if (g == most) c.accent else c.text3))
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.width(26.dp).height((6 + 56f * secs / max).dp).clip(RoundedCornerShape(6.dp)).background(if (g == most) c.accent else c.bg3))
                    Spacer(Modifier.height(6.dp))
                    DataLabel("$g", color = if (g == most) c.accent else c.text3)
                }
            }
        }
    }
}
