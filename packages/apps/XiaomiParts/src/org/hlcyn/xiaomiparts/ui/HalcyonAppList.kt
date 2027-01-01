/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.settingslib.spa.framework.compose.LocalNavController
import org.hlcyn.xiaomiparts.R
import org.hlcyn.xiaomiparts.core.AppEntry
import org.hlcyn.xiaomiparts.core.PartsAppCache
import org.hlcyn.xiaomiparts.core.PerAppSignerStore

private object ApplistDimens {
    val marginCompact = 16.dp
    val marginExpanded = 24.dp
    val maxContentWidth = 840.dp
    val sectionTopGap = 16.dp
    val sectionHeaderBottomGap = 8.dp
    val sectionHeaderInset = 8.dp
    val cardGroupGap = 2.dp
    val rowMinHeight = 72.dp
    val rowPaddingH = 16.dp
    val rowPaddingV = 12.dp
    val iconSize = 40.dp
    val pillPaddingH = 12.dp
    val pillPaddingV = 4.dp
    val minTouchTarget = 48.dp
    val outerCornerRadius = 28.dp
    val innerCornerRadius = 4.dp
}

data class AppListMenuAction(
    val label: String,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HalcyonAppList(
    title: String,
    configuredPackages: Set<String>,
    statusPill: (AppEntry) -> String?,
    onAppClick: (AppEntry) -> Unit,
    onRemoveMissing: ((packageName: String) -> Unit)? = null,
    onBulkApply: ((Set<String>) -> Unit)? = null,
    extraMenuActions: List<AppListMenuAction> = emptyList(),
    excludePredicate: (AppEntry) -> Boolean = { false },
    hideSystemByDefault: Boolean = false,
    stateKey: Any? = Unit,
) {
    val context = LocalContext.current
    val navController = LocalNavController.current
    val cleanupEpoch by PerAppSignerStore.cleanupEpoch.collectAsStateWithLifecycle()

    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var showSystemApps by rememberSaveable { mutableStateOf(false) }
    var searchActive by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedPackages by remember { mutableStateOf<Set<String>>(emptySet()) }

    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()

    LaunchedEffect(cleanupEpoch) {
        apps = PartsAppCache.loadApps(context)
        loading = false
    }

    LaunchedEffect(searchActive) {
        if (searchActive) {
            focusRequester.requestFocus()
        }
    }

    BackHandler(enabled = selectionMode || searchActive) {
        if (selectionMode) {
            selectionMode = false
            selectedPackages = emptySet()
        } else {
            searchActive = false
            searchQuery = ""
        }
    }

    val query = searchQuery.trim().lowercase()
    val visibleApps = remember(apps, stateKey) {
        apps.filterNot { excludePredicate(it) }
    }
    val installedPkgSet = remember(apps) { apps.mapTo(HashSet()) { it.packageName } }

    val configuredApps = remember(visibleApps, configuredPackages, stateKey, query) {
        visibleApps.filter { entry ->
            entry.packageName in configuredPackages && matchesQuery(entry, query)
        }
    }

    val missingPackages = remember(configuredPackages, installedPkgSet, query) {
        configuredPackages
            .filter { pkg ->
                pkg !in installedPkgSet &&
                    (query.isEmpty() || pkg.lowercase().contains(query))
            }
            .sorted()
    }

    val otherApps = remember(visibleApps, configuredPackages, stateKey, showSystemApps, hideSystemByDefault, query) {
        visibleApps.filter { entry ->
            entry.packageName !in configuredPackages &&
                (showSystemApps || (!entry.hiddenByDefault && (!hideSystemByDefault || !entry.isSystem))) &&
                matchesQuery(entry, query)
        }
    }

    val allVisiblePkgs = remember(configuredApps, otherApps) {
        buildSet {
            configuredApps.forEach { add(it.packageName) }
            otherApps.forEach { add(it.packageName) }
        }
    }

    // Reveal newly promoted Configured section when the first override moves from Other apps.
    var prevConfiguredCount by remember { mutableIntStateOf(configuredApps.size) }
    LaunchedEffect(configuredApps.size) {
        if (prevConfiguredCount == 0 && configuredApps.isNotEmpty()) {
            listState.animateScrollToItem(0)
        }
        prevConfiguredCount = configuredApps.size
    }

    val horizontalMargin = if (LocalConfiguration.current.screenWidthDp >= 600) {
        ApplistDimens.marginExpanded
    } else {
        ApplistDimens.marginCompact
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                selectionMode = false
                                selectedPackages = emptySet()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.applist_exit_multiselect),
                            )
                        }
                    },
                    title = {
                        Text(
                            text = stringResource(R.string.applist_selected_count, selectedPackages.size),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    actions = {
                        val allSelected = allVisiblePkgs.isNotEmpty() &&
                            selectedPackages.size >= allVisiblePkgs.size
                        TextButton(
                            onClick = {
                                selectedPackages = if (allSelected) emptySet() else allVisiblePkgs
                            },
                            modifier = Modifier.heightIn(min = ApplistDimens.minTouchTarget),
                        ) {
                            Text(
                                stringResource(
                                    if (allSelected) R.string.applist_clear_selection
                                    else R.string.applist_select_all
                                )
                            )
                        }
                    },
                )
            } else {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    navigationIcon = {
                        FilledTonalIconButton(
                            onClick = {
                                if (searchActive) {
                                    searchActive = false
                                    searchQuery = ""
                                } else {
                                    navController.navigateBack()
                                }
                            },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.applist_navigate_up),
                            )
                        }
                    },
                    title = {
                        if (searchActive) {
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.search_apps),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.titleMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(focusRequester),
                                )
                            }
                        } else {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    actions = {
                        if (searchActive) {
                            IconButton(
                                onClick = {
                                    if (searchQuery.isNotEmpty()) {
                                        searchQuery = ""
                                    } else {
                                        searchActive = false
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.applist_clear_search),
                                )
                            }
                        } else {
                            IconButton(onClick = { searchActive = true }) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = stringResource(R.string.search_apps),
                                )
                            }
                        }

                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.Outlined.MoreVert,
                                    contentDescription = stringResource(R.string.applist_more_options),
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.applist_show_system)) },
                                    trailingIcon = if (showSystemApps) {
                                        { Icon(Icons.Outlined.Check, contentDescription = null) }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        showSystemApps = !showSystemApps
                                        menuExpanded = false
                                    },
                                )
                                if (onBulkApply != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.applist_select_multiple)) },
                                        onClick = {
                                            selectionMode = true
                                            selectedPackages = emptySet()
                                            menuExpanded = false
                                        },
                                    )
                                }
                                for (action in extraMenuActions) {
                                    DropdownMenuItem(
                                        text = { Text(action.label) },
                                        onClick = {
                                            menuExpanded = false
                                            action.onClick()
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (selectionMode && onBulkApply != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 3.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .imePadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.applist_selected_count, selectedPackages.size),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            enabled = selectedPackages.isNotEmpty(),
                            modifier = Modifier.heightIn(min = 40.dp),
                            onClick = {
                                val chosen = selectedPackages.toSet()
                                selectionMode = false
                                selectedPackages = emptySet()
                                onBulkApply(chosen)
                            },
                        ) {
                            Text(stringResource(R.string.applist_apply))
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            val containerModifier = Modifier
                .fillMaxSize()
                .widthIn(max = ApplistDimens.maxContentWidth)

            when {
                loading -> {
                    Box(
                        modifier = containerModifier,
                        contentAlignment = Alignment.Center,
                    ) {
                        LoadingIndicator(modifier = Modifier.size(48.dp))
                    }
                }
                configuredApps.isEmpty() && missingPackages.isEmpty() && otherApps.isEmpty() -> {
                    Column(
                        modifier = containerModifier.padding(horizontal = horizontalMargin),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(R.string.no_matching_apps),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (query.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.heightIn(min = ApplistDimens.minTouchTarget),
                            ) {
                                Text(stringResource(R.string.applist_clear_search))
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = containerModifier,
                        contentPadding = PaddingValues(
                            start = horizontalMargin,
                            end = horizontalMargin,
                            bottom = 16.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(ApplistDimens.cardGroupGap),
                    ) {
                        if (configuredApps.isNotEmpty()) {
                            item(key = "header_configured") {
                                SectionHeader(
                                    title = stringResource(R.string.applist_section_configured),
                                    topPadding = ApplistDimens.sectionHeaderBottomGap,
                                )
                            }
                            itemsIndexed(
                                items = configuredApps,
                                key = { _, app -> "cfg_${app.packageName}" },
                            ) { index, app ->
                                val checked = app.packageName in selectedPackages
                                AppListRow(
                                    app = app,
                                    pillText = statusPill(app),
                                    shape = groupedItemShape(index, configuredApps.size),
                                    selectionMode = selectionMode,
                                    checked = checked,
                                    onClick = {
                                        if (selectionMode) {
                                            selectedPackages = togglePackage(selectedPackages, app.packageName)
                                        } else {
                                            onAppClick(app)
                                        }
                                    },
                                )
                            }
                        }

                        if (missingPackages.isNotEmpty() && onRemoveMissing != null) {
                            item(key = "header_missing") {
                                SectionHeader(
                                    title = stringResource(R.string.applist_section_not_installed),
                                    topPadding = if (configuredApps.isNotEmpty()) {
                                        ApplistDimens.sectionTopGap
                                    } else {
                                        ApplistDimens.sectionHeaderBottomGap
                                    },
                                )
                            }
                            itemsIndexed(
                                items = missingPackages,
                                key = { _, pkg -> "missing_$pkg" },
                            ) { index, pkg ->
                                MissingAppRow(
                                    packageName = pkg,
                                    shape = groupedItemShape(index, missingPackages.size),
                                    onRemove = { onRemoveMissing(pkg) },
                                )
                            }
                        }

                        if (otherApps.isNotEmpty()) {
                            item(key = "header_other") {
                                SectionHeader(
                                    title = stringResource(R.string.applist_section_other),
                                    topPadding = if (configuredApps.isNotEmpty() || missingPackages.isNotEmpty()) {
                                        ApplistDimens.sectionTopGap
                                    } else {
                                        ApplistDimens.sectionHeaderBottomGap
                                    },
                                )
                            }
                            itemsIndexed(
                                items = otherApps,
                                key = { _, app -> "other_${app.packageName}" },
                            ) { index, app ->
                                val checked = app.packageName in selectedPackages
                                AppListRow(
                                    app = app,
                                    pillText = statusPill(app),
                                    shape = groupedItemShape(index, otherApps.size),
                                    selectionMode = selectionMode,
                                    checked = checked,
                                    onClick = {
                                        if (selectionMode) {
                                            selectedPackages = togglePackage(selectedPackages, app.packageName)
                                        } else {
                                            onAppClick(app)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    topPadding: androidx.compose.ui.unit.Dp,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(
            start = ApplistDimens.sectionHeaderInset,
            end = ApplistDimens.sectionHeaderInset,
            top = topPadding,
            bottom = ApplistDimens.sectionHeaderBottomGap,
        ),
    )
}

@Composable
private fun AppListRow(
    app: AppEntry,
    pillText: String?,
    shape: Shape,
    selectionMode: Boolean,
    checked: Boolean,
    onClick: () -> Unit,
) {
    val containerColor = if (selectionMode && checked) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceBright
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ApplistDimens.rowMinHeight)
            .clip(shape)
            .background(containerColor)
            .clickable(
                role = if (selectionMode) Role.Checkbox else null,
                onClick = onClick,
            )
            .padding(
                horizontal = ApplistDimens.rowPaddingH,
                vertical = ApplistDimens.rowPaddingV,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconImage(
            drawable = app.icon,
            modifier = Modifier.size(ApplistDimens.iconSize),
        )
        Spacer(modifier = Modifier.width(ApplistDimens.rowPaddingH))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = app.label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = app.packageName,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (pillText != null) {
            Spacer(modifier = Modifier.width(ApplistDimens.rowPaddingH))
            ModePill(text = pillText)
        }
        if (selectionMode) {
            Spacer(modifier = Modifier.width(8.dp))
            Checkbox(
                checked = checked,
                onCheckedChange = null,
            )
        }
    }
}

@Composable
private fun MissingAppRow(
    packageName: String,
    shape: Shape,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ApplistDimens.rowMinHeight)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceBright)
            .padding(
                start = ApplistDimens.rowPaddingH,
                end = 8.dp,
                top = ApplistDimens.rowPaddingV,
                bottom = ApplistDimens.rowPaddingV,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = packageName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.applist_not_installed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(
            onClick = onRemove,
            modifier = Modifier.sizeIn(
                minWidth = ApplistDimens.minTouchTarget,
                minHeight = ApplistDimens.minTouchTarget,
            ),
        ) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = stringResource(R.string.remove),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ModePill(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(
                horizontal = ApplistDimens.pillPaddingH,
                vertical = ApplistDimens.pillPaddingV,
            ),
        )
    }
}

@Composable
private fun groupedItemShape(index: Int, count: Int): Shape = when {
    count <= 1 -> MaterialTheme.shapes.extraLarge
    index == 0 -> RoundedCornerShape(
        topStart = ApplistDimens.outerCornerRadius,
        topEnd = ApplistDimens.outerCornerRadius,
        bottomStart = ApplistDimens.innerCornerRadius,
        bottomEnd = ApplistDimens.innerCornerRadius,
    )
    index == count - 1 -> RoundedCornerShape(
        topStart = ApplistDimens.innerCornerRadius,
        topEnd = ApplistDimens.innerCornerRadius,
        bottomStart = ApplistDimens.outerCornerRadius,
        bottomEnd = ApplistDimens.outerCornerRadius,
    )
    else -> MaterialTheme.shapes.extraSmall
}

private fun matchesQuery(entry: AppEntry, query: String): Boolean {
    if (query.isEmpty()) return true
    return entry.label.lowercase().contains(query) ||
        entry.packageName.lowercase().contains(query)
}

private fun togglePackage(current: Set<String>, pkg: String): Set<String> =
    if (pkg in current) current - pkg else current + pkg
