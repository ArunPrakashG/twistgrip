package com.arunprakashg.pitwall.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.ModelProfile
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.cockpit.gaugeFill

/** At this many bars or fewer the fuel is shown as low. */
internal const val LOW_BARS = 1

/** The active bike when it is a scooter that sends its fuel in bars and no gear; null for the others, and while the demo, an Apache, plays. */
@Composable
internal fun rememberScooter(): ModelProfile? {
    val model by BikeRepository.model.collectAsState()
    return model.takeIf { it.sendsBars && Live.source != Source.Demo }
}

/** "4 of 6 bars", or "--" with no reading. */
internal fun barsText(bars: Int, of: Int): String = if (bars == Telemetry.UNKNOWN) "--" else "$bars of $of bars"

internal fun barsTone(bars: Int, usual: Color, low: Color): Color = if (bars in 0..LOW_BARS) low else usual

/** The fuel as the scooter's own display shows it: [of] blocks, the first [bars] of them lit. */
@Composable
internal fun FuelBars(bars: Int, of: Int, modifier: Modifier = Modifier, height: Dp = 14.dp, tone: Color? = null) {
    val c = Pitwall.colors
    val lit = tone ?: barsTone(bars, c.gaugeFill, c.warn)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (i in 0 until of) Box(Modifier.weight(1f).height(height).clip(RoundedCornerShape(3.dp)).background(if (i < bars) lit else c.bg3))
    }
}

/** The ride mode in the scooter's own words. */
internal fun scooterMode(mode: Int): String = when (mode) { Telemetry.UNKNOWN -> "--"; 1 -> "Power"; else -> "Eco" }

/** "14.1": a scooter sends its battery in tenths of a volt. */
internal fun voltsText(deciV: Int): String = if (deciV == Telemetry.UNKNOWN) "--" else "${deciV / 10}.${deciV % 10}"
