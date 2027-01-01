/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.core

import android.content.Context
import android.util.Log
import org.hlcyn.xiaomiparts.R

data class ThermalProfileSpec(
    val token: String,
    val sconfigValue: String,
)

class PartsConfig private constructor(context: Context) {

    private val res = context.applicationContext.resources

    val clearSpeakerSupported: Boolean = res.getBoolean(R.bool.config_clear_speaker_supported)
    val saturationSupported: Boolean = res.getBoolean(R.bool.config_saturation_supported)
    val gameTouchSupported: Boolean = res.getBoolean(R.bool.config_game_touch_supported)
    val gameTouchBackend: String = res.getString(R.string.config_game_touch_backend).trim()

    val doubleTapToWakeSupported: Boolean =
        res.getBoolean(R.bool.config_double_tap_to_wake_supported)

    val stylusSupported: Boolean = res.getBoolean(R.bool.config_stylus_supported)
    val stylusRefreshRate: Int = res.getInteger(R.integer.config_stylus_refresh_rate)
    val smartCoverSupported: Boolean = res.getBoolean(R.bool.config_smart_cover_supported)

    val touchSamplingNode: String = res.getString(R.string.config_touch_sampling_node).trim()
    val touchSamplingEnableValue: String =
        res.getString(R.string.config_touch_sampling_enable_value).trim()
    val touchSamplingDisableValue: String =
        res.getString(R.string.config_touch_sampling_disable_value).trim()
    val touchSamplingSupported: Boolean =
        res.getBoolean(R.bool.config_touch_sampling_supported) && touchSamplingNode.isNotEmpty()

    val hbmNode: String = res.getString(R.string.config_hbm_node).trim()
    val hbmEnableValue: String = res.getString(R.string.config_hbm_enable_value).trim()
    val hbmDisableValue: String = res.getString(R.string.config_hbm_disable_value).trim()
    val hbmDefaultDisableOnScreenOff: Boolean = res.getBoolean(R.bool.config_hbm_disable_on_screen_off)
    val hbmSupported: Boolean =
        res.getBoolean(R.bool.config_hbm_supported) && hbmNode.isNotEmpty()

    val autoHbmThresholdLux: Int =
        res.getInteger(R.integer.config_auto_hbm_threshold_lux).coerceAtLeast(100)
    val autoHbmDisableLux: Int =
        res.getInteger(R.integer.config_auto_hbm_disable_lux)
            .coerceIn(0, autoHbmThresholdLux - 1)
    val autoHbmDebounceMs: Long =
        res.getInteger(R.integer.config_auto_hbm_debounce_ms).toLong().coerceAtLeast(100L)
    val autoHbmSupported: Boolean =
        hbmSupported && res.getBoolean(R.bool.config_auto_hbm_supported)

    val perAppRefreshRateSupported: Boolean =
        res.getBoolean(R.bool.config_per_app_refresh_rate_supported)

    val dcDimmingNode: String = res.getString(R.string.config_dc_dimming_node).trim()
    val dcDimmingEnableValue: String = res.getString(R.string.config_dc_dimming_enable_value).trim()
    val dcDimmingDisableValue: String = res.getString(R.string.config_dc_dimming_disable_value).trim()
    val dcDimmingRestoreOnBoot: Boolean = res.getBoolean(R.bool.config_dc_dimming_restore_on_boot)
    val dcDimmingSupported: Boolean =
        res.getBoolean(R.bool.config_dc_dimming_supported) && dcDimmingNode.isNotEmpty()

    val thermalSconfigNode: String = res.getString(R.string.config_thermal_sconfig_node).trim()
    val thermalProfiles: List<ThermalProfileSpec> = parseThermalProfiles(
        res.getStringArray(R.array.config_thermal_profiles)
    )
    val thermalSupported: Boolean =
        res.getBoolean(R.bool.config_thermal_supported) &&
            thermalSconfigNode.isNotEmpty() &&
            thermalProfiles.isNotEmpty()

    val chargingLimiterNode: String = res.getString(R.string.config_charging_limiter_node).trim()
    val chargingLimiterPauseValue: String =
        res.getString(R.string.config_charging_limiter_pause_value).trim()
    val chargingLimiterResumeValue: String =
        res.getString(R.string.config_charging_limiter_resume_value).trim()
    val chargingLimiterSupported: Boolean =
        res.getBoolean(R.bool.config_charging_limiter_supported) && chargingLimiterNode.isNotEmpty()

    private fun parseThermalProfiles(raw: Array<String>): List<ThermalProfileSpec> {
        val seen = HashSet<String>()
        return raw.mapNotNull { entry ->
            val parts = entry.split(":", limit = 2)
            if (parts.size != 2) {
                Log.w(TAG, "Ignoring malformed thermal profile entry: $entry")
                return@mapNotNull null
            }
            val token = parts[0].trim()
            val sconfig = parts[1].trim()
            if (token.isEmpty() || sconfig.isEmpty() || !seen.add(token)) {
                return@mapNotNull null
            }
            ThermalProfileSpec(token = token, sconfigValue = sconfig)
        }
    }

    companion object {
        private const val TAG = "PartsConfig"

        @Volatile
        private var instance: PartsConfig? = null

        fun get(context: Context): PartsConfig =
            instance ?: synchronized(this) {
                instance ?: PartsConfig(context).also { instance = it }
            }
    }
}
