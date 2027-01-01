/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.stylus

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.hlcyn.xiaomiparts.R

class StylusTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        val controller = StylusController.get(this)
        controller.setForced(!controller.forced.value)
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val active = StylusController.get(this).forced.value
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = getString(if (active) R.string.enabled else R.string.disabled)
        tile.updateTile()
    }
}
