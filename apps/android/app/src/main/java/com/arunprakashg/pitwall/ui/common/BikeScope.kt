package com.arunprakashg.pitwall.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.arunprakashg.pitwall.data.BikeScope
import com.arunprakashg.pitwall.data.Bikes
import kotlinx.coroutines.flow.onEach

/** The scope last read, so a screen opened after the first one has it at once instead of waiting a frame. */
@Volatile private var lastScope: BikeScope? = null

internal fun forgetLastScope() { lastScope = null }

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
