/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.gametouch

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.hlcyn.xiaomiparts.R

class GameTouchTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        val controller = GameTouchController.get(this)
        controller.setManualOverride(!controller.manualOverride.value)
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val controller = GameTouchController.get(this)
        if (!controller.isAvailable()) {
            tile.state = Tile.STATE_UNAVAILABLE
            tile.subtitle = null
        } else {
            val active = controller.manualOverride.value
            tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            tile.subtitle = getString(if (active) R.string.enabled else R.string.disabled)
        }
        tile.updateTile()
    }
}
