/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.stylus

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import com.android.settingslib.spa.widget.preference.Preference
import com.android.settingslib.spa.widget.preference.PreferenceModel
import com.android.settingslib.spa.widget.preference.SwitchPreference
import com.android.settingslib.spa.widget.preference.SwitchPreferenceModel
import com.android.settingslib.spa.widget.scaffold.SettingsScaffold
import com.android.settingslib.spa.widget.ui.Category
import com.android.settingslib.spa.widget.ui.Footer
import com.android.settingslib.spa.widget.ui.SettingsIcon
import org.hlcyn.xiaomiparts.R
import org.hlcyn.xiaomiparts.core.PartsConfig
import org.hlcyn.xiaomiparts.core.QsTileUtils
import org.hlcyn.xiaomiparts.features.refreshrate.RefreshRateController

@Composable
fun StylusScreen() {
    val context = LocalContext.current
    val config = remember(context) { PartsConfig.get(context) }
    val controller = remember(context) { StylusController.get(context) }

    SettingsScaffold(title = stringResource(R.string.stylus_title)) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            if (config.stylusSupported) {
                PenSettings(controller, config)
            }
            if (config.smartCoverSupported) {
                var coverEnabled by remember { mutableStateOf(controller.isSmartCoverEnabled()) }
                Category(title = stringResource(R.string.smart_cover_category)) {
                    TextSwitch(
                        title = stringResource(R.string.smart_cover_title),
                        summary = stringResource(R.string.smart_cover_summary),
                        checked = coverEnabled,
                    ) {
                        controller.setSmartCoverEnabled(it)
                        coverEnabled = it
                    }
                }
            }
            if (config.stylusSupported) {
                Footer(footerText = stringResource(R.string.stylus_footer))
            }
        }
    }
}

@Composable
private fun PenSettings(controller: StylusController, config: PartsConfig) {
    val context = LocalContext.current
    val connected by controller.connected.collectAsStateWithLifecycle()
    val forced by controller.forced.collectAsStateWithLifecycle()
    val passive by controller.passive.collectAsStateWithLifecycle()
    val limitRefreshRate by controller.limitRefreshRate.collectAsStateWithLifecycle()
    val rateOffered = remember(context) {
        config.perAppRefreshRateSupported &&
            config.stylusRefreshRate in RefreshRateController.get(context).supportedRefreshRates
    }
    var isTileAdded by remember {
        mutableStateOf(QsTileUtils.isTileAdded(context, StylusTileService::class.java))
    }

    Category(title = stringResource(R.string.stylus_category)) {
        TextSwitch(
            title = stringResource(R.string.stylus_force_title),
            summary = stringResource(
                if (connected) R.string.stylus_summary_connected else R.string.stylus_force_summary
            ),
            checked = forced,
            onCheckedChange = controller::setForced,
        )
        TextSwitch(
            title = stringResource(R.string.stylus_passive_title),
            summary = stringResource(R.string.stylus_passive_summary),
            checked = passive,
            onCheckedChange = controller::setPassive,
        )
        if (rateOffered) {
            TextSwitch(
                title = stringResource(R.string.stylus_refresh_rate_title, config.stylusRefreshRate),
                summary = stringResource(R.string.stylus_refresh_rate_summary),
                checked = limitRefreshRate,
                onCheckedChange = controller::setLimitRefreshRate,
            )
        }
        Preference(
            model = remember(isTileAdded) {
                object : PreferenceModel {
                    override val title = context.getString(R.string.qs_add_tile)
                    override val summary = {
                        if (isTileAdded) context.getString(R.string.qs_tile_added)
                        else context.getString(R.string.qs_add_tile_summary)
                    }
                    override val icon = @Composable { SettingsIcon(imageVector = Icons.Outlined.Tune) }
                    override val enabled = { !isTileAdded }
                    override val onClick = {
                        QsTileUtils.requestAddTile(
                            context = context,
                            serviceClass = StylusTileService::class.java,
                            titleRes = R.string.stylus_tile_title,
                            iconRes = R.drawable.ic_stylus,
                        ) { added ->
                            if (added) isTileAdded = true
                        }
                    }
                }
            }
        )
    }
}

@Composable
private fun TextSwitch(
    title: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val titleText = title
    val summaryText = summary
    val isChecked = checked
    val onChange = onCheckedChange
    SwitchPreference(
        model = remember(titleText, summaryText, isChecked) {
            object : SwitchPreferenceModel {
                override val title = titleText
                override val summary = { summaryText }
                override val checked = { isChecked }
                override val onCheckedChange = onChange
            }
        }
    )
}
