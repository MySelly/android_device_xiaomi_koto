/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.dcdimming

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RemoveRedEye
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
import com.android.settingslib.spa.widget.preference.SwitchPreferenceModel
import com.android.settingslib.spa.widget.scaffold.SettingsScaffold
import com.android.settingslib.spa.widget.ui.Category
import com.android.settingslib.spa.widget.ui.SettingsIcon
import org.hlcyn.xiaomiparts.R
import org.hlcyn.xiaomiparts.core.QsTileUtils

@Composable
fun DcDimmingScreen() {
    val context = LocalContext.current
    val controller = remember(context) { DcDimmingController.get(context) }
    val enabled by controller.enabled.collectAsStateWithLifecycle()
    var isTileAdded by remember {
        mutableStateOf(QsTileUtils.isTileAdded(context, DcDimmingTileService::class.java))
    }

    SettingsScaffold(title = stringResource(R.string.dc_dimming_title)) { innerPadding: PaddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            IntroPreference(
                title = stringResource(R.string.dc_dimming_title),
                descriptions = listOf(stringResource(R.string.dc_dimming_description)),
                imageVector = Icons.Outlined.RemoveRedEye,
            )

            MainSwitchPreference(
                model = remember(enabled) {
                    object : SwitchPreferenceModel {
                        override val title = context.getString(R.string.dc_dimming_enable_title)
                        override val checked = { enabled }
                        override val changeable = { controller.isAvailable }
                        override val onCheckedChange = { checked: Boolean ->
                            controller.setEnabled(checked)
                            Unit
                        }
                    }
                }
            )

            Category {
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
                                    serviceClass = DcDimmingTileService::class.java,
                                    titleRes = R.string.dc_dimming_tile_title,
                                    iconRes = R.drawable.ic_dc_dimming,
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
