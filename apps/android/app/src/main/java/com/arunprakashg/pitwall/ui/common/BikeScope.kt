package com.arunprakashg.pitwall.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.arunprakashg.pitwall.data.BikeScope
import com.arunprakashg.pitwall.data.Bikes

/** Which bike's rides and fill-ups a screen shows; changes as soon as the rider switches bikes. */
@Composable
fun rememberBikeScope(): BikeScope {
    val context = LocalContext.current
    val scope by remember { Bikes.scope(context) }.collectAsState(initial = BikeScope.ALL)
    return scope
}
