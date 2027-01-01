/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.gametouch

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.service.quicksettings.TileService
import android.view.Display
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.hlcyn.xiaomiparts.core.PartsConfig
import org.hlcyn.xiaomiparts.core.PartsPrefs
import org.hlcyn.xiaomiparts.core.PerAppSignerStore
import org.hlcyn.xiaomiparts.core.SysfsIo

data class TouchModeRange(
    val min: Int,
    val max: Int,
    val def: Int,
)

data class AppTouchConfig(
    val enabled: Boolean,
    val expertMode: Boolean,
    val expertPreset: Int,
    val tuning: Map<Int, Int>,
)

class GameTouchController private constructor(private val appContext: Context) {

    private val config = PartsConfig.get(appContext)
    private val prefs = PartsPrefs.get(appContext)

    private val _customPackages = MutableStateFlow(readCustomPackages())
    val customPackages: StateFlow<Set<String>> = _customPackages.asStateFlow()

    private val _manualOverride = MutableStateFlow(false)
    val manualOverride: StateFlow<Boolean> = _manualOverride.asStateFlow()

    private val _configVersion = MutableStateFlow(0L)
    val configVersion: StateFlow<Long> = _configVersion.asStateFlow()

    @Volatile
    private var gameModeActive = false

    @Volatile
    private var activePackage: String? = null

    @Volatile
    private var screenOn = true

    private var onActiveChangedListener: ((Boolean) -> Unit)? = null

    private fun readCustomPackages(): Set<String> =
        prefs.getStringSet(KEY_CUSTOM_PACKAGES, emptySet())?.toSet() ?: emptySet()

    fun setOnActiveChangedListener(listener: ((Boolean) -> Unit)?) {
        onActiveChangedListener = listener
    }

    fun hasMonitorWork(): Boolean =
        config.gameTouchSupported && (_manualOverride.value || anyAppEnabled())

    private fun anyAppEnabled(): Boolean =
        prefs.all.any { (key, value) -> key.startsWith(PREFIX_ENABLED) && value == true }

    fun configuredCount(): Int =
        prefs.all.count { (key, value) -> key.startsWith(PREFIX_ENABLED) && value == true }

    @Volatile
    private var halModes: Map<Int, TouchModeRange>? = null

    // The modes that the panel of this device has, with the ranges the HAL reports.
    private fun supportedModes(): Map<Int, TouchModeRange> {
        halModes?.let { return it }
        if (!useHalBackend()) return emptyMap()
        val modes = (TUNING_RANGES.keys + TOUCH_EXPERT_MODE + TOUCH_SUPER_REPORT + TOUCH_PANEL_ORIENTATION)
            .mapNotNull { mode ->
                val query = TouchFeatureBackend.queryMode(mode)
                val min = query.min ?: return emptyMap()
                val max = query.max ?: return emptyMap()
                if (max > min) mode to TouchModeRange(min, max, query.def ?: min) else null
            }
            .toMap()
        halModes = modes
        return modes
    }

    fun isModeSupported(mode: Int): Boolean = mode in supportedModes()

    private fun setMode(mode: Int, value: Int) {
        if (isModeSupported(mode)) TouchFeatureBackend.setModeValue(mode, value)
    }

    private fun useHalBackend(): Boolean =
        config.gameTouchBackend != "sysfs" && TouchFeatureBackend.isAvailable()

    fun isAvailable(): Boolean =
        config.gameTouchSupported &&
            (useHalBackend() || (config.touchSamplingSupported && SysfsIo.exists(config.touchSamplingNode)))

    fun isEnabled(pkg: String): Boolean = prefs.getBoolean(enabledKey(pkg), false)

    fun isExpert(pkg: String): Boolean = prefs.getBoolean(expertKey(pkg), false)

    fun expertPreset(pkg: String): Int =
        prefs.getInt(expertPresetKey(pkg), EXPERT_RANGE.def).coerceIn(EXPERT_RANGE.min, EXPERT_RANGE.max)

    fun tuningValue(pkg: String, mode: Int): Int {
        val range = TUNING_RANGES.getValue(mode)
        return prefs.getInt(tuneKey(pkg, mode), range.def).coerceIn(range.min, range.max)
    }

    fun getAppConfig(pkg: String): AppTouchConfig = AppTouchConfig(
        enabled = isEnabled(pkg),
        expertMode = isExpert(pkg),
        expertPreset = expertPreset(pkg),
        tuning = TUNING_RANGES.keys.associateWith { tuningValue(pkg, it) },
    )

    fun setAppEnabled(pkg: String, enabled: Boolean) {
        prefs.edit().putBoolean(enabledKey(pkg), enabled).apply()
        if (enabled) {
            PerAppSignerStore.recordPackageSigner(appContext, pkg)
        }
        bumpVersion()
        if (!enabled && activePackage == pkg && !_manualOverride.value) {
            deactivateLocked()
        } else if (enabled && activePackage == pkg && !_manualOverride.value) {
            applyAppTuning(pkg)
        }
    }

    fun setExpertMode(pkg: String, expert: Boolean) {
        prefs.edit().putBoolean(expertKey(pkg), expert).apply()
        bumpVersion()
        if (activePackage == pkg && gameModeActive) {
            applyAppTuning(pkg)
        }
    }

    fun setExpertPreset(pkg: String, preset: Int) {
        val clamped = preset.coerceIn(EXPERT_RANGE.min, EXPERT_RANGE.max)
        prefs.edit().putInt(expertPresetKey(pkg), clamped).apply()
        bumpVersion()
        if (activePackage == pkg && gameModeActive && isExpert(pkg)) {
            setMode(TOUCH_EXPERT_MODE, clamped)
        }
    }

    fun setTuningValue(pkg: String, mode: Int, value: Int) {
        val range = TUNING_RANGES[mode] ?: return
        val clamped = value.coerceIn(range.min, range.max)
        prefs.edit().putInt(tuneKey(pkg, mode), clamped).apply()
        bumpVersion()
        if (activePackage == pkg && gameModeActive && !isExpert(pkg)) {
            setMode(mode, clamped)
        }
    }

    fun resetAppConfig(pkg: String) {
        prefs.edit().apply {
            remove(enabledKey(pkg))
            remove(expertKey(pkg))
            remove(expertPresetKey(pkg))
            TUNING_RANGES.keys.forEach { remove(tuneKey(pkg, it)) }
            apply()
        }
        bumpVersion()
        if (activePackage == pkg && !_manualOverride.value) {
            deactivateLocked()
        }
    }

    fun addCustomPackage(pkg: String) {
        if (runCatching { appContext.packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0)) }.isFailure) {
            return
        }
        PerAppSignerStore.recordPackageSigner(appContext, pkg)
        val next = _customPackages.value.toMutableSet().apply { add(pkg) }
        prefs.edit().putStringSet(KEY_CUSTOM_PACKAGES, next).apply()
        _customPackages.value = next.toSet()
    }

    fun removeCustomPackage(pkg: String) {
        val next = _customPackages.value.toMutableSet().apply { remove(pkg) }
        prefs.edit().putStringSet(KEY_CUSTOM_PACKAGES, next).apply()
        _customPackages.value = next.toSet()
        resetAppConfig(pkg)
    }

    fun forgetPackage(pkg: String) {
        if (pkg in _customPackages.value) {
            removeCustomPackage(pkg)
        } else if (prefs.contains(enabledKey(pkg))) {
            resetAppConfig(pkg)
        }
    }

    @Synchronized
    fun setManualOverride(enabled: Boolean) {
        if (!config.gameTouchSupported) return
        _manualOverride.value = enabled
        if (enabled) {
            activateLocked(pkg = null)
        } else {
            deactivateLocked()
        }
        requestTileUpdate()
    }

    @Synchronized
    fun onForegroundApp(packageName: String) {
        if (!config.gameTouchSupported || !screenOn || _manualOverride.value) return
        if (isEnabled(packageName) && PerAppSignerStore.verifyPackageSigner(appContext, packageName)) {
            if (!gameModeActive) {
                activateLocked(packageName)
            } else if (activePackage != packageName) {
                activePackage = packageName
                applyAppTuning(packageName)
            }
        } else if (gameModeActive) {
            deactivateLocked()
        }
    }

    @Synchronized
    fun onScreenOff() {
        screenOn = false
        if (gameModeActive) {
            deactivateLocked()
        }
    }

    @Synchronized
    fun onScreenOn(foregroundPkg: String?) {
        screenOn = true
        if (_manualOverride.value) {
            activateLocked(pkg = null)
        } else if (foregroundPkg != null) {
            onForegroundApp(foregroundPkg)
        }
    }

    fun updatePanelOrientationFromDisplay() {
        if (!config.gameTouchSupported || !gameModeActive || !useHalBackend()) return
        val rotation = appContext.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)
            ?.rotation ?: return
        setMode(TOUCH_PANEL_ORIENTATION, rotation)
    }

    private fun activateLocked(pkg: String?) {
        val halReady = useHalBackend()
        gameModeActive = true
        activePackage = pkg
        if (halReady) {
            // The game mode writes some of the values below, so it has to come first.
            TouchFeatureBackend.setModeValue(TOUCH_GAME_MODE, 1)
            setMode(TOUCH_SUPER_REPORT, 1)
            if (pkg != null) {
                applyAppTuning(pkg)
            }
            updatePanelOrientationFromDisplay()
        }
        if (config.touchSamplingSupported) {
            SysfsIo.writeLine(config.touchSamplingNode, config.touchSamplingEnableValue)
        }
        onActiveChangedListener?.invoke(true)
    }

    private fun deactivateLocked() {
        if (!gameModeActive) return
        if (useHalBackend()) {
            TouchFeatureBackend.setModeValue(TOUCH_GAME_MODE, 0)
            supportedModes().forEach { (mode, range) ->
                TouchFeatureBackend.setModeValue(mode, range.def)
            }
        }
        if (config.touchSamplingSupported) {
            SysfsIo.writeLine(config.touchSamplingNode, config.touchSamplingDisableValue)
        }
        gameModeActive = false
        activePackage = null
        onActiveChangedListener?.invoke(false)
    }

    private fun applyAppTuning(pkg: String) {
        if (!useHalBackend()) return
        if (isExpert(pkg) && isModeSupported(TOUCH_EXPERT_MODE)) {
            setMode(TOUCH_EXPERT_MODE, expertPreset(pkg))
            return
        }
        setMode(TOUCH_EXPERT_MODE, 0)
        TUNING_RANGES.keys.forEach { mode ->
            setMode(mode, tuningValue(pkg, mode))
        }
    }

    private fun bumpVersion() {
        _configVersion.value = _configVersion.value + 1
    }

    private fun requestTileUpdate() {
        runCatching {
            TileService.requestListeningState(
                appContext,
                ComponentName(appContext, GameTouchTileService::class.java)
            )
        }
    }

    companion object {
        const val TOUCH_GAME_MODE = 0
        const val TOUCH_UP_THRESHOLD = 2
        const val TOUCH_TOLERANCE = 3
        const val TOUCH_AIM_SENSITIVITY = 4
        const val TOUCH_TAP_STABILITY = 5
        const val TOUCH_EXPERT_MODE = 6
        const val TOUCH_EDGE_FILTER = 7
        const val TOUCH_PANEL_ORIENTATION = 8
        const val TOUCH_SUPER_REPORT = 202

        val TUNING_RANGES = linkedMapOf(
            TOUCH_UP_THRESHOLD to TouchModeRange(0, 4, 3),
            TOUCH_TOLERANCE to TouchModeRange(0, 4, 3),
            TOUCH_AIM_SENSITIVITY to TouchModeRange(0, 4, 2),
            TOUCH_TAP_STABILITY to TouchModeRange(0, 4, 2),
            TOUCH_EDGE_FILTER to TouchModeRange(0, 3, 2),
        )

        val EXPERT_RANGE = TouchModeRange(1, 3, 1)

        private const val KEY_CUSTOM_PACKAGES = "gt_custom_packages"
        private const val PREFIX_ENABLED = "gt_enabled_"

        private fun enabledKey(pkg: String) = "$PREFIX_ENABLED$pkg"
        private fun expertKey(pkg: String) = "gt_expert_$pkg"
        private fun expertPresetKey(pkg: String) = "gt_expert_preset_$pkg"
        private fun tuneKey(pkg: String, mode: Int) = "gt_tune_${pkg}_$mode"

        @Volatile
        private var instance: GameTouchController? = null

        fun get(context: Context): GameTouchController =
            instance ?: synchronized(this) {
                instance ?: GameTouchController(context.applicationContext).also { instance = it }
            }
    }
}
