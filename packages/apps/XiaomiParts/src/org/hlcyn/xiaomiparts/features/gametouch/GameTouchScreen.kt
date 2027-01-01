/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.gametouch

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.settingslib.spa.widget.preference.Preference
import com.android.settingslib.spa.widget.preference.PreferenceModel
import com.android.settingslib.spa.widget.preference.TwoTargetButtonPreference
import com.android.settingslib.spa.widget.scaffold.SettingsScaffold
import com.android.settingslib.spa.widget.ui.Category
import com.android.settingslib.spa.widget.ui.SettingsIcon
import org.hlcyn.xiaomiparts.R
import org.hlcyn.xiaomiparts.core.AppEntry
import org.hlcyn.xiaomiparts.core.PartsAppCache
import org.hlcyn.xiaomiparts.core.QsTileUtils
import org.hlcyn.xiaomiparts.ui.AppIconImage
import org.hlcyn.xiaomiparts.ui.HalcyonAppList

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GameTouchScreen(
    onOpenAppSettings: (packageName: String) -> Unit,
    onOpenAddApp: () -> Unit,
    onOpenTouchTest: () -> Unit,
) {
    val context = LocalContext.current
    val controller = remember(context) { GameTouchController.get(context) }
    val customPackages by controller.customPackages.collectAsStateWithLifecycle()
    val configVersion by controller.configVersion.collectAsStateWithLifecycle()

    var detectedGames by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var customApps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var pendingRemove by remember { mutableStateOf<AppEntry?>(null) }
    var isTileAdded by remember {
        mutableStateOf(QsTileUtils.isTileAdded(context, GameTouchTileService::class.java))
    }

    LaunchedEffect(customPackages) {
        val allGames = PartsAppCache.loadInstalledGames(context)
        detectedGames = allGames.filter { it.packageName !in customPackages }
        customApps = PartsAppCache.loadForPackages(context, customPackages)
        isLoading = false
    }

    pendingRemove?.let { app ->
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text(stringResource(R.string.game_touch_remove_app_title)) },
            text = { Text(stringResource(R.string.game_touch_remove_app_msg, app.label)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        controller.removeCustomPackage(app.packageName)
                        pendingRemove = null
                    }
                ) {
                    Text(stringResource(R.string.remove))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemove = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    SettingsScaffold(title = stringResource(R.string.game_touch_title)) { innerPadding: PaddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Category(title = stringResource(R.string.game_touch_games_category)) {
                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        LoadingIndicator(modifier = Modifier.size(48.dp))
                    }
                } else if (detectedGames.isEmpty()) {
                    Preference(
                        model = remember {
                            object : PreferenceModel {
                                override val title = context.getString(R.string.game_touch_no_games)
                                override val enabled = { false }
                            }
                        }
                    )
                } else {
                    for (app in detectedGames) {
                        val enabledForApp = remember(app.packageName, configVersion) {
                            controller.isEnabled(app.packageName)
                        }
                        Preference(
                            model = remember(app.packageName, enabledForApp) {
                                object : PreferenceModel {
                                    override val title = app.label
                                    override val summary = {
                                        if (enabledForApp) context.getString(R.string.enabled) else ""
                                    }
                                    override val icon = @Composable { AppIconImage(app.icon) }
                                    override val onClick = { onOpenAppSettings(app.packageName) }
                                }
                            }
                        )
                    }
                }
            }

            Category(title = stringResource(R.string.game_touch_custom_category)) {
                for (app in customApps) {
                    val enabledForApp = remember(app.packageName, configVersion) {
                        controller.isEnabled(app.packageName)
                    }
                    TwoTargetButtonPreference(
                        title = app.label,
                        summary = {
                            if (enabledForApp) context.getString(R.string.enabled) else ""
                        },
                        icon = { AppIconImage(app.icon) },
                        onClick = { onOpenAppSettings(app.packageName) },
                        buttonIcon = Icons.Outlined.DeleteOutline,
                        buttonIconDescription = stringResource(R.string.remove),
                        onButtonClick = { pendingRemove = app },
                    )
                }

                Preference(
                    model = remember {
                        object : PreferenceModel {
                            override val title = context.getString(R.string.game_touch_add_app)
                            override val summary = { context.getString(R.string.game_touch_add_app_summary) }
                            override val icon = @Composable { SettingsIcon(imageVector = Icons.Outlined.Add) }
                            override val onClick = onOpenAddApp
                        }
                    }
                )
            }

            Category(title = stringResource(R.string.game_touch_tools_category)) {
                Preference(
                    model = remember {
                        object : PreferenceModel {
                            override val title = context.getString(R.string.game_touch_test_title)
                            override val summary = { context.getString(R.string.game_touch_test_summary) }
                            override val icon = @Composable {
                                SettingsIcon(imageVector = Icons.Outlined.TouchApp)
                            }
                            override val onClick = onOpenTouchTest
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
                                    serviceClass = GameTouchTileService::class.java,
                                    titleRes = R.string.game_touch_tile_title,
                                    iconRes = R.drawable.ic_game_touch,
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
fun GameTouchAddAppScreen(
    onAppPicked: () -> Unit,
) {
    val context = LocalContext.current
    val controller = remember(context) { GameTouchController.get(context) }
    val customPackages by controller.customPackages.collectAsStateWithLifecycle()

    HalcyonAppList(
        title = stringResource(R.string.game_touch_add_app),
        configuredPackages = emptySet(),
        statusPill = { null },
        excludePredicate = { app -> app.isGame || app.packageName in customPackages },
        hideSystemByDefault = true,
        onAppClick = { app ->
            if (!app.isGame && app.packageName !in customPackages) {
                controller.addCustomPackage(app.packageName)
            }
            onAppPicked()
        },
        stateKey = customPackages,
    )
}
