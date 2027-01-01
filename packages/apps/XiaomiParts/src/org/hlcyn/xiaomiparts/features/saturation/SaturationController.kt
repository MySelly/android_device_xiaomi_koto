/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.saturation

import android.content.ComponentName
import android.content.Context
import android.os.Parcel
import android.os.RemoteException
import android.os.ServiceManager
import android.service.quicksettings.TileService
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.hlcyn.xiaomiparts.core.PartsConfig
import org.hlcyn.xiaomiparts.core.PartsPrefs
import org.hlcyn.xiaomiparts.core.PerAppSignerStore

class SaturationController private constructor(private val appContext: Context) {

    private val prefs = PartsPrefs.get(appContext)
    private val config = PartsConfig.get(appContext)

    private val _saturation = MutableStateFlow(readSavedSaturation())
    val saturation: StateFlow<Int> = _saturation.asStateFlow()

    private val _perAppEnabled = MutableStateFlow(prefs.getBoolean(KEY_PER_APP_ENABLED, false))
    val perAppEnabled: StateFlow<Boolean> = _perAppEnabled.asStateFlow()

    private val _excludedPackages = MutableStateFlow(readExcludedPackages())
    val excludedPackages: StateFlow<Set<String>> = _excludedPackages.asStateFlow()

    @Volatile
    private var lastForegroundPkg: String = ""

    @Volatile
    private var neutralApplied = false

    private fun readSavedSaturation(): Int =
        prefs.getInt(KEY_SATURATION, DEFAULT_SATURATION).coerceIn(MIN_SATURATION, MAX_SATURATION)

    private fun readExcludedPackages(): Set<String> =
        prefs.getStringSet(KEY_EXCLUDED_PACKAGES, emptySet())?.toSet() ?: emptySet()

    fun setSaturation(value: Int) {
        val clamped = value.coerceIn(MIN_SATURATION, MAX_SATURATION)
        prefs.edit().putInt(KEY_SATURATION, clamped).apply()
        _saturation.value = clamped
        applyCurrentState()
        requestTileUpdate()
    }

    fun resetToDefault() = setSaturation(DEFAULT_SATURATION)

    fun setPerAppEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PER_APP_ENABLED, enabled).apply()
        _perAppEnabled.value = enabled
        applyCurrentState()
    }

    fun setPackageExcluded(packageName: String, excluded: Boolean) {
        setPackagesExcludedBulk(setOf(packageName), excluded)
    }

    fun setPackagesExcludedBulk(packages: Set<String>, excluded: Boolean) {
        if (packages.isEmpty()) return
        val updated = _excludedPackages.value.toMutableSet().apply {
            if (excluded) {
                packages.forEach { pkg ->
                    add(pkg)
                    PerAppSignerStore.recordPackageSigner(appContext, pkg)
                }
            } else {
                removeAll(packages)
            }
        }
        prefs.edit().putStringSet(KEY_EXCLUDED_PACKAGES, updated).apply()
        _excludedPackages.value = updated.toSet()
        applyCurrentState()
    }

    fun forgetPackage(packageName: String) {
        if (packageName !in _excludedPackages.value) return
        setPackageExcluded(packageName, false)
    }

    fun toggleTileState() {
        val current = _saturation.value
        if (current != DEFAULT_SATURATION) {
            prefs.edit().putInt(KEY_TILE_LAST_CUSTOM, current).apply()
            setSaturation(DEFAULT_SATURATION)
        } else {
            val savedCustom = prefs.getInt(KEY_TILE_LAST_CUSTOM, DEFAULT_CUSTOM_SATURATION)
            setSaturation(savedCustom)
        }
    }

    fun onForegroundApp(packageName: String) {
        if (!config.saturationSupported) return
        lastForegroundPkg = packageName
        applyCurrentState()
    }

    fun applyCurrentState() {
        if (!config.saturationSupported) return
        val level = _saturation.value
        val useNeutral = _perAppEnabled.value &&
            lastForegroundPkg in _excludedPackages.value &&
            PerAppSignerStore.verifyPackageSigner(appContext, lastForegroundPkg)
        val targetFloat = if (useNeutral) NEUTRAL else toSurfaceFlingerFloat(level)
        applySurfaceFlingerSaturation(targetFloat)
    }

    private fun toSurfaceFlingerFloat(level: Int): Float =
        level / 100.0f

    private fun applySurfaceFlingerSaturation(value: Float) {
        // Any other value makes SurfaceFlinger compose every layer on the GPU, so the neutral
        // one has to be exact and is sent only once.
        val neutral = value == NEUTRAL
        if (neutral && neutralApplied) return
        val sf = ServiceManager.getService("SurfaceFlinger") ?: run {
            Log.w(TAG, "SurfaceFlinger service unavailable")
            return
        }
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken("android.ui.ISurfaceComposer")
            data.writeFloat(value)
            sf.transact(SURFACE_FLINGER_TX_SATURATION, data, null, 0)
            neutralApplied = neutral
        } catch (e: RemoteException) {
            Log.e(TAG, "SurfaceFlinger saturation transact failed: ${e.message}")
        } finally {
            data.recycle()
        }
    }

    private fun requestTileUpdate() {
        runCatching {
            TileService.requestListeningState(
                appContext,
                ComponentName(appContext, SaturationTileService::class.java)
            )
        }
    }

    companion object {
        private const val TAG = "SaturationController"
        private const val NEUTRAL = 1.0f
        private const val SURFACE_FLINGER_TX_SATURATION = 1022
        private const val KEY_SATURATION = "saturation_level"
        private const val KEY_TILE_LAST_CUSTOM = "saturation_tile_last_custom"
        private const val KEY_PER_APP_ENABLED = "saturation_per_app_enabled"
        private const val KEY_EXCLUDED_PACKAGES = "saturation_excluded_packages"

        const val MIN_SATURATION = 0
        const val MAX_SATURATION = 200
        const val DEFAULT_SATURATION = 100
        private const val DEFAULT_CUSTOM_SATURATION = 120

        @Volatile
        private var instance: SaturationController? = null

        fun get(context: Context): SaturationController =
            instance ?: synchronized(this) {
                instance ?: SaturationController(context.applicationContext).also { instance = it }
            }
    }
}
