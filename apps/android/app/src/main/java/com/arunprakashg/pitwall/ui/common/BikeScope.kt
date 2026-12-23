package com.arunprakashg.pitwall.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.arunprakashg.pitwall.data.BikeScope
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.garage.AlertEvent
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import kotlinx.coroutines.flow.onEach

/** The scope last read, so a screen opened after the first one has it at once instead of waiting a frame. */
@Volatile private var lastScope: BikeScope? = null

internal fun forgetLastScope() { lastScope = null }

/** The newest alerts of the bike in [scope]; null until they are read. [BikeScope.keeps] still has to pass each one. */
@Composable
fun rememberAlerts(scope: BikeScope?): List<AlertEvent>? {
    val context = LocalContext.current
    return scope?.let { s -> rememberLast("${Reads.ALERTS}:${s.active}") { PitwallDb.get(context).garage().alerts(s.active) } }
}

/** Where the bike in [scope] was last parked, newest first; null until read. [BikeScope.keeps] still has to pass each one. */
@Composable
fun rememberSpots(scope: BikeScope?): List<ParkingSpot>? {
    val context = LocalContext.current
    return scope?.let { s -> rememberLast("${Reads.SPOTS}:${s.active}") { PitwallDb.get(context).garage().spots(s.active) } }
}

/**
 * Which bike's rides and fill-ups a screen shows; changes as soon as the rider switches bikes. Null only
 * until the first read in this run of the app: treat it as still loading, never as "show everything".
 */
@Composable
fun rememberBikeScope(): BikeScope? {
    val context = LocalContext.current
    val scope by remember { Bikes.scope(context).onEach { lastScope = it } }.collectAsState(initial = lastScope)
    return scope
}
