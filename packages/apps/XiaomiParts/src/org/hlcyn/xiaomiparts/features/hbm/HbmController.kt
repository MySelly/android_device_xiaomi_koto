/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.hbm

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.hlcyn.xiaomiparts.core.PartsConfig
import org.hlcyn.xiaomiparts.core.PartsPrefs
import org.hlcyn.xiaomiparts.core.SysfsIo

class HbmController private constructor(private val appContext: Context) {

    val config = PartsConfig.get(appContext)
    private val prefs = PartsPrefs.get(appContext)

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _forceHbmEnabled = MutableStateFlow(false)
    val forceHbmEnabled: StateFlow<Boolean> = _forceHbmEnabled.asStateFlow()

    private val _disableOnScreenOff = MutableStateFlow(
        prefs.getBoolean(KEY_DISABLE_ON_SCREEN_OFF, config.hbmDefaultDisableOnScreenOff)
    )
    val disableOnScreenOff: StateFlow<Boolean> = _disableOnScreenOff.asStateFlow()

    private val _autoHbmEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUTO_HBM, false))
    val autoHbmEnabled: StateFlow<Boolean> = _autoHbmEnabled.asStateFlow()

    private val _thresholdLux = MutableStateFlow(
        prefs.getInt(KEY_THRESHOLD_LUX, config.autoHbmThresholdLux)
            .coerceIn(MIN_THRESHOLD_LUX, MAX_THRESHOLD_LUX)
    )
    val thresholdLux: StateFlow<Int> = _thresholdLux.asStateFlow()

    private val _ambientLux = MutableStateFlow<Float?>(null)
    val ambientLux: StateFlow<Float?> = _ambientLux.asStateFlow()

    @Volatile
    private var autoActivatedHbm = false

    private var highLuxSinceMs = 0L
    private var lowLuxSinceMs = 0L
    private var onAutoHbmChangedListener: ((Boolean) -> Unit)? = null

    val isAvailable: Boolean
        get() = config.hbmSupported && SysfsIo.exists(config.hbmNode)

    val autoHbmSupported: Boolean
        get() = config.autoHbmSupported

    val disableLux: Int
        get() {
            val threshold = _thresholdLux.value
            return if (threshold == config.autoHbmThresholdLux) {
                config.autoHbmDisableLux
            } else {
                (threshold / 2).coerceIn(0, threshold - 500)
            }
        }

    fun setOnAutoHbmChangedListener(listener: ((Boolean) -> Unit)?) {
        onAutoHbmChangedListener = listener
    }

    @Synchronized
    fun setForceHbmEnabled(enable: Boolean): Boolean {
        if (!config.hbmSupported) return false
        highLuxSinceMs = 0L
        lowLuxSinceMs = 0L
        autoActivatedHbm = false
        if (!enable) {
            _forceHbmEnabled.value = false
            return disposeHardwareState()
        }
        val ok = SysfsIo.writeLine(config.hbmNode, config.hbmEnableValue)
        if (ok) {
            _forceHbmEnabled.value = true
            _enabled.value = true
            requestTileUpdate()
        }
        return ok
    }

    @Synchronized
    fun setEnabled(enable: Boolean): Boolean = setForceHbmEnabled(enable)

    @Synchronized
    private fun setEnabledInternal(enable: Boolean, fromAuto: Boolean): Boolean {
        if (!config.hbmSupported) return false
        if (!fromAuto) {
            autoActivatedHbm = false
        }
        val value = if (enable) config.hbmEnableValue else config.hbmDisableValue
        val ok = SysfsIo.writeLine(config.hbmNode, value)
        if (ok) {
            _enabled.value = enable
            requestTileUpdate()
        }
        return ok
    }

    @Synchronized
    private fun disposeHardwareState(): Boolean {
        highLuxSinceMs = 0L
        lowLuxSinceMs = 0L
        autoActivatedHbm = false
        _forceHbmEnabled.value = false
        val ok = if (config.hbmSupported && SysfsIo.exists(config.hbmNode)) {
            SysfsIo.writeLine(config.hbmNode, config.hbmDisableValue)
        } else {
            false
        }
        _enabled.value = false
        requestTileUpdate()
        return ok
    }

    @Synchronized
    fun disposeOnBoot() {
        if (!config.hbmSupported) return
        _ambientLux.value = null
        disposeHardwareState()
    }

    @Synchronized
    fun disposeOnShutdown() {
        if (!config.hbmSupported) return
        _ambientLux.value = null
        disposeHardwareState()
    }

    @Synchronized
    fun toggleAutoHbm(): Boolean {
        if (_forceHbmEnabled.value) {
            return setForceHbmEnabled(false)
        }
        return if (config.autoHbmSupported) {
            setAutoHbmEnabled(!_autoHbmEnabled.value)
            true
        } else {
            setForceHbmEnabled(!_enabled.value)
        }
    }

    @Synchronized
    fun toggleForceHbm(): Boolean = setForceHbmEnabled(!_forceHbmEnabled.value)

    fun setThresholdLux(lux: Int) {
        val clamped = lux.coerceIn(MIN_THRESHOLD_LUX, MAX_THRESHOLD_LUX)
        prefs.edit().putInt(KEY_THRESHOLD_LUX, clamped).apply()
        _thresholdLux.value = clamped
        highLuxSinceMs = 0L
        lowLuxSinceMs = 0L
    }

    fun setDisableOnScreenOff(disable: Boolean) {
        prefs.edit().putBoolean(KEY_DISABLE_ON_SCREEN_OFF, disable).apply()
        _disableOnScreenOff.value = disable
    }

    @Synchronized
    fun setAutoHbmEnabled(enable: Boolean) {
        if (!config.autoHbmSupported) return
        prefs.edit().putBoolean(KEY_AUTO_HBM, enable).apply()
        _autoHbmEnabled.value = enable
        highLuxSinceMs = 0L
        lowLuxSinceMs = 0L
        if (!enable) {
            _ambientLux.value = null
            autoActivatedHbm = false
            if (!_forceHbmEnabled.value) {
                disposeHardwareState()
            }
        }
        requestTileUpdate()
        onAutoHbmChangedListener?.invoke(enable)
    }

    @Synchronized
    fun onAmbientLux(lux: Float, elapsedRealtimeMs: Long) {
        _ambientLux.value = lux
        if (!config.autoHbmSupported || !_autoHbmEnabled.value || _forceHbmEnabled.value) return

        val triggerLux = _thresholdLux.value
        val stopLux = disableLux
        when {
            lux >= triggerLux -> {
                lowLuxSinceMs = 0L
                if (!_enabled.value) {
                    if (highLuxSinceMs == 0L) {
                        highLuxSinceMs = elapsedRealtimeMs
                    }
                    if (elapsedRealtimeMs - highLuxSinceMs >= config.autoHbmDebounceMs) {
                        autoActivatedHbm = true
                        setEnabledInternal(true, fromAuto = true)
                    }
                }
            }
            lux <= stopLux -> {
                highLuxSinceMs = 0L
                if (_enabled.value && autoActivatedHbm) {
                    if (lowLuxSinceMs == 0L) {
                        lowLuxSinceMs = elapsedRealtimeMs
                    }
                    if (elapsedRealtimeMs - lowLuxSinceMs >= config.autoHbmDebounceMs) {
                        autoActivatedHbm = false
                        disposeHardwareState()
                    }
                }
            }
            else -> {
                highLuxSinceMs = 0L
                lowLuxSinceMs = 0L
            }
        }
    }

    @Synchronized
    fun onScreenOff() {
        if (!config.hbmSupported) return
        highLuxSinceMs = 0L
        lowLuxSinceMs = 0L
        _ambientLux.value = null
        if (_disableOnScreenOff.value) {
            if (_enabled.value || _forceHbmEnabled.value || autoActivatedHbm) {
                disposeHardwareState()
            }
        } else if (autoActivatedHbm) {
            autoActivatedHbm = false
            if (!_forceHbmEnabled.value) {
                disposeHardwareState()
            }
        }
        requestTileUpdate()
    }

    private fun requestTileUpdate() {
        runCatching {
            TileService.requestListeningState(
                appContext,
                ComponentName(appContext, HbmTileService::class.java)
            )
        }
    }

    companion object {
        const val MIN_THRESHOLD_LUX = 5000
        const val MAX_THRESHOLD_LUX = 40000
        private const val KEY_DISABLE_ON_SCREEN_OFF = "hbm_disable_on_screen_off"
        private const val KEY_AUTO_HBM = "hbm_auto_enabled"
        private const val KEY_THRESHOLD_LUX = "hbm_threshold_lux"

        @Volatile
        private var instance: HbmController? = null

        fun get(context: Context): HbmController =
            instance ?: synchronized(this) {
                instance ?: HbmController(context.applicationContext).also { instance = it }
            }
    }
}
