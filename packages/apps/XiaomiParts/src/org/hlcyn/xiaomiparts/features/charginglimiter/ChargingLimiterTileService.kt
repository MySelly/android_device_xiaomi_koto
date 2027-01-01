/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.charginglimiter

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.hlcyn.xiaomiparts.R
import org.hlcyn.xiaomiparts.core.PartsMonitorService

class ChargingLimiterTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        val controller = ChargingLimiterController.get(this)
        controller.toggle()
        if (controller.state.value.enabled) {
            startService(Intent(this, PartsMonitorService::class.java))
        }
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val controller = ChargingLimiterController.get(this)
        if (!controller.isAvailable) {
            tile.state = Tile.STATE_UNAVAILABLE
            tile.subtitle = null
            tile.updateTile()
            return
        }

        val state = controller.state.value
        tile.state = if (state.enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = state.formatStatusSummary(this)
        tile.updateTile()
    }
}
