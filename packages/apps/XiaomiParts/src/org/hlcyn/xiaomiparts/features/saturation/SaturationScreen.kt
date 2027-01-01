/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.saturation

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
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
import org.hlcyn.xiaomiparts.core.PartsMonitorService
import org.hlcyn.xiaomiparts.core.QsTileUtils
import org.hlcyn.xiaomiparts.ui.HalcyonAppList
import org.hlcyn.xiaomiparts.ui.RangeSliderPreference

@Composable
fun SaturationScreen(
    onOpenExcludedApps: () -> Unit,
) {
    val context = LocalContext.current
    val controller = remember(context) { SaturationController.get(context) }
    val level by controller.saturation.collectAsStateWithLifecycle()
    val perAppEnabled by controller.perAppEnabled.collectAsStateWithLifecycle()
    val excludedPackages by controller.excludedPackages.collectAsStateWithLifecycle()
    var isTileAdded by remember {
        mutableStateOf(QsTileUtils.isTileAdded(context, SaturationTileService::class.java))
    }

    val previews = remember {
        listOf(
            R.drawable.image_preview1,
            R.drawable.image_preview2,
            R.drawable.image_preview3,
        )
    }
    val pagerState = rememberPagerState(pageCount = { previews.size })

    SettingsScaffold(
        title = stringResource(R.string.saturation_title),
        actions = {
            if (level != SaturationController.DEFAULT_SATURATION) {
                IconButton(onClick = { controller.resetToDefault() }) {
                    Icon(
                        imageVector = Icons.Outlined.RestartAlt,
                        contentDescription = stringResource(R.string.saturation_reset_default),
                    )
                }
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(24.dp)),
                ) { page ->
                    Image(
                        painter = painterResource(id = previews[page]),
                        contentDescription = stringResource(R.string.saturation_preview_cd),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(previews.size) { index ->
                        val active = pagerState.currentPage == index
                        Box(
                            modifier = Modifier
                                .size(if (active) 8.dp else 6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant
                                ),
                        )
                    }
                }
            }

            RangeSliderPreference(
                title = stringResource(R.string.saturation_slider_title),
                value = level,
                valueRange = SaturationController.MIN_SATURATION..SaturationController.MAX_SATURATION,
                icon = { SettingsIcon(imageVector = Icons.Outlined.Palette) },
                formatValue = { "$it%" },
                onValueChanged = { controller.setSaturation(it) },
            )
            Footer(footerText = stringResource(R.string.saturation_gpu_note))

            Category(title = stringResource(R.string.saturation_per_app_category)) {
                SwitchPreference(
                    model = remember(perAppEnabled) {
                        object : SwitchPreferenceModel {
                            override val title = context.getString(R.string.saturation_per_app_title)
                            override val summary = { context.getString(R.string.saturation_per_app_summary) }
                            override val checked = { perAppEnabled }
                            override val onCheckedChange = { checked: Boolean ->
                                controller.setPerAppEnabled(checked)
                                if (checked) {
                                    context.startService(Intent(context, PartsMonitorService::class.java))
                                }
                            }
                        }
                    }
                )

                Preference(
                    model = remember(perAppEnabled, excludedPackages.size) {
                        object : PreferenceModel {
                            override val title = context.getString(R.string.saturation_per_app_manage)
                            override val summary = {
                                context.getString(R.string.saturation_per_app_manage_summary, excludedPackages.size)
                            }
                            override val icon = @Composable { SettingsIcon(imageVector = Icons.Outlined.Apps) }
                            override val enabled = { perAppEnabled }
                            override val onClick = onOpenExcludedApps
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
                            override val icon = @Composable { SettingsIcon(imageVector = Icons.Outlined.Tune) }
                            override val enabled = { !isTileAdded }
                            override val onClick = {
                                QsTileUtils.requestAddTile(
                                    context = context,
                                    serviceClass = SaturationTileService::class.java,
                                    titleRes = R.string.saturation_tile_title,
                                    iconRes = R.drawable.ic_saturation,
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

@Composable
fun SaturationPerAppScreen() {
    val context = LocalContext.current
    val controller = remember(context) { SaturationController.get(context) }
    val excludedPackages by controller.excludedPackages.collectAsStateWithLifecycle()

    HalcyonAppList(
        title = stringResource(R.string.saturation_per_app_manage),
        configuredPackages = excludedPackages,
        statusPill = { app ->
            if (app.packageName in excludedPackages) {
                context.getString(R.string.saturation_pill_neutral)
            } else {
                null
            }
        },
        onAppClick = { app ->
            controller.setPackageExcluded(app.packageName, app.packageName !in excludedPackages)
        },
        onRemoveMissing = { pkg -> controller.forgetPackage(pkg) },
        onBulkApply = { pkgs ->
            val anyUnexcluded = pkgs.any { it !in excludedPackages }
            controller.setPackagesExcludedBulk(pkgs, anyUnexcluded)
        },
        stateKey = excludedPackages,
    )
}
