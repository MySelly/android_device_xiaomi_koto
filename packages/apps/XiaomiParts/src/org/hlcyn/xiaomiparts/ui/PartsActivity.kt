/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.ui

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import com.android.settingslib.spa.framework.compose.LocalNavController
import com.android.settingslib.spa.framework.compose.NavControllerWrapper
import com.android.settingslib.spa.framework.theme.SettingsTheme
import kotlinx.coroutines.CancellationException
import org.hlcyn.xiaomiparts.R
import org.hlcyn.xiaomiparts.core.PartsMonitorService
import org.hlcyn.xiaomiparts.features.charginglimiter.ChargingLimiterScreen
import org.hlcyn.xiaomiparts.features.charginglimiter.ChargingLimiterTileService
import org.hlcyn.xiaomiparts.features.clearspeaker.ClearSpeakerScreen
import org.hlcyn.xiaomiparts.features.dcdimming.DcDimmingScreen
import org.hlcyn.xiaomiparts.features.dcdimming.DcDimmingTileService
import org.hlcyn.xiaomiparts.features.gametouch.AppTouchSettingsScreen
import org.hlcyn.xiaomiparts.features.gametouch.GameTouchAddAppScreen
import org.hlcyn.xiaomiparts.features.gametouch.GameTouchScreen
import org.hlcyn.xiaomiparts.features.gametouch.GameTouchTileService
import org.hlcyn.xiaomiparts.features.gametouch.TouchTestScreen
import org.hlcyn.xiaomiparts.features.hbm.HbmController
import org.hlcyn.xiaomiparts.features.hbm.HbmScreen
import org.hlcyn.xiaomiparts.features.hbm.HbmTileService
import org.hlcyn.xiaomiparts.features.refreshrate.RefreshRateScreen
import org.hlcyn.xiaomiparts.features.refreshrate.RefreshRateTileService
import org.hlcyn.xiaomiparts.features.saturation.SaturationPerAppScreen
import org.hlcyn.xiaomiparts.features.saturation.SaturationScreen
import org.hlcyn.xiaomiparts.features.saturation.SaturationTileService
import org.hlcyn.xiaomiparts.features.stylus.StylusScreen
import org.hlcyn.xiaomiparts.features.stylus.StylusTileService
import org.hlcyn.xiaomiparts.features.thermal.ThermalScreen

sealed interface PartsRoute {
    data object ClearSpeaker : PartsRoute
    data object Saturation : PartsRoute
    data object SaturationPerApp : PartsRoute
    data object Hbm : PartsRoute
    data object DcDimming : PartsRoute
    data object RefreshRate : PartsRoute
    data object Thermal : PartsRoute
    data object ChargingLimiter : PartsRoute
    data object Stylus : PartsRoute
    data object GameTouch : PartsRoute
    data class GameTouchApp(val packageName: String) : PartsRoute
    data object GameTouchAddApp : PartsRoute
    data object TouchTest : PartsRoute
}

class PartsActivity : ComponentActivity() {

    private var backStack = mutableStateListOf<PartsRoute>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (handleHbmTileLongClickIfNeeded(intent)) {
            return
        }
        enableEdgeToEdge()
        backStack.add(resolveInitialRoute(intent))

        setContent {
            SettingsTheme {
                val canPop = backStack.size > 1
                PredictiveBackHandler(enabled = canPop) { progress ->
                    try {
                        progress.collect { }
                        if (backStack.size > 1) {
                            backStack.removeAt(backStack.lastIndex)
                        }
                    } catch (_: CancellationException) {
                        // Back gesture canceled by user.
                    }
                }

                val backDispatcherOwner = LocalOnBackPressedDispatcherOwner.current
                val navControllerWrapper = remember(backDispatcherOwner) {
                    object : NavControllerWrapper {
                        override fun navigate(route: String, popUpCurrent: Boolean) = Unit
                        override fun navigateBack() {
                            if (backStack.size > 1) {
                                backStack.removeAt(backStack.lastIndex)
                            } else {
                                backDispatcherOwner?.onBackPressedDispatcher?.onBackPressed()
                            }
                        }
                    }
                }

                val currentRoute = backStack.lastOrNull() ?: PartsRoute.ClearSpeaker
                CompositionLocalProvider(LocalNavController provides navControllerWrapper) {
                    AnimatedContent(
                        targetState = currentRoute,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "PartsRouteTransition",
                    ) { route ->
                        when (route) {
                            PartsRoute.ClearSpeaker -> ClearSpeakerScreen()
                            PartsRoute.Saturation -> SaturationScreen(
                                onOpenExcludedApps = { backStack.add(PartsRoute.SaturationPerApp) }
                            )
                            PartsRoute.SaturationPerApp -> SaturationPerAppScreen()
                            PartsRoute.Hbm -> HbmScreen()
                            PartsRoute.DcDimming -> DcDimmingScreen()
                            PartsRoute.RefreshRate -> RefreshRateScreen()
                            PartsRoute.Thermal -> ThermalScreen()
                            PartsRoute.ChargingLimiter -> ChargingLimiterScreen()
                            PartsRoute.Stylus -> StylusScreen()
                            PartsRoute.GameTouch -> GameTouchScreen(
                                onOpenAppSettings = { pkg -> backStack.add(PartsRoute.GameTouchApp(pkg)) },
                                onOpenAddApp = { backStack.add(PartsRoute.GameTouchAddApp) },
                                onOpenTouchTest = { backStack.add(PartsRoute.TouchTest) },
                            )
                            is PartsRoute.GameTouchApp -> AppTouchSettingsScreen(route.packageName)
                            PartsRoute.GameTouchAddApp -> GameTouchAddAppScreen(
                                onAppPicked = {
                                    if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                                }
                            )
                            PartsRoute.TouchTest -> TouchTestScreen()
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(newIntent: Intent) {
        super.onNewIntent(newIntent)
        intent = newIntent
        if (handleHbmTileLongClickIfNeeded(newIntent)) {
            return
        }
        val target = resolveInitialRoute(newIntent)
        backStack.clear()
        backStack.add(target)
    }

    private fun handleHbmTileLongClickIfNeeded(incoming: Intent?): Boolean {
        if (incoming?.action != TileService.ACTION_QS_TILE_PREFERENCES) return false
        val comp = incoming.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName::class.java)
            ?: return false
        if (comp.packageName != packageName || comp.className != HbmTileService::class.java.name) {
            return false
        }
        val controller = HbmController.get(this)
        controller.toggleForceHbm()
        if (controller.forceHbmEnabled.value || controller.autoHbmEnabled.value) {
            startService(Intent(this, PartsMonitorService::class.java))
        }
        val msgRes = if (controller.forceHbmEnabled.value) {
            R.string.hbm_summary_forced
        } else {
            R.string.hbm_summary_off
        }
        Toast.makeText(this, msgRes, Toast.LENGTH_SHORT).show()
        finish()
        return true
    }

    private fun resolveInitialRoute(incoming: Intent?): PartsRoute {
        if (incoming?.action == TileService.ACTION_QS_TILE_PREFERENCES) {
            val comp = incoming.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName::class.java)
            if (comp != null && comp.packageName == packageName) {
                when (comp.className) {
                    SaturationTileService::class.java.name -> return PartsRoute.Saturation
                    HbmTileService::class.java.name -> return PartsRoute.Hbm
                    DcDimmingTileService::class.java.name -> return PartsRoute.DcDimming
                    RefreshRateTileService::class.java.name -> return PartsRoute.RefreshRate
                    GameTouchTileService::class.java.name -> return PartsRoute.GameTouch
                    ChargingLimiterTileService::class.java.name -> return PartsRoute.ChargingLimiter
                    StylusTileService::class.java.name -> return PartsRoute.Stylus
                }
            }
        }

        val cls = incoming?.component?.className.orEmpty()
        return when {
            cls.endsWith("SaturationSettingsAlias") -> PartsRoute.Saturation
            cls.endsWith("HbmSettingsAlias") -> PartsRoute.Hbm
            cls.endsWith("DcDimmingSettingsAlias") -> PartsRoute.DcDimming
            cls.endsWith("RefreshRateSettingsAlias") -> PartsRoute.RefreshRate
            cls.endsWith("ThermalSettingsAlias") -> PartsRoute.Thermal
            cls.endsWith("ChargingLimiterSettingsAlias") -> PartsRoute.ChargingLimiter
            cls.endsWith("StylusSettingsAlias") -> PartsRoute.Stylus
            cls.endsWith("GameTouchSettingsAlias") -> PartsRoute.GameTouch
            else -> PartsRoute.ClearSpeaker
        }
    }
}
