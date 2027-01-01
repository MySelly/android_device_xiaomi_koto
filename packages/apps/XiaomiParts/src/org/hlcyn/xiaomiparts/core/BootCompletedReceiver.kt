/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.core

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.UserHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.hlcyn.xiaomiparts.features.charginglimiter.ChargingLimiterController
import org.hlcyn.xiaomiparts.features.charginglimiter.ChargingLimiterTileService
import org.hlcyn.xiaomiparts.features.dcdimming.DcDimmingController
import org.hlcyn.xiaomiparts.features.dcdimming.DcDimmingTileService
import org.hlcyn.xiaomiparts.features.gametouch.GameTouchTileService
import org.hlcyn.xiaomiparts.features.hbm.HbmController
import org.hlcyn.xiaomiparts.features.hbm.HbmTileService
import org.hlcyn.xiaomiparts.features.refreshrate.RefreshRateTileService
import org.hlcyn.xiaomiparts.features.saturation.SaturationController
import org.hlcyn.xiaomiparts.features.saturation.SaturationTileService
import org.hlcyn.xiaomiparts.features.stylus.StylusTileService
import org.hlcyn.xiaomiparts.features.thermal.ThermalController

class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action == Intent.ACTION_SHUTDOWN) {
            val pendingResult = goAsync()
            val appContext = context.applicationContext
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val config = PartsConfig.get(appContext)
                    if (config.hbmSupported) {
                        HbmController.get(appContext).disposeOnShutdown()
                    }
                    if (config.chargingLimiterSupported) {
                        ChargingLimiterController.get(appContext).resetOnShutdown()
                    }
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }
        if (action != Intent.ACTION_LOCKED_BOOT_COMPLETED && action != Intent.ACTION_BOOT_COMPLETED) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val config = PartsConfig.get(appContext)
                syncComponents(appContext, config)

                if (config.saturationSupported) {
                    SaturationController.get(appContext).applyCurrentState()
                }
                if (config.dcDimmingSupported) {
                    DcDimmingController.get(appContext).restoreBootState()
                }
                if (config.hbmSupported) {
                    HbmController.get(appContext).disposeOnBoot()
                }
                if (config.thermalSupported) {
                    ThermalController.get(appContext).applyDefault()
                }
                if (config.chargingLimiterSupported) {
                    ChargingLimiterController.get(appContext).onBoot()
                }

                val needsMonitor =
                    config.saturationSupported ||
                        config.hbmSupported ||
                        config.autoHbmSupported ||
                        config.perAppRefreshRateSupported ||
                        config.thermalSupported ||
                        config.gameTouchSupported ||
                        config.doubleTapToWakeSupported ||
                        config.stylusSupported ||
                        config.chargingLimiterSupported
                if (needsMonitor) {
                    appContext.startServiceAsUser(
                        Intent(appContext, PartsMonitorService::class.java),
                        UserHandle.CURRENT,
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun syncComponents(context: Context, config: PartsConfig) {
        val pm = context.packageManager
        setComponentEnabled(pm, context, ".ClearSpeakerSettingsAlias", config.clearSpeakerSupported)
        setComponentEnabled(pm, context, ".SaturationSettingsAlias", config.saturationSupported)
        setComponentEnabled(pm, context, ".HbmSettingsAlias", config.hbmSupported)
        setComponentEnabled(pm, context, ".ThermalSettingsAlias", config.thermalSupported)
        setComponentEnabled(pm, context, ".GameTouchSettingsAlias", config.gameTouchSupported)
        setComponentEnabled(pm, context, ".RefreshRateSettingsAlias", config.perAppRefreshRateSupported)
        setComponentEnabled(pm, context, ".DcDimmingSettingsAlias", config.dcDimmingSupported)
        setComponentEnabled(pm, context, ".ChargingLimiterSettingsAlias", config.chargingLimiterSupported)
        setComponentEnabled(
            pm,
            context,
            ".StylusSettingsAlias",
            config.stylusSupported || config.smartCoverSupported,
        )

        setComponentEnabled(pm, context, StylusTileService::class.java.name, config.stylusSupported)
        setComponentEnabled(pm, context, SaturationTileService::class.java.name, config.saturationSupported)
        setComponentEnabled(pm, context, HbmTileService::class.java.name, config.hbmSupported)
        setComponentEnabled(pm, context, GameTouchTileService::class.java.name, config.gameTouchSupported)
        setComponentEnabled(
            pm,
            context,
            RefreshRateTileService::class.java.name,
            config.perAppRefreshRateSupported,
        )
        setComponentEnabled(pm, context, DcDimmingTileService::class.java.name, config.dcDimmingSupported)
        setComponentEnabled(
            pm,
            context,
            ChargingLimiterTileService::class.java.name,
            config.chargingLimiterSupported,
        )
    }

    private fun setComponentEnabled(
        pm: PackageManager,
        context: Context,
        className: String,
        enabled: Boolean,
    ) {
        val fullName = if (className.startsWith(".")) "${context.packageName}$className" else className
        val desired = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        val component = ComponentName(context.packageName, fullName)
        if (pm.getComponentEnabledSetting(component) != desired) {
            pm.setComponentEnabledSetting(component, desired, PackageManager.DONT_KILL_APP)
        }
    }
}
