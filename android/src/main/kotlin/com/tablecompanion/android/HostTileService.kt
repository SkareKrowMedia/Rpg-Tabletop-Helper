package com.tablecompanion.android

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * The quick toggle for the host process. It lives in the device's quick settings panel, so
 * hosting can be started or stopped with two swipes and one tap, without opening the app.
 *
 * The hosting notification keeps its own **Stop hosting** button: not every launcher offers
 * quick settings tiles (Fire OS in particular does not show third-party ones), so the button
 * and this tile both lead to the same [HostService] actions.
 */
class HostTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        val action = if (HostHolder.state.running) HostService.ACTION_STOP else HostService.ACTION_START
        // A tap on the tile is a user action, which is what lets the app start its
        // foreground service from here (Android 12 and later refuse background starts).
        startForegroundService(Intent(this, HostService::class.java).setAction(action))
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val running = HostHolder.state.running
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(if (running) R.string.tile_hosting else R.string.tile_start)
        tile.contentDescription =
            getString(if (running) R.string.tile_hosting_hint else R.string.tile_start_hint)
        tile.updateTile()
    }

    companion object {

        /** Called by [HostService] when hosting starts or stops, so the panel shows the truth. */
        fun refresh(context: Context) {
            runCatching {
                TileService.requestListeningState(
                    context,
                    ComponentName(context, HostTileService::class.java),
                )
            }
        }
    }
}
