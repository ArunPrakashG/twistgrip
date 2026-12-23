package com.arunprakashg.pitwall.ui.findbike

import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.data.BikeRepository
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.onSizeChanged
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.Reads
import com.arunprakashg.pitwall.ui.common.rememberLast
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.ui.common.Access
import com.arunprakashg.pitwall.ui.common.AccessCard
import com.arunprakashg.pitwall.ui.common.AccessRow
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.rememberAccess
import com.arunprakashg.pitwall.ui.common.Panel
import com.arunprakashg.pitwall.ui.common.rememberSpots
import com.arunprakashg.pitwall.ui.map.SpotMap
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun FindBikeScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val db = remember { PitwallDb.get(context) }
    val rides = rememberLast(Reads.RIDES) { db.rides().finished() }
    // Another bike's spots, or a forgotten one's, stay stored but aren't shown.
    val bikes = rememberBikeScope()
    val allSpots = rememberSpots(bikes)
    val spots = remember(allSpots, rides, bikes) {
        val r = rides ?: return@remember null
        val rideBikes = r.associate { it.id to it.bikeId }
        bikes?.let { b -> allSpots?.filter { b.keeps(it, rideBikes) } }
    }
    val list = spots ?: run {
        DetailScaffold("Find my bike", "find-bike", onBack, modifier) { LoadingBlock(280.dp) }
        return
    }
    val spot = list.firstOrNull()

    if (spot == null) {
        val location = rememberAccess(Access.Location)
        DetailScaffold("Find my bike", "find-bike", onBack, modifier) {
            Panel(null) {
                BasicText(
                    "No parking spot yet. When a ride ends with GPS on, Twistgrip keeps where the bike was left.",
                    style = Pitwall.type.body.copy(color = c.text2),
                )
            }
            if (!location.allowed) {
                Spacer(Modifier.height(12.dp))
                AccessCard(location, "Twistgrip can't save where you park", "find-permission")
            }
        }
        return
    }
    val time = hhmm(spot.atMs)
    var sheetPx by remember { mutableIntStateOf(0) }
    // Spots tagged from the handlebar on the ride that ended here.
    val ride = spot.rideId?.let { id -> rides?.firstOrNull { it.id == id } }
    val tags = if (spot.rideId == null) emptyList() else list.drop(1).filter { it.rideId == spot.rideId && it.atMs < spot.atMs - 5_000 }.reversed()

    Box(modifier.fillMaxSize().background(c.bg0).testTag("find-bike")) {
        if (sheetPx > 0) SpotMap(
            spot.lat, spot.lon, "Map with the bike parked at $time",
            Modifier.fillMaxSize(), shape = RectangleShape, bottomInsetPx = sheetPx,
        )
        // Header over the map, on a fade so it reads on any tile.
        Box(Modifier.fillMaxWidth().height(110.dp).background(Brush.verticalGradient(listOf(c.bg0.copy(alpha = 0.85f), c.bg0.copy(alpha = 0f)))))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(c.bg2).clickable(onClickLabel = "Back", onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = c.text1, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(12.dp))
            BasicText("Find my bike", style = Pitwall.type.heading.copy(fontSize = 20.sp, lineHeight = 24.sp, letterSpacing = 0.sp, color = c.text1))
        }
        Sheet(
            spot, ride, tags,
            Modifier.align(Alignment.BottomCenter).onSizeChanged { sheetPx = it.height },
        )
    }
}

@Composable
private fun Sheet(spot: ParkingSpot, ride: Ride?, tags: List<ParkingSpot>, modifier: Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val location = rememberAccess(Access.Location)
    val here = remember(location.allowed) { lastKnown(context) }
    val metres = here?.let { distance(it.latitude, it.longitude, spot.lat, spot.lon) }
    val time = hhmm(spot.atMs)
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(c.bg1)
            .padding(horizontal = 24.dp).padding(top = 10.dp, bottom = 24.dp),
    ) {
        Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).clip(Shapes.pill).background(c.bg4))
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            DataLabel("YOUR ${BikeRepository.model.collectAsState().value.shortName.uppercase()}", Modifier.weight(1f))
            Row(
                Modifier.clip(Shapes.pill).background(c.bg2).padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).border(1.5.dp, c.text3, CircleShape))
                Spacer(Modifier.width(6.dp))
                DataLabel(if (spot.origin == RideOrigin.DEMO) "DEMO · $time" else "LAST SEEN $time")
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.semantics(mergeDescendants = true) {}.testTag("spot-headline")) {
            BasicText(
                metres?.let { distanceText(it).removeSuffix(" away") } ?: "Parked at $time",
                style = Pitwall.type.numL.copy(fontSize = 40.sp, lineHeight = 44.sp, color = c.text1),
            )
            metres?.let { BasicText("  · ${walkMinutes(it)} min walk", Modifier.padding(bottom = 6.dp), style = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text2)) }
        }
        BasicText(
            listOfNotNull("Saved at $time at key-off", spot.accuracyM?.let { "±${it.roundToInt()} m" }).joinToString(" · "),
            style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3),
        )
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PillButton("Walk there", onClick = { walk(context, spot) }, Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(c.bg2).clickable(onClickLabel = "Share where the bike is") { share(context, spot) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Share, contentDescription = "Share", tint = c.text1, modifier = Modifier.size(20.dp)) }
        }
        if (!location.allowed) {
            Spacer(Modifier.height(16.dp))
            AccessRow(location, "Needed to show how far away the bike is and to save where you park", "find-permission", first = true)
        }
        if (tags.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            DataLabel("TAGGED FROM THE HANDLEBAR · ${dayLabel(spot.atMs)}")
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                tags.forEach { t ->
                    val endOdo = spot.odoKm
                    val tagOdo = t.odoKm
                    val intoRide = if (ride != null && tagOdo != null && endOdo != null) ride.distanceKm - (endOdo - tagOdo) else null
                    Row(
                        Modifier.width(160.dp).clip(RoundedCornerShape(16.dp)).background(c.bg2).padding(12.dp)
                            .semantics(mergeDescendants = true) {}.testTag("spot-tag"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(28.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Flag, contentDescription = null, tint = c.accent, modifier = Modifier.size(14.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            BasicText(hhmm(t.atMs), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                            BasicText(
                                intoRide?.takeIf { it >= 0 }?.let { "at ${Units.mark(it)}" } ?: t.odoKm?.let { "at ${Units.distText(it)}" } ?: "on the ride",
                                style = Pitwall.type.callout.copy(fontSize = 11.sp, color = c.text3),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun hhmm(ms: Long) = Clock.time(ms)

private fun dayLabel(ms: Long): String {
    val day = 86_400_000L
    val tz = java.util.TimeZone.getDefault()
    val today = (System.currentTimeMillis() + tz.getOffset(System.currentTimeMillis())) / day
    val that = (ms + tz.getOffset(ms)) / day
    return when (today - that) {
        0L -> "TODAY"
        1L -> "YESTERDAY"
        else -> SimpleDateFormat("d MMM", Locale.UK).format(Date(ms)).uppercase()
    }
}

internal fun lastKnown(context: Context): Location? {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
    val lm = context.getSystemService(LocationManager::class.java) ?: return null
    return runCatching {
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .mapNotNull { lm.getLastKnownLocation(it) }
            .filter { System.currentTimeMillis() - it.time < 10 * 60_000 }
            .maxByOrNull { it.time }
    }.getOrNull()
}

internal fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
    val out = FloatArray(1)
    Location.distanceBetween(lat1, lon1, lat2, lon2, out)
    return out[0]
}

internal fun distanceText(m: Float) = if (m < 1000) "${(m / 10).toInt() * 10} m away" else "${Units.distText(m / 1000.0, " ")} away"

internal fun walkMinutes(m: Float) = (m / 80).toInt().coerceAtLeast(1)   // about 4.8 km/h

/** Walking directions in whatever maps app the rider has; a plain geo: link if none takes the walking intent. */
private fun walk(context: Context, s: ParkingSpot) {
    val nav = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${s.lat},${s.lon}&mode=w"))
    val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:${s.lat},${s.lon}?q=${s.lat},${s.lon}(My bike)"))
    for (i in listOf(nav, geo)) {
        try {
            context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) { }
    }
}

private fun share(context: Context, s: ParkingSpot) {
    val text = "My bike is here: https://www.openstreetmap.org/?mlat=${s.lat}&mlon=${s.lon}#map=18/${s.lat}/${s.lon}"
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Share where the bike is").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
