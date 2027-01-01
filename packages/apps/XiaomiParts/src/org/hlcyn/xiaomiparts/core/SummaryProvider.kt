/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.core

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import org.hlcyn.xiaomiparts.R
import org.hlcyn.xiaomiparts.features.charginglimiter.ChargingLimiterController
import org.hlcyn.xiaomiparts.features.clearspeaker.ClearSpeakerController
import org.hlcyn.xiaomiparts.features.dcdimming.DcDimmingController
import org.hlcyn.xiaomiparts.features.gametouch.GameTouchController
import org.hlcyn.xiaomiparts.features.hbm.HbmController
import org.hlcyn.xiaomiparts.features.refreshrate.RefreshRateController
import org.hlcyn.xiaomiparts.features.saturation.SaturationController
import org.hlcyn.xiaomiparts.features.stylus.StylusController
import org.hlcyn.xiaomiparts.features.thermal.ThermalController

class SummaryProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val bundle = Bundle()
        val ctx = context ?: return bundle
        val summary = when (method) {
            "clear_speaker" -> {
                val state = ClearSpeakerController.get(ctx).state.value
                if (state.isPlaying) {
                    ctx.getString(R.string.clear_speaker_summary_active, state.remainingSeconds)
                } else {
                    ctx.getString(R.string.clear_speaker_summary_idle)
                }
            }
            "saturation" -> {
                val sat = SaturationController.get(ctx)
                val level = sat.saturation.value
                val perApp = sat.perAppEnabled.value
                val excluded = sat.excludedPackages.value.size
                if (perApp && excluded > 0) {
                    ctx.getString(R.string.saturation_summary_per_app, level, excluded)
                } else {
                    ctx.getString(R.string.saturation_summary_percent, level)
                }
            }
            "hbm" -> {
                val hbm = HbmController.get(ctx)
                when {
                    hbm.forceHbmEnabled.value -> ctx.getString(R.string.hbm_summary_forced)
                    hbm.autoHbmEnabled.value && hbm.enabled.value ->
                        ctx.getString(R.string.hbm_summary_auto_active)
                    hbm.autoHbmEnabled.value -> ctx.getString(R.string.hbm_summary_auto)
                    else -> ctx.getString(R.string.hbm_summary_off)
                }
            }
            "thermal" -> {
                val overrides = ThermalController.get(ctx).overrides.value.size
                if (overrides > 0) {
                    ctx.getString(R.string.thermal_summary_custom, overrides)
                } else {
                    ctx.getString(R.string.thermal_summary_auto)
                }
            }
            "game_touch" -> {
                val gt = GameTouchController.get(ctx)
                val count = gt.configuredCount()
                if (gt.manualOverride.value) {
                    ctx.getString(R.string.enabled)
                } else if (count > 0) {
                    ctx.getString(R.string.game_touch_summary_count, count)
                } else {
                    ctx.getString(R.string.game_touch_summary_none)
                }
            }
            "refresh_rate" -> {
                val overrides = RefreshRateController.get(ctx).overrides.value.size
                if (overrides > 0) {
                    ctx.getString(R.string.refresh_rate_summary_custom, overrides)
                } else {
                    ctx.getString(R.string.refresh_rate_summary_default)
                }
            }
            "stylus" -> {
                val stylus = StylusController.get(ctx)
                when {
                    stylus.connected.value -> ctx.getString(R.string.stylus_summary_connected)
                    stylus.forced.value -> ctx.getString(R.string.stylus_summary_forced)
                    stylus.passive.value -> ctx.getString(R.string.stylus_summary_passive)
                    else -> ctx.getString(R.string.stylus_summary_none)
                }
            }
            "dc_dimming" -> {
                if (DcDimmingController.get(ctx).enabled.value) {
                    ctx.getString(R.string.dc_dimming_summary_on)
                } else {
                    ctx.getString(R.string.dc_dimming_summary_off)
                }
            }
            "charging_limiter" ->
                ChargingLimiterController.get(ctx).state.value.formatStatusSummary(ctx)
            else -> null
        }
        if (summary != null) {
            bundle.putString(KEY_SUMMARY, summary)
        }
        return bundle
    }

    companion object {
        private const val KEY_SUMMARY = "com.android.settings.summary"
    }
}
