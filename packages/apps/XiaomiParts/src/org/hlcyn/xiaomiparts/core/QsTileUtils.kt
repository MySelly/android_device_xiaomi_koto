/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.core

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.provider.Settings

object QsTileUtils {

    fun isTileAdded(context: Context, serviceClass: Class<*>): Boolean {
        return try {
            val tiles = Settings.Secure.getString(context.contentResolver, "sysui_qs_tiles")
            tiles?.contains(serviceClass.simpleName) == true
        } catch (_: Exception) {
            false
        }
    }

    fun requestAddTile(
        context: Context,
        serviceClass: Class<*>,
        titleRes: Int,
        iconRes: Int,
        onResult: (added: Boolean) -> Unit = {},
    ) {
        val statusBarManager = context.getSystemService(StatusBarManager::class.java) ?: return
        val component = ComponentName(context, serviceClass)
        val icon = Icon.createWithResource(context, iconRes)
        statusBarManager.requestAddTileService(
            component,
            context.getString(titleRes),
            icon,
            { it.run() },
            { resultCode ->
                onResult(
                    resultCode == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                        resultCode == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
                )
            }
        )
    }
}
