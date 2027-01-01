/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.thermal

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.hlcyn.xiaomiparts.R
import org.hlcyn.xiaomiparts.ui.AppListMenuAction
import org.hlcyn.xiaomiparts.ui.HalcyonAppList
import org.hlcyn.xiaomiparts.ui.HalcyonChoiceItem
import org.hlcyn.xiaomiparts.ui.HalcyonSingleChoiceDialog

private data class ThermalEditTarget(
    val title: String,
    val packages: Set<String>,
    val currentToken: String?,
    val isAutoAssigned: Boolean,
)

@Composable
fun ThermalScreen() {
    val context = LocalContext.current
    val controller = remember(context) { ThermalController.get(context) }
    val overrides by controller.overrides.collectAsStateWithLifecycle()

    var editTarget by remember { mutableStateOf<ThermalEditTarget?>(null) }

    editTarget?.let { target ->
        val autoSubtitle = stringResource(R.string.thermal_auto_detected)
        val items = controller.profiles.map { profile ->
            val labelText = stringResource(ThermalController.labelResForToken(profile.token))
            val subtitle = if (target.isAutoAssigned && profile.token == target.currentToken) {
                autoSubtitle
            } else {
                null
            }
            HalcyonChoiceItem(title = labelText, subtitle = subtitle)
        }
        val selectedIndex = controller.profiles
            .indexOfFirst { it.token == target.currentToken }
            .coerceAtLeast(-1)

        HalcyonSingleChoiceDialog(
            title = target.title,
            items = items,
            selectedIndex = selectedIndex,
            icon = Icons.Outlined.Thermostat,
            onSelectIndex = { index ->
                val profile = controller.profiles[index]
                controller.setAppsProfileBulk(target.packages, profile.token)
                editTarget = null
            },
            onDismiss = { editTarget = null },
        )
    }

    val resetLabel = stringResource(R.string.thermal_reset_all)
    val extraMenuActions = remember(overrides.isNotEmpty(), resetLabel) {
        if (overrides.isNotEmpty()) {
            listOf(AppListMenuAction(resetLabel) { controller.resetAllOverrides() })
        } else {
            emptyList()
        }
    }

    HalcyonAppList(
        title = stringResource(R.string.thermal_title),
        configuredPackages = overrides.keys,
        statusPill = { app ->
            val assigned = overrides[app.packageName]
            val effective = controller.getDisplayToken(app.packageName, app.isGame)
            if (assigned != null || effective != ThermalController.TOKEN_DEFAULT) {
                context.getString(ThermalController.labelResForToken(effective))
            } else {
                null
            }
        },
        onAppClick = { app ->
            val assigned = overrides[app.packageName]
            editTarget = ThermalEditTarget(
                title = app.label,
                packages = setOf(app.packageName),
                currentToken = controller.getDisplayToken(app.packageName, app.isGame),
                isAutoAssigned = assigned == null,
            )
        },
        onRemoveMissing = { pkg -> controller.forgetPackage(pkg) },
        onBulkApply = { pkgs ->
            editTarget = ThermalEditTarget(
                title = context.getString(R.string.applist_bulk_dialog_title, pkgs.size),
                packages = pkgs,
                currentToken = null,
                isAutoAssigned = false,
            )
        },
        extraMenuActions = extraMenuActions,
        stateKey = overrides,
    )
}
