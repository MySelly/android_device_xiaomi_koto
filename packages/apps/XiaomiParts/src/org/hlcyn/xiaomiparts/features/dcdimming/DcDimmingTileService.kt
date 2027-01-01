/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.dcdimming

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.hlcyn.xiaomiparts.R

class DcDimmingTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        DcDimmingController.get(this).toggle()
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val controller = DcDimmingController.get(this)
        if (!controller.isAvailable) {
            tile.state = Tile.STATE_UNAVAILABLE
            tile.subtitle = null
        } else {
            val active = controller.enabled.value
            tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            tile.subtitle = getString(if (active) R.string.enabled else R.string.disabled)
        }
        tile.updateTile()
    }
}
