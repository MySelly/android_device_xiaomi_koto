/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.refreshrate

import android.app.ActivityTaskManager
import android.content.ComponentName
import android.content.Context
import android.hardware.display.DisplayManager
import android.provider.Settings
import android.service.quicksettings.TileService
import android.view.Display
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.hlcyn.xiaomiparts.core.PartsConfig
import org.hlcyn.xiaomiparts.core.PartsPrefs
import org.hlcyn.xiaomiparts.core.PerAppSignerStore

class RefreshRateController private constructor(private val appContext: Context) {

    private val config = PartsConfig.get(appContext)
    private val prefs = PartsPrefs.get(appContext)

    val supportedRefreshRates: List<Int> = querySupportedRates()

    private val _overrides = MutableStateFlow(readSavedOverrides())
    val overrides: StateFlow<Map<String, Int>> = _overrides.asStateFlow()

    @Volatile
    private var activeOverridePkg: String? = null

    @Volatile
    private var screenOn: Boolean = true

    // Set while a pen is in use, goes before the rates of the apps.
    private var stylusRate: Int? = null

    private var savedMinRateRaw: String? = null
    private var savedPeakRateRaw: String? = null

    init {
        // The override lives in the global settings and outlasts a crash or a reboot.
        if (prefs.getBoolean(KEY_BASELINE_SAVED, false)) {
            savedMinRateRaw = prefs.getString(KEY_BASELINE_MIN, null)
            savedPeakRateRaw = prefs.getString(KEY_BASELINE_PEAK, null)
            restoreBaselineLocked()
        }
    }

    private fun querySupportedRates(): List<Int> {
        val display = appContext.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)
        return display?.supportedModes
            ?.map { it.refreshRate.roundToInt() }
            ?.filter { it > 0 }
            ?.distinct()
            ?.sorted()
            ?: emptyList()
    }

    private fun readSavedOverrides(): Map<String, Int> {
        val raw = prefs.getStringSet(KEY_OVERRIDES, emptySet()) ?: return emptyMap()
        val result = HashMap<String, Int>()
        for (entry in raw) {
            val parts = entry.split("=", limit = 2)
            val hz = parts.getOrNull(1)?.toIntOrNull()
            if (parts.size == 2 && hz != null && hz in supportedRefreshRates) {
                result[parts[0]] = hz
            }
        }
        return result
    }

    private fun persistOverrides(map: Map<String, Int>) {
        val encoded = map.entries
            .filter { it.value in supportedRefreshRates }
            .mapTo(HashSet()) { "${it.key}=${it.value}" }
        prefs.edit().putStringSet(KEY_OVERRIDES, encoded).apply()
        _overrides.value = map
    }

    @Synchronized
    fun setAppRefreshRate(packageName: String, hz: Int?) {
        setAppsRefreshRateBulk(setOf(packageName), hz)
    }

    @Synchronized
    fun setAppsRefreshRateBulk(packages: Set<String>, hz: Int?) {
        if (packages.isEmpty()) return
        val next = _overrides.value.toMutableMap()
        if (hz == null || hz !in supportedRefreshRates) {
            packages.forEach { next.remove(it) }
        } else {
            packages.forEach { pkg ->
                next[pkg] = hz
                PerAppSignerStore.recordPackageSigner(appContext, pkg)
            }
        }
        persistOverrides(next)
        if (screenOn) {
            val fg = currentForegroundPackage()
            if (fg != null && fg in packages) {
                applyForPackageLocked(fg)
            }
        }
    }

    @Synchronized
    fun forgetPackage(packageName: String) {
        if (packageName !in _overrides.value && activeOverridePkg != packageName) return
        val next = _overrides.value.toMutableMap().apply { remove(packageName) }
        persistOverrides(next)
        if (activeOverridePkg == packageName && stylusRate == null) {
            restoreBaselineLocked()
        }
    }

    @Synchronized
    fun resetAllOverrides() {
        persistOverrides(emptyMap())
        if (activeOverridePkg != null && stylusRate == null) {
            restoreBaselineLocked()
        }
    }

    @Synchronized
    fun onForegroundApp(packageName: String) {
        if (!config.perAppRefreshRateSupported || !screenOn) return
        applyForPackageLocked(packageName)
    }

    @Synchronized
    fun onScreenOff() {
        if (!config.perAppRefreshRateSupported) return
        screenOn = false
        if (activeOverridePkg != null) {
            restoreBaselineLocked()
        }
    }

    @Synchronized
    fun onScreenOn(foregroundPkg: String?) {
        if (!config.perAppRefreshRateSupported) return
        screenOn = true
        if (foregroundPkg != null) {
            applyForPackageLocked(foregroundPkg)
        }
    }

    @Synchronized
    fun setStylusRate(hz: Int?) {
        val next = hz?.takeIf { it in supportedRefreshRates }
        if (!config.perAppRefreshRateSupported || next == stylusRate) return
        stylusRate = next
        if (screenOn) {
            applyForPackageLocked(currentForegroundPackage().orEmpty())
        }
    }

    fun getCurrentPeakRateHz(): Int {
        val peak = Settings.System.getFloat(
            appContext.contentResolver,
            Settings.System.PEAK_REFRESH_RATE,
            -1f,
        )
        val max = supportedRefreshRates.lastOrNull() ?: 60
        // The framework stores infinity for "as high as the panel goes".
        return if (peak > 0f && peak < max) peak.roundToInt() else max
    }

    @Synchronized
    fun cycleGlobalPeakRate(): Int? {
        if (supportedRefreshRates.size < 2) return null
        val current = getCurrentPeakRateHz()
        val idx = supportedRefreshRates.indexOfFirst { it >= current }
        val nextHz = supportedRefreshRates[(idx + 1) % supportedRefreshRates.size]
        val cr = appContext.contentResolver
        Settings.System.putFloat(cr, Settings.System.PEAK_REFRESH_RATE, nextHz.toFloat())
        val minHz = Settings.System.getFloat(cr, Settings.System.MIN_REFRESH_RATE, 0f)
        if (minHz > nextHz) {
            Settings.System.putFloat(cr, Settings.System.MIN_REFRESH_RATE, nextHz.toFloat())
        }
        // Keep baseline in sync when toggling from QS outside a per-app override.
        if (activeOverridePkg == null) {
            savedPeakRateRaw = nextHz.toString()
        }
        requestTileUpdate()
        return nextHz
    }

    private fun applyForPackageLocked(packageName: String) {
        val targetHz = stylusRate ?: _overrides.value[packageName]
            ?.takeIf { PerAppSignerStore.verifyPackageSigner(appContext, packageName) }
        if (targetHz != null) {
            if (activeOverridePkg == null) {
                val cr = appContext.contentResolver
                savedMinRateRaw = Settings.System.getString(cr, Settings.System.MIN_REFRESH_RATE)
                savedPeakRateRaw = Settings.System.getString(cr, Settings.System.PEAK_REFRESH_RATE)
                prefs.edit()
                    .putBoolean(KEY_BASELINE_SAVED, true)
                    .putString(KEY_BASELINE_MIN, savedMinRateRaw)
                    .putString(KEY_BASELINE_PEAK, savedPeakRateRaw)
                    .commit()
            }
            activeOverridePkg = packageName
            val cr = appContext.contentResolver
            Settings.System.putFloat(cr, Settings.System.MIN_REFRESH_RATE, targetHz.toFloat())
            Settings.System.putFloat(cr, Settings.System.PEAK_REFRESH_RATE, targetHz.toFloat())
            requestTileUpdate()
        } else if (activeOverridePkg != null) {
            restoreBaselineLocked()
        }
    }

    private fun restoreBaselineLocked() {
        val cr = appContext.contentResolver
        Settings.System.putString(cr, Settings.System.MIN_REFRESH_RATE, savedMinRateRaw)
        Settings.System.putString(cr, Settings.System.PEAK_REFRESH_RATE, savedPeakRateRaw)
        savedMinRateRaw = null
        savedPeakRateRaw = null
        activeOverridePkg = null
        prefs.edit()
            .remove(KEY_BASELINE_SAVED)
            .remove(KEY_BASELINE_MIN)
            .remove(KEY_BASELINE_PEAK)
            .apply()
        requestTileUpdate()
    }

    private fun currentForegroundPackage(): String? =
        runCatching {
            ActivityTaskManager.getService().focusedRootTaskInfo?.topActivity?.packageName
        }.getOrNull()

    private fun requestTileUpdate() {
        runCatching {
            TileService.requestListeningState(
                appContext,
                ComponentName(appContext, RefreshRateTileService::class.java),
            )
        }
    }

    companion object {
        private const val KEY_OVERRIDES = "refresh_rate_app_overrides"
        private const val KEY_BASELINE_SAVED = "refresh_rate_baseline_saved"
        private const val KEY_BASELINE_MIN = "refresh_rate_baseline_min"
        private const val KEY_BASELINE_PEAK = "refresh_rate_baseline_peak"

        @Volatile
        private var instance: RefreshRateController? = null

        fun get(context: Context): RefreshRateController =
            instance ?: synchronized(this) {
                instance ?: RefreshRateController(context.applicationContext).also { instance = it }
            }
    }
}
