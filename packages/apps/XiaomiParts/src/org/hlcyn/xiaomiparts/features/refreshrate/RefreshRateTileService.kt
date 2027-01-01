/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.refreshrate

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.hlcyn.xiaomiparts.R

class RefreshRateTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        RefreshRateController.get(this).cycleGlobalPeakRate()
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val controller = RefreshRateController.get(this)
        if (controller.supportedRefreshRates.size < 2) {
            tile.state = Tile.STATE_UNAVAILABLE
            tile.subtitle = null
        } else {
            val hz = controller.getCurrentPeakRateHz()
            val isMax = hz == controller.supportedRefreshRates.last()
            tile.state = if (isMax) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            tile.subtitle = getString(R.string.refresh_rate_hz, hz)
        }
        tile.updateTile()
    }
}
