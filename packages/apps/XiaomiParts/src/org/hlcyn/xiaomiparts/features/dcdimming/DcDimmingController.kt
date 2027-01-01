/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.dcdimming

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.hlcyn.xiaomiparts.core.PartsConfig
import org.hlcyn.xiaomiparts.core.PartsPrefs
import org.hlcyn.xiaomiparts.core.SysfsIo

class DcDimmingController private constructor(private val appContext: Context) {

    private val config = PartsConfig.get(appContext)
    private val prefs = PartsPrefs.get(appContext)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    val isAvailable: Boolean
        get() = config.dcDimmingSupported && SysfsIo.exists(config.dcDimmingNode)

    @Synchronized
    fun setEnabled(enable: Boolean): Boolean {
        if (!config.dcDimmingSupported) return false
        val value = if (enable) config.dcDimmingEnableValue else config.dcDimmingDisableValue
        val ok = SysfsIo.writeLine(config.dcDimmingNode, value)
        if (ok) {
            prefs.edit().putBoolean(KEY_ENABLED, enable).apply()
            _enabled.value = enable
            requestTileUpdate()
        }
        return ok
    }

    fun toggle(): Boolean = setEnabled(!_enabled.value)

    fun restoreBootState() {
        if (!config.dcDimmingSupported || !config.dcDimmingRestoreOnBoot) return
        val saved = prefs.getBoolean(KEY_ENABLED, false)
        if (saved) {
            setEnabled(true)
        }
    }

    private fun requestTileUpdate() {
        runCatching {
            TileService.requestListeningState(
                appContext,
                ComponentName(appContext, DcDimmingTileService::class.java),
            )
        }
    }

    companion object {
        private const val KEY_ENABLED = "dc_dimming_enabled"

        @Volatile
        private var instance: DcDimmingController? = null

        fun get(context: Context): DcDimmingController =
            instance ?: synchronized(this) {
                instance ?: DcDimmingController(context.applicationContext).also { instance = it }
            }
    }
}
