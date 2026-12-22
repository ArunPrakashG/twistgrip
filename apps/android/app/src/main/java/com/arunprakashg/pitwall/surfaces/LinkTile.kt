package com.arunprakashg.pitwall.surfaces

import android.annotation.SuppressLint
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.arunprakashg.pitwall.ble.BikeService
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.ui.common.Access

/** Quick Settings tile: turns auto-connect on or off, and says whether the bike is linked. */
class LinkTile : TileService() {
    override fun onStartListening() = render()

    override fun onClick() {
        val settings = Settings(this)
        if (settings.bikeAddress == null) {
            openApp()
            return
        }
        settings.autoConnect = !settings.autoConnect
        if (!settings.autoConnect) BikeService.stop(this)
        render()
    }

    private fun render() {
        val tile = qsTile ?: return
        val (state, subtitle) = describe()
        tile.state = state
        tile.subtitle = subtitle
        tile.stateDescription = subtitle
        tile.updateTile()
    }

    private fun describe(): Pair<Int, String> {
        val settings = Settings(this)
        return when {
            settings.bikeAddress == null -> Tile.STATE_INACTIVE to "Not paired"
            !settings.autoConnect -> Tile.STATE_INACTIVE to "Auto-connect off"
            // The switch is on, but nothing will come of it until the rider allows it in the app.
            !Access.Nearby.allowed(this) -> Tile.STATE_ACTIVE to "Needs Nearby devices"
            else -> Tile.STATE_ACTIVE to when (BikeRepository.link.value) {
                LinkState.STREAMING -> "Linked"
                LinkState.CONNECTING -> "Connecting"
                else -> "Waiting for the bike"
            }
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(DeepLink.pending(this, DeepLink.GARAGE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(DeepLink.intent(this, DeepLink.GARAGE))
        }
    }
}
