/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.gametouch

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.settingslib.spa.widget.preference.MainSwitchPreference
import com.android.settingslib.spa.widget.preference.SwitchPreference
import com.android.settingslib.spa.widget.preference.SwitchPreferenceModel
import com.android.settingslib.spa.widget.scaffold.SettingsScaffold
import com.android.settingslib.spa.widget.ui.Category
import org.hlcyn.xiaomiparts.R
import org.hlcyn.xiaomiparts.core.PartsAppCache
import org.hlcyn.xiaomiparts.core.PartsMonitorService
import org.hlcyn.xiaomiparts.ui.RangeSliderPreference

@Composable
fun AppTouchSettingsScreen(packageName: String) {
    val context = LocalContext.current
    val controller = remember(context) { GameTouchController.get(context) }
    val version by controller.configVersion.collectAsStateWithLifecycle()

    val appEntry = remember(packageName) { PartsAppCache.loadSingle(context, packageName) }
    val title = appEntry?.label ?: packageName
    val cfg = remember(packageName, version) { controller.getAppConfig(packageName) }

    var showResetDialog by remember { mutableStateOf(false) }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text(stringResource(R.string.game_touch_reset_title)) },
            text = { Text(stringResource(R.string.game_touch_reset_msg, title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        controller.resetAppConfig(packageName)
                        showResetDialog = false
                    }
                ) {
                    Text(stringResource(R.string.reset))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    val superReport = remember { controller.isModeSupported(GameTouchController.TOUCH_SUPER_REPORT) }
    val expertMode = remember { controller.isModeSupported(GameTouchController.TOUCH_EXPERT_MODE) }
    val tuningLabels = remember {
        linkedMapOf(
            GameTouchController.TOUCH_UP_THRESHOLD to R.string.game_touch_up_threshold,
            GameTouchController.TOUCH_TOLERANCE to R.string.game_touch_tolerance,
            GameTouchController.TOUCH_AIM_SENSITIVITY to R.string.game_touch_aim_sensitivity,
            GameTouchController.TOUCH_TAP_STABILITY to R.string.game_touch_tap_stability,
            GameTouchController.TOUCH_EDGE_FILTER to R.string.game_touch_edge_filter,
        ).filterKeys { controller.isModeSupported(it) }
    }

    SettingsScaffold(
        title = title,
        actions = {
            IconButton(onClick = { showResetDialog = true }) {
                Icon(
                    imageVector = Icons.Outlined.RestartAlt,
                    contentDescription = stringResource(R.string.game_touch_reset_title),
                )
            }
        },
    ) { innerPadding: PaddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            MainSwitchPreference(
                model = remember(cfg.enabled) {
                    object : SwitchPreferenceModel {
                        override val title = context.getString(R.string.game_touch_app_enable)
                        override val checked = { cfg.enabled }
                        override val onCheckedChange = { checked: Boolean ->
                            controller.setAppEnabled(packageName, checked)
                            if (checked) {
                                context.startService(Intent(context, PartsMonitorService::class.java))
                            }
                        }
                    }
                }
            )

            if (superReport) {
                SwitchPreference(
                    model = remember(cfg.enabled) {
                        object : SwitchPreferenceModel {
                            override val title = context.getString(R.string.game_touch_super_report)
                            override val summary = { context.getString(R.string.game_touch_super_report_summary) }
                            override val checked = { cfg.enabled }
                            override val changeable = { false }
                            override val onCheckedChange: (Boolean) -> Unit = {}
                        }
                    }
                )
            }

            Category(title = stringResource(R.string.game_touch_tuning_category)) {
                if (expertMode) {
                    SwitchPreference(
                        model = remember(cfg.enabled, cfg.expertMode) {
                            object : SwitchPreferenceModel {
                                override val title = context.getString(R.string.game_touch_expert_mode)
                                override val summary = { context.getString(R.string.game_touch_expert_mode_summary) }
                                override val checked = { cfg.expertMode }
                                override val changeable = { cfg.enabled }
                                override val onCheckedChange = { checked: Boolean ->
                                    controller.setExpertMode(packageName, checked)
                                }
                            }
                        }
                    )

                    val expertRange = GameTouchController.EXPERT_RANGE
                    RangeSliderPreference(
                        title = stringResource(R.string.game_touch_expert_preset),
                        value = cfg.expertPreset,
                        valueRange = expertRange.min..expertRange.max,
                        enabled = cfg.enabled && cfg.expertMode,
                        onValueChanged = { controller.setExpertPreset(packageName, it) },
                    )
                }

                tuningLabels.forEach { (mode, labelRes) ->
                    val range = GameTouchController.TUNING_RANGES.getValue(mode)
                    RangeSliderPreference(
                        title = stringResource(labelRes),
                        value = cfg.tuning[mode] ?: range.def,
                        valueRange = range.min..range.max,
                        enabled = cfg.enabled && !(expertMode && cfg.expertMode),
                        onValueChanged = { controller.setTuningValue(packageName, mode, it) },
                    )
                }
            }
        }
    }
}
