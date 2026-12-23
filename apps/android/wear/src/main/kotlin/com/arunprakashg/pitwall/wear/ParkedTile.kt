package com.arunprakashg.pitwall.wear

import android.content.ComponentName
import androidx.wear.protolayout.ActionBuilders.booleanExtra
import androidx.wear.protolayout.ActionBuilders.launchAction
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.material3.CardDefaults.filledTonalCardColors
import androidx.wear.protolayout.material3.ColorScheme
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textDataCard
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.types.LayoutColor
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.Material3TileService
import androidx.wear.tiles.RequestBuilders.TileRequest
import androidx.wear.tiles.TileBuilders.Tile
import androidx.wear.tiles.tile
import androidx.wear.tiles.timeline
import androidx.wear.tiles.timelineEntry

/** The app's own volt-on-black, not the watch's theme, so the tile matches the app it opens. */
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

/** Parked: range and fuel at a glance, and a button that finds the bike. */
class ParkedTile : Material3TileService(allowDynamicTheme = false, defaultColorScheme = Colors) {
    override suspend fun MaterialScope.tileResponse(requestParams: TileRequest): Tile {
        val p = WearState.parkedNow(this@ParkedTile)
        val app = ComponentName(this@ParkedTile, MainActivity::class.java)
        val layout = primaryLayout(
            titleSlot = { text(getString(R.string.app_name).layoutString) },
            mainSlot = {
                textDataCard(
                    onClick = clickable(launchAction(app)),
                    // Dark card, so the volt button is the one thing to press.
                    colors = filledTonalCardColors(),
                    title = { text((p?.rangeKm?.let { p.shown.whole(it).toString() } ?: "--").layoutString, typography = Typography.NUMERAL_MEDIUM) },
                    content = { text("${p.shown.distUnit.uppercase()} RANGE".layoutString) },
                    secondaryText = { text(("Fuel ${p?.fuelPct?.let { "$it%" } ?: "--"}" + (p?.lastRideRs?.let { " · ≈ ₹ %,d".format(it) } ?: "")).layoutString) },
                    width = expand(),
                    height = expand(),
                )
            },
            bottomSlot = {
                textEdgeButton(
                    onClick = clickable(launchAction(app, mapOf(MainActivity.EXTRA_FIND to booleanExtra(true)))),
                    labelContent = { text("Find bike".layoutString) },
                )
            },
        )
        return tile(timeline(timelineEntry(layout)))
    }
}
