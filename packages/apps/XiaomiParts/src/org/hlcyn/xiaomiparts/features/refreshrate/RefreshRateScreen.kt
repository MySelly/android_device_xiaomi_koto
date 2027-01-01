/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.refreshrate

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Speed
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

private data class RateEditTarget(
    val title: String,
    val packages: Set<String>,
    val currentHz: Int?,
)

@Composable
fun RefreshRateScreen() {
    val context = LocalContext.current
    val controller = remember(context) { RefreshRateController.get(context) }
    val overrides by controller.overrides.collectAsStateWithLifecycle()
    val rates = controller.supportedRefreshRates

    var editTarget by remember { mutableStateOf<RateEditTarget?>(null) }

    editTarget?.let { target ->
        val items = remember(rates) {
            listOf(HalcyonChoiceItem(context.getString(R.string.refresh_rate_default))) +
                rates.map { hz ->
                    HalcyonChoiceItem(context.getString(R.string.refresh_rate_hz, hz))
                }
        }
        val selectedIndex = if (target.currentHz == null) {
            0
        } else {
            rates.indexOf(target.currentHz).let { if (it >= 0) it + 1 else 0 }
        }
        HalcyonSingleChoiceDialog(
            title = target.title,
            items = items,
            selectedIndex = selectedIndex,
            icon = Icons.Outlined.Speed,
            onSelectIndex = { index ->
                val chosenHz = if (index == 0) null else rates[index - 1]
                controller.setAppsRefreshRateBulk(target.packages, chosenHz)
                editTarget = null
            },
            onDismiss = { editTarget = null },
        )
    }

    val resetLabel = stringResource(R.string.refresh_rate_reset_all)
    val extraMenuActions = remember(overrides.isNotEmpty(), resetLabel) {
        if (overrides.isNotEmpty()) {
            listOf(AppListMenuAction(resetLabel) { controller.resetAllOverrides() })
        } else {
            emptyList()
        }
    }

    HalcyonAppList(
        title = stringResource(R.string.refresh_rate_title),
        configuredPackages = overrides.keys,
        statusPill = { app ->
            overrides[app.packageName]?.let { hz -> context.getString(R.string.refresh_rate_hz, hz) }
        },
        onAppClick = { app ->
            editTarget = RateEditTarget(
                title = app.label,
                packages = setOf(app.packageName),
                currentHz = overrides[app.packageName],
            )
        },
        onRemoveMissing = { pkg -> controller.forgetPackage(pkg) },
        onBulkApply = { pkgs ->
            editTarget = RateEditTarget(
                title = context.getString(R.string.applist_bulk_dialog_title, pkgs.size),
                packages = pkgs,
                currentHz = null,
            )
        },
        extraMenuActions = extraMenuActions,
        stateKey = overrides,
    )
}
