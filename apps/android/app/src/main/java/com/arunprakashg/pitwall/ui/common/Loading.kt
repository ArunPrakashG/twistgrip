package com.arunprakashg.pitwall.ui.common

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.ReduceMotion
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onEach

/** The last result of each shared read, kept for this run of the app. */
private val lastReads = ConcurrentHashMap<String, Any>()

/**
 * Collects [flow], starting from what the same read returned last time, so a screen opened after another one
 * draws with its data at once and refreshes after, instead of drawing empty and jumping when the query lands.
 * Null only before the first read in this run: show [LoadingBlock] then, never the empty copy.
 */
@Suppress("UNCHECKED_CAST")
@Composable
fun <T : Any> rememberLast(key: String, flow: () -> Flow<T>): T? = key(key) {   // another key starts over: never the old one's result
    val value by remember { flow().onEach { lastReads[key] = it } }.collectAsState(initial = lastReads[key] as T?)
    value
}

/** What [key] returned last, without collecting it: null before the first read. */
@Suppress("UNCHECKED_CAST")
fun <T : Any> peekLast(key: String): T? = lastReads[key] as T?

/** Drops every kept read, for a clean start in tests. */
fun forgetLastReads() {
    lastReads.clear()
    forgetLastScope()
    com.arunprakashg.pitwall.ui.records.forgetLastBook()
    com.arunprakashg.pitwall.ui.insights.forgetLastInsights()
    com.arunprakashg.pitwall.ui.trips.forgetLastTrips()
    com.arunprakashg.pitwall.ui.logbook.forgetLastRoutes()
}

/** Keys for [rememberLast], one per query, so every screen shares the same kept result. */
object Reads {
    const val RIDES = "rides.finished"
    const val ALERTS = "garage.alerts"
    const val SPOTS = "garage.spots"
    const val FILLS = "garage.fillUps"
    const val BIKES = "bikes.all"
}

/**
 * Holds the space a section will take while its data loads, so nothing below it moves when it arrives.
 * A slow pulse says it is on its way; it holds still when the rider asked for less motion.
 */
@Composable
fun LoadingBlock(height: Dp, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val still = ReduceMotion.on()
    val pulse = if (still) null else rememberInfiniteTransition(label = "loading")
        .animateFloat(0.45f, 0.9f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "loading-alpha")
    Box(
        modifier.fillMaxWidth().height(height)
            .graphicsLayer { alpha = pulse?.value ?: 0.7f }
            .clip(RoundedCornerShape(16.dp)).background(c.bg1)
            .semantics { contentDescription = "Loading" }
            .testTag("loading"),
    )
}
