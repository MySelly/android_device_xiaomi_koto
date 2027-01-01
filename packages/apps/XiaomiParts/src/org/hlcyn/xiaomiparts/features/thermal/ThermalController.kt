/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.thermal

import android.app.ActivityTaskManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.hlcyn.xiaomiparts.R
import org.hlcyn.xiaomiparts.core.PartsConfig
import org.hlcyn.xiaomiparts.core.PartsPrefs
import org.hlcyn.xiaomiparts.core.PerAppSignerStore
import org.hlcyn.xiaomiparts.core.SysfsIo
import org.hlcyn.xiaomiparts.core.ThermalProfileSpec

class ThermalController private constructor(private val appContext: Context) {

    private val config = PartsConfig.get(appContext)
    private val prefs = PartsPrefs.get(appContext)

    val profiles: List<ThermalProfileSpec> = config.thermalProfiles
    private val supportedTokens: Set<String> = profiles.mapTo(HashSet()) { it.token }
    private val defaultSpec: ThermalProfileSpec =
        profiles.firstOrNull { it.token == TOKEN_DEFAULT } ?: profiles.firstOrNull()
            ?: ThermalProfileSpec(TOKEN_DEFAULT, "0")

    private val _overrides = MutableStateFlow(readSavedOverrides())
    val overrides: StateFlow<Map<String, String>> = _overrides.asStateFlow()

    @Volatile
    private var lastForegroundPkg: String = ""

    @Volatile
    private var screenOn: Boolean = true

    private fun readSavedOverrides(): Map<String, String> {
        val raw = prefs.getStringSet(KEY_OVERRIDES, emptySet()) ?: return emptyMap()
        val result = HashMap<String, String>()
        for (entry in raw) {
            val parts = entry.split("=", limit = 2)
            if (parts.size == 2 && parts[1] in supportedTokens && parts[1] != defaultSpec.token) {
                result[parts[0]] = parts[1]
            }
        }
        return result
    }

    private fun persistOverrides(map: Map<String, String>) {
        val encoded = map.entries
            .filter { it.value in supportedTokens && it.value != defaultSpec.token }
            .mapTo(HashSet()) { "${it.key}=${it.value}" }
        prefs.edit().putStringSet(KEY_OVERRIDES, encoded).apply()
        _overrides.value = map
    }

    fun getAssignedToken(packageName: String): String? = _overrides.value[packageName]

    fun getEffectiveToken(packageName: String): String {
        val assigned = _overrides.value[packageName]
        if (assigned != null && assigned in supportedTokens) {
            if (PerAppSignerStore.verifyPackageSigner(appContext, packageName)) {
                return assigned
            }
        }
        val detected = autoDetectToken(packageName)
        return if (detected in supportedTokens) detected else defaultSpec.token
    }

    fun getDisplayToken(packageName: String, isGame: Boolean): String {
        val assigned = _overrides.value[packageName]
        if (assigned != null && assigned in supportedTokens) {
            return assigned
        }
        return autoDetectToken(packageName, isGame)
    }

    fun setAppProfile(packageName: String, token: String?) {
        setAppsProfileBulk(setOf(packageName), token)
    }

    fun setAppsProfileBulk(packages: Set<String>, token: String?) {
        if (packages.isEmpty()) return
        val next = _overrides.value.toMutableMap()
        if (token == null || token == defaultSpec.token || token !in supportedTokens) {
            packages.forEach { next.remove(it) }
        } else {
            packages.forEach { pkg ->
                next[pkg] = token
                PerAppSignerStore.recordPackageSigner(appContext, pkg)
            }
        }
        persistOverrides(next)
        if (screenOn) {
            val fg = currentForegroundPackage()
            if (fg != null && fg in packages) {
                applyToken(getEffectiveToken(fg))
            }
        }
    }

    fun forgetPackage(packageName: String) {
        if (packageName !in _overrides.value) return
        val next = _overrides.value.toMutableMap().apply { remove(packageName) }
        persistOverrides(next)
        if (screenOn && currentForegroundPackage() == packageName) {
            applyToken(getEffectiveToken(packageName))
        }
    }

    fun resetAllOverrides() {
        persistOverrides(emptyMap())
        if (screenOn) {
            val fg = currentForegroundPackage()
            if (fg != null) applyToken(getEffectiveToken(fg)) else applyDefault()
        }
    }

    fun onForegroundApp(packageName: String) {
        if (!config.thermalSupported || !screenOn) return
        if (packageName == lastForegroundPkg) return
        lastForegroundPkg = packageName
        applyToken(getEffectiveToken(packageName))
    }

    fun onScreenOff() {
        if (!config.thermalSupported) return
        screenOn = false
        lastForegroundPkg = ""
        applyDefault()
    }

    fun onScreenOn(foregroundPkg: String?) {
        if (!config.thermalSupported) return
        screenOn = true
        lastForegroundPkg = ""
        if (foregroundPkg != null) {
            onForegroundApp(foregroundPkg)
        }
    }

    fun applyDefault() {
        if (!config.thermalSupported) return
        SysfsIo.writeLine(config.thermalSconfigNode, defaultSpec.sconfigValue)
    }

    private fun applyToken(token: String) {
        val spec = profiles.firstOrNull { it.token == token } ?: defaultSpec
        if (!SysfsIo.writeLine(config.thermalSconfigNode, spec.sconfigValue)) {
            Log.w(TAG, "Failed applying thermal token=${spec.token} sconfig=${spec.sconfigValue}")
        }
    }

    private fun currentForegroundPackage(): String? =
        runCatching {
            ActivityTaskManager.getService().focusedRootTaskInfo?.topActivity?.packageName
        }.getOrNull()

    private fun autoDetectToken(packageName: String): String {
        val pm = appContext.packageManager
        val appInfo = runCatching {
            pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
        }.getOrNull() ?: return defaultSpec.token

        return autoDetectToken(packageName, appInfo.category == ApplicationInfo.CATEGORY_GAME)
    }

    private fun autoDetectToken(packageName: String, isGame: Boolean): String {
        val lower = packageName.lowercase()
        val candidate = when {
            lower in HEAVY_GAMES -> "gaming_heavy"
            lower in BALANCED_GAMES -> "gaming_balanced"
            isGame -> "gaming_balanced"
            lower.contains("camera") || lower.contains("gcam") -> "camera"
            lower.contains("zoom") || lower.contains("meet") || lower.contains("teams") ||
                lower.contains("discord") || lower.contains("whatsapp") ||
                lower.contains("telegram") -> "video_chat"
            lower.contains("youtube") || lower.contains("netflix") || lower.contains("twitch") ||
                lower.contains("plex") || lower.contains("vlc") || lower.contains("bilibili") -> "streaming"
            lower.contains("maps") || lower.contains("waze") || lower.contains("navigation") -> "navigation"
            lower.contains("dialer") || lower.contains("incallui") -> "phone"
            lower.contains("geekbench") || lower.contains("3dmark") || lower.contains("antutu") -> "benchmark"
            else -> defaultSpec.token
        }

        // Fall back across available gaming tiers before defaulting.
        if (candidate in supportedTokens) return candidate
        if (candidate == "gaming_heavy" && "gaming_balanced" in supportedTokens) return "gaming_balanced"
        if (candidate == "gaming_light" && "gaming_balanced" in supportedTokens) return "gaming_balanced"
        return defaultSpec.token
    }

    companion object {
        private const val TAG = "ThermalController"
        private const val KEY_OVERRIDES = "thermal_app_overrides"
        const val TOKEN_DEFAULT = "default"

        private val HEAVY_GAMES = setOf(
            "com.mihoyo.genshinimpact",
            "com.mihoyo.yuanshen",
            "com.mihoyo.hkrpg",
            "com.hoyoverse.nap",
            "com.dts.freefiremax",
            "com.activision.callofduty.warzone",
            "com.epicgames.fortnite",
            "com.riotgames.league.wildrift",
            "com.proximabeta.mf.uamo",
        )

        private val BALANCED_GAMES = setOf(
            "com.tencent.ig",
            "com.pubg.krmobile",
            "com.activision.callofduty.shooter",
            "com.dts.freefireth",
            "com.mobile.legends",
            "com.supercell.brawlstars",
            "com.supercell.clashroyale",
            "com.mojang.minecraftpe",
            "com.yostaren.arknights",
        )

        fun labelResForToken(token: String): Int = when (token) {
            "default" -> R.string.thermal_profile_default
            "gaming_heavy" -> R.string.thermal_profile_gaming_heavy
            "gaming_balanced" -> R.string.thermal_profile_gaming_balanced
            "gaming_light" -> R.string.thermal_profile_gaming_light
            "camera" -> R.string.thermal_profile_camera
            "streaming" -> R.string.thermal_profile_streaming
            "video_chat" -> R.string.thermal_profile_video_chat
            "benchmark" -> R.string.thermal_profile_benchmark
            "navigation" -> R.string.thermal_profile_navigation
            "phone" -> R.string.thermal_profile_phone
            else -> R.string.thermal_profile_default
        }

        @Volatile
        private var instance: ThermalController? = null

        fun get(context: Context): ThermalController =
            instance ?: synchronized(this) {
                instance ?: ThermalController(context.applicationContext).also { instance = it }
            }
    }
}
