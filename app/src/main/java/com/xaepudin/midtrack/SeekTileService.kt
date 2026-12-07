package com.xaepudin.midtrack

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.xaepudin.midtrack.domain.SeekLogic

/**
 * Quick Settings tile: flip Midtrack on or off from the system shade.
 * Kept in the root package so pinned user tiles survive app updates.
 */
class SeekTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        val settings = MidtrackApp.from(this).settings
        settings.setEnabled(!settings.current.enabled)
        refresh()
        Notifications.repost(this)
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val app = MidtrackApp.from(this)
        val settings = app.settings.current
        val activePkg = app.sessionStore.currentSession?.pkg
        tile.state = if (settings.enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_label)
        if (Build.VERSION.SDK_INT >= 30) {
            tile.stateDescription = getString(if (settings.enabled) R.string.state_on else R.string.state_off)
        }
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = when {
                !settings.enabled -> getString(R.string.state_off)
                else -> SeekLogic.modeLabel(settings.configFor(activePkg))
            }
        }
        tile.updateTile()
    }
}
