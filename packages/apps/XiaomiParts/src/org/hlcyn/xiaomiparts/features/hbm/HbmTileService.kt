/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.hbm

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.hlcyn.xiaomiparts.R
import org.hlcyn.xiaomiparts.core.PartsMonitorService

class HbmTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        val controller = HbmController.get(this)
        controller.toggleAutoHbm()
        if (controller.autoHbmEnabled.value || controller.forceHbmEnabled.value) {
            startService(Intent(this, PartsMonitorService::class.java))
        }
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val controller = HbmController.get(this)
        if (!controller.isAvailable) {
            tile.state = Tile.STATE_UNAVAILABLE
            tile.subtitle = null
        } else if (controller.forceHbmEnabled.value) {
            tile.state = Tile.STATE_ACTIVE
            tile.subtitle = getString(R.string.hbm_tile_forced)
        } else if (controller.autoHbmEnabled.value) {
            tile.state = Tile.STATE_ACTIVE
            tile.subtitle = getString(
                if (controller.enabled.value) R.string.hbm_tile_auto_active
                else R.string.hbm_tile_auto
            )
        } else {
            tile.state = Tile.STATE_INACTIVE
            tile.subtitle = getString(R.string.hbm_summary_off)
        }
        tile.updateTile()
    }
}
