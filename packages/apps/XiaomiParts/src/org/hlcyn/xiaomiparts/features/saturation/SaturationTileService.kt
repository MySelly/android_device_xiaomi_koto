/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.saturation

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.hlcyn.xiaomiparts.R

class SaturationTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        SaturationController.get(this).toggleTileState()
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val level = SaturationController.get(this).saturation.value
        val active = level != SaturationController.DEFAULT_SATURATION
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = getString(R.string.saturation_summary_percent, level)
        tile.updateTile()
    }
}
