package com.arunprakashg.pitwall.wear

import android.content.ComponentName
import androidx.wear.protolayout.ActionBuilders.launchAction
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.material3.CardDefaults.filledTonalCardColors
import androidx.wear.protolayout.material3.ColorScheme
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textDataCard
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.types.LayoutColor
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.Material3TileService
import androidx.wear.tiles.RequestBuilders.TileRequest
import androidx.wear.tiles.TileBuilders.Tile
import androidx.wear.tiles.tile
import androidx.wear.tiles.timeline
import androidx.wear.tiles.timelineEntry

private val Colors = ColorScheme(
    primary = LayoutColor(0xFFD0FA40.toInt()),
    onPrimary = LayoutColor(0xFF0B0C08.toInt()),
    primaryContainer = LayoutColor(0xFF18191D.toInt()),
    onPrimaryContainer = LayoutColor(0xFFFFFFFF.toInt()),
    surfaceContainer = LayoutColor(0xFF18191D.toInt()),
    onSurface = LayoutColor(0xFFFFFFFF.toInt()),
    onSurfaceVariant = LayoutColor(0xFF8E929B.toInt()),
    background = LayoutColor(0xFF000000.toInt()),
)

/** While a ride records: the estimated fuel burn and economy. The phone works both out; they are estimates. */
class LiveRideTile : Material3TileService(allowDynamicTheme = false, defaultColorScheme = Colors) {
    override suspend fun MaterialScope.tileResponse(requestParams: TileRequest): Tile {
        val r = WearState.rideNow()
        val app = ComponentName(this@LiveRideTile, MainActivity::class.java)
        val burn = r?.flowMlH?.takeIf { it >= 0 }
        val kmpl = if (r != null && burn != null && burn > 0 && r.speedKmh >= 5) r.speedKmh * 1000.0 / burn else null
        val big = when {
            r == null -> "--"
            kmpl != null -> "%.0f".format(kmpl)
            burn != null -> "%.1f".format(burn / 1000.0)
            else -> "--"
        }
        val unit = when {
            r == null -> "NO RIDE"
            kmpl != null -> "KM/L NOW (EST)"
            else -> "L/H (EST)"
        }
        val used = r?.usedMl?.takeIf { it >= 0 }?.let { "Used %.2f L".format(it / 1000.0) } ?: "Waiting for the phone"
        val layout = primaryLayout(
            titleSlot = { text("Live ride".layoutString) },
            mainSlot = {
                textDataCard(
                    onClick = clickable(launchAction(app)),
                    colors = filledTonalCardColors(),
                    title = { text(big.layoutString, typography = Typography.NUMERAL_MEDIUM) },
                    content = { text(unit.layoutString) },
                    secondaryText = { text(used.layoutString) },
                    width = expand(),
                    height = expand(),
                )
            },
        )
        return tile(timeline(timelineEntry(layout)))
    }
}
