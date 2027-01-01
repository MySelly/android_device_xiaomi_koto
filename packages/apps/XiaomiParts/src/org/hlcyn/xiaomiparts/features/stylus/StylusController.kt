/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.stylus

import android.content.ComponentName
import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.hlcyn.xiaomiparts.core.PartsConfig
import org.hlcyn.xiaomiparts.core.PartsPrefs
import org.hlcyn.xiaomiparts.features.gametouch.TouchFeatureBackend
import org.hlcyn.xiaomiparts.features.refreshrate.RefreshRateController

/**
 * Tells the touch panel which pens are connected. The panel only looks for a pen while the
 * driver counts at least one of them.
 */
class StylusController private constructor(private val appContext: Context) {

    private val config = PartsConfig.get(appContext)
    private val prefs = PartsPrefs.get(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inputManager = appContext.getSystemService(InputManager::class.java)

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _forced = MutableStateFlow(prefs.getBoolean(KEY_FORCED, false))
    val forced: StateFlow<Boolean> = _forced.asStateFlow()

    private val _passive = MutableStateFlow(prefs.getBoolean(KEY_PASSIVE, false))
    val passive: StateFlow<Boolean> = _passive.asStateFlow()

    private val _limitRefreshRate = MutableStateFlow(prefs.getBoolean(KEY_LIMIT_RATE, false))
    val limitRefreshRate: StateFlow<Boolean> = _limitRefreshRate.asStateFlow()

    private var lastPenValues: List<Int>? = null
    private var lastPassive: Boolean? = null

    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = applyAsync()
        override fun onInputDeviceRemoved(deviceId: Int) = applyAsync()
        override fun onInputDeviceChanged(deviceId: Int) = applyAsync()
    }

    fun start() {
        inputManager?.registerInputDeviceListener(deviceListener, Handler(Looper.getMainLooper()))
        applyAsync(force = true)
    }

    fun stop() {
        inputManager?.unregisterInputDeviceListener(deviceListener)
    }

    /** The panel may have lost the state while it was off. */
    fun onScreenOn() {
        if (_connected.value || _forced.value || _passive.value) apply(force = true)
    }

    fun setForced(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FORCED, enabled).apply()
        _forced.value = enabled
        applyAsync()
        requestTileUpdate()
    }

    fun setPassive(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PASSIVE, enabled).apply()
        _passive.value = enabled
        applyAsync()
    }

    fun setLimitRefreshRate(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LIMIT_RATE, enabled).apply()
        _limitRefreshRate.value = enabled
        applyAsync()
    }

    fun isSmartCoverEnabled(): Boolean =
        Settings.Global.getInt(
            appContext.contentResolver,
            Settings.Global.LID_BEHAVIOR,
            LID_BEHAVIOR_NONE,
        ) != LID_BEHAVIOR_NONE

    fun setSmartCoverEnabled(enabled: Boolean) {
        Settings.Global.putInt(
            appContext.contentResolver,
            Settings.Global.LID_BEHAVIOR,
            if (enabled) LID_BEHAVIOR_SLEEP else LID_BEHAVIOR_NONE,
        )
    }

    private fun applyAsync(force: Boolean = false) {
        scope.launch { apply(force) }
    }

    @Synchronized
    private fun apply(force: Boolean) {
        val pens = connectedPens()
        val usable = pens.filter { it >= FIRST_COUNTED_PEN && it != TOUCH_FILM_PEN }
        _connected.value = usable.isNotEmpty()

        val penValues = buildList {
            add(FORGET_PENS)
            if (_forced.value) {
                add(PEN_CONNECTED or FIRST_COUNTED_PEN)
            } else {
                usable.forEach { add(PEN_CONNECTED or it) }
            }
            // The driver keeps the pen off while a pen of the first generation is connected.
            // Without one, its disconnect value makes the driver write the new state.
            val firstGeneration = pens.firstOrNull { it < FIRST_COUNTED_PEN }
            if (firstGeneration != null && !_forced.value) {
                add(PEN_CONNECTED or firstGeneration)
            } else {
                add(FIRST_GENERATION_PEN)
            }
        }
        if (force || penValues != lastPenValues) {
            penValues.forEach { TouchFeatureBackend.setModeValue(TOUCH_PEN, it) }
            lastPenValues = penValues
        }

        val passive = _passive.value
        if (force || passive != lastPassive) {
            TouchFeatureBackend.setModeValue(TOUCH_PASSIVE_PEN, if (passive) 1 else 0)
            lastPassive = passive
        }

        val inUse = _connected.value || _forced.value
        RefreshRateController.get(appContext).setStylusRate(
            config.stylusRefreshRate.takeIf { inUse && _limitRefreshRate.value }
        )
    }

    private fun connectedPens(): Set<Int> {
        val manager = inputManager ?: return emptySet()
        return manager.inputDeviceIds
            .toList()
            .mapNotNull { manager.getInputDevice(it) }
            .mapNotNull { PENS[it.vendorId to it.productId] }
            .toSortedSet()
    }

    private fun requestTileUpdate() {
        runCatching {
            TileService.requestListeningState(
                appContext,
                ComponentName(appContext, StylusTileService::class.java),
            )
        }
    }

    companion object {
        private const val KEY_FORCED = "stylus_forced"
        private const val KEY_PASSIVE = "stylus_passive"
        private const val KEY_LIMIT_RATE = "stylus_limit_refresh_rate"

        private const val TOUCH_PEN = 20
        private const val TOUCH_PASSIVE_PEN = 23

        private const val FORGET_PENS = -1
        private const val PEN_CONNECTED = 16
        private const val FIRST_GENERATION_PEN = 1
        private const val FIRST_COUNTED_PEN = 4
        private const val TOUCH_FILM_PEN = 8

        // WindowManagerPolicy.WindowManagerFuncs
        private const val LID_BEHAVIOR_NONE = 0
        private const val LID_BEHAVIOR_SLEEP = 1

        /** Vendor and product to the pen id that the touch driver knows. */
        private val PENS = mapOf(
            (0x1915 to 0xEAEA) to 1,
            (0x1915 to 0x4D81) to 2,
            (0x0022 to 0x4D80) to 3,
            (0x0022 to 0x3280) to 3,
            (0x0022 to 0x4E83) to 4,
            (0x0022 to 0x3183) to 5,
            (0x0022 to 0x3283) to 6,
            (0x0022 to 0x4F84) to 7,
            (0x0022 to 0x5081) to TOUCH_FILM_PEN,
            (0x0022 to 0x3281) to TOUCH_FILM_PEN,
            (0x0022 to 0x5183) to 9,
            (0x0022 to 0x5184) to 9,
            (0x0022 to 0x5185) to 10,
        )

        @Volatile
        private var instance: StylusController? = null

        fun get(context: Context): StylusController =
            instance ?: synchronized(this) {
                instance ?: StylusController(context.applicationContext).also { instance = it }
            }
    }
}
