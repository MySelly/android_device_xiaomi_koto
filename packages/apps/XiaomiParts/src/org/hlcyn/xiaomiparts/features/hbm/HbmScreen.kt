/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.hbm

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrightnessHigh
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Tune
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
import com.android.settingslib.spa.widget.preference.IntroPreference
import com.android.settingslib.spa.widget.preference.MainSwitchPreference
import com.android.settingslib.spa.widget.preference.Preference
import com.android.settingslib.spa.widget.preference.PreferenceModel
import com.android.settingslib.spa.widget.preference.SwitchPreference
import com.android.settingslib.spa.widget.preference.SwitchPreferenceModel
import com.android.settingslib.spa.widget.scaffold.SettingsScaffold
import com.android.settingslib.spa.widget.ui.Category
import com.android.settingslib.spa.widget.ui.SettingsIcon
import org.hlcyn.xiaomiparts.R
import org.hlcyn.xiaomiparts.core.PartsMonitorService
import org.hlcyn.xiaomiparts.core.QsTileUtils
import org.hlcyn.xiaomiparts.ui.RangeSliderPreference

@Composable
fun HbmScreen() {
    val context = LocalContext.current
    val controller = remember(context) { HbmController.get(context) }
    val autoHbmEnabled by controller.autoHbmEnabled.collectAsStateWithLifecycle()
    val forceHbmEnabled by controller.forceHbmEnabled.collectAsStateWithLifecycle()
    val thresholdLux by controller.thresholdLux.collectAsStateWithLifecycle()
    val disableOnScreenOff by controller.disableOnScreenOff.collectAsStateWithLifecycle()
    val ambientLux by controller.ambientLux.collectAsStateWithLifecycle()
    var isTileAdded by remember { mutableStateOf(QsTileUtils.isTileAdded(context, HbmTileService::class.java)) }

    val mainChecked = if (controller.autoHbmSupported) autoHbmEnabled else forceHbmEnabled

    SettingsScaffold(title = stringResource(R.string.hbm_title)) { innerPadding: PaddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            IntroPreference(
                title = stringResource(R.string.hbm_title),
                descriptions = listOf(stringResource(R.string.hbm_description)),
                imageVector = Icons.Outlined.BrightnessHigh,
            )

            MainSwitchPreference(
                model = remember(mainChecked, controller.autoHbmSupported) {
                    object : SwitchPreferenceModel {
                        override val title = context.getString(R.string.hbm_enable_title)
                        override val checked = { mainChecked }
                        override val changeable = { controller.isAvailable }
                        override val onCheckedChange = { checked: Boolean ->
                            if (controller.autoHbmSupported) {
                                controller.setAutoHbmEnabled(checked)
                            } else {
                                controller.setForceHbmEnabled(checked)
                            }
                            if (checked) {
                                context.startService(Intent(context, PartsMonitorService::class.java))
                            }
                        }
                    }
                }
            )

            Category {
                if (controller.autoHbmSupported) {
                    val luxNow = ambientLux?.toInt()
                    val disableLux = controller.disableLux
                    val sliderSummary = if (autoHbmEnabled && luxNow != null) {
                        stringResource(
                            R.string.hbm_trigger_lux_summary_with_ambient,
                            luxNow,
                            disableLux,
                        )
                    } else {
                        stringResource(R.string.hbm_trigger_lux_summary, disableLux)
                    }
                    RangeSliderPreference(
                        title = stringResource(R.string.hbm_trigger_lux_title, thresholdLux),
                        value = (thresholdLux / 1000).coerceIn(5, 40),
                        valueRange = 5..40,
                        enabled = autoHbmEnabled && controller.isAvailable,
                        icon = { SettingsIcon(imageVector = Icons.Outlined.LightMode) },
                        summary = sliderSummary,
                        showTicks = false,
                        formatValue = { "${it * 1000} lux" },
                        onValueChanged = { kLux -> controller.setThresholdLux(kLux * 1000) },
                    )
                }

                SwitchPreference(
                    model = remember(forceHbmEnabled) {
                        object : SwitchPreferenceModel {
                            override val title = context.getString(R.string.hbm_force_enable_title)
                            override val summary = { context.getString(R.string.hbm_force_enable_summary) }
                            override val checked = { forceHbmEnabled }
                            override val changeable = { controller.isAvailable }
                            override val onCheckedChange = { checked: Boolean ->
                                controller.setForceHbmEnabled(checked)
                                if (checked) {
                                    context.startService(
                                        Intent(context, PartsMonitorService::class.java)
                                    )
                                }
                            }
                        }
                    }
                )

                SwitchPreference(
                    model = remember(disableOnScreenOff) {
                        object : SwitchPreferenceModel {
                            override val title = context.getString(R.string.hbm_auto_off_title)
                            override val summary = { context.getString(R.string.hbm_auto_off_summary) }
                            override val checked = { disableOnScreenOff }
                            override val onCheckedChange = { checked: Boolean ->
                                controller.setDisableOnScreenOff(checked)
                            }
                        }
                    }
                )

                Preference(
                    model = remember(isTileAdded) {
                        object : PreferenceModel {
                            override val title = context.getString(R.string.qs_add_tile)
                            override val summary = {
                                if (isTileAdded) context.getString(R.string.qs_tile_added)
                                else context.getString(R.string.qs_add_tile_summary)
                            }
                            override val icon = @Composable {
                                SettingsIcon(imageVector = Icons.Outlined.Tune)
                            }
                            override val enabled = { !isTileAdded }
                            override val onClick = {
                                QsTileUtils.requestAddTile(
                                    context = context,
                                    serviceClass = HbmTileService::class.java,
                                    titleRes = R.string.hbm_tile_title,
                                    iconRes = R.drawable.ic_hbm,
                                ) { added ->
                                    if (added) isTileAdded = true
                                }
                            }
                        }
                    }
                )
            }
        }
    }
}
