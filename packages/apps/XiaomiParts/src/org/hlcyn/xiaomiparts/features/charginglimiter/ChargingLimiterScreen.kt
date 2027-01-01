/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.charginglimiter

import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.settingslib.spa.widget.preference.IntroPreference
import com.android.settingslib.spa.widget.preference.ListPreferenceModel
import com.android.settingslib.spa.widget.preference.ListPreferenceOption
import com.android.settingslib.spa.widget.preference.MainSwitchPreference
import com.android.settingslib.spa.widget.preference.Preference
import com.android.settingslib.spa.widget.preference.PreferenceModel
import com.android.settingslib.spa.widget.preference.RadioPreferences
import com.android.settingslib.spa.widget.preference.SwitchPreferenceModel
import com.android.settingslib.spa.widget.scaffold.SettingsScaffold
import com.android.settingslib.spa.widget.ui.Category
import com.android.settingslib.spa.widget.ui.Footer
import com.android.settingslib.spa.widget.ui.SettingsIcon
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.hlcyn.xiaomiparts.R
import org.hlcyn.xiaomiparts.core.PartsMonitorService
import org.hlcyn.xiaomiparts.core.QsTileUtils
import org.hlcyn.xiaomiparts.ui.PartsHaptics
import org.hlcyn.xiaomiparts.ui.RangeSliderPreference
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs

private enum class TimeEditTarget {
    START,
    END,
}

@Composable
fun ChargingLimiterScreen() {
    val context = LocalContext.current
    val controller = remember(context) { ChargingLimiterController.get(context) }
    val state by controller.state.collectAsStateWithLifecycle()
    var isTileAdded by remember {
        mutableStateOf(QsTileUtils.isTileAdded(context, ChargingLimiterTileService::class.java))
    }
    var editTarget by remember { mutableStateOf<TimeEditTarget?>(null) }

    val startFormatted = formatMinuteOfDay(context, state.startMinute)
    val endFormatted = formatMinuteOfDay(context, state.endMinute)

    editTarget?.let { target ->
        val initialMinutes = if (target == TimeEditTarget.START) state.startMinute else state.endMinute
        val dialogTitle = stringResource(
            if (target == TimeEditTarget.START) {
                R.string.charging_limiter_timepicker_title_start
            } else {
                R.string.charging_limiter_timepicker_title_end
            }
        )
        ExpressiveTimePickerDialog(
            title = dialogTitle,
            initialMinutes = initialMinutes,
            onDismiss = { editTarget = null },
            onConfirm = { pickedMinutes ->
                if (target == TimeEditTarget.START) {
                    controller.setSchedule(pickedMinutes, state.endMinute)
                } else {
                    controller.setSchedule(state.startMinute, pickedMinutes)
                }
                editTarget = null
            },
        )
    }

    val adaptiveSummary = state.learnedWindow?.let { learned ->
        stringResource(
            R.string.charging_limiter_mode_adaptive_summary_learned,
            formatMinuteOfDay(context, learned.endMinuteOfDay),
            learned.analyzedDays,
        )
    } ?: stringResource(
        R.string.charging_limiter_mode_adaptive_summary_learning,
        state.adaptiveDays.coerceAtMost(UsageWindowEstimator.MIN_DAYS_FOR_LEARNING),
    )

    val alarmSummary = state.nextAlarmMillis?.let { alarmMs ->
        stringResource(
            R.string.charging_limiter_mode_alarm_summary_set,
            formatEpochTime(context, alarmMs),
        )
    } ?: stringResource(R.string.charging_limiter_mode_alarm_summary_none)

    val selectedModeState = remember(state.mode) { mutableIntStateOf(state.mode.id) }

    SettingsScaffold(title = stringResource(R.string.charging_limiter_title)) { innerPadding: PaddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            IntroPreference(
                title = stringResource(R.string.charging_limiter_title),
                descriptions = listOf(stringResource(R.string.charging_limiter_description)),
                imageVector = Icons.Outlined.BatteryChargingFull,
            )

            MainSwitchPreference(
                model = remember(state.enabled, controller.isAvailable) {
                    object : SwitchPreferenceModel {
                        override val title = context.getString(R.string.charging_limiter_enable_title)
                        override val checked = { state.enabled }
                        override val changeable = { controller.isAvailable }
                        override val onCheckedChange = { checked: Boolean ->
                            controller.setEnabled(checked)
                            if (checked) {
                                context.startService(
                                    Intent(context, PartsMonitorService::class.java)
                                )
                            }
                        }
                    }
                }
            )

            RadioPreferences(
                model = object : ListPreferenceModel {
                    override val title = context.getString(R.string.charging_limiter_mode_category)
                    override val options = listOf(
                        ListPreferenceOption(
                            id = ChargingLimiterMode.ADAPTIVE.id,
                            text = context.getString(R.string.charging_limiter_mode_adaptive),
                            summary = adaptiveSummary,
                        ),
                        ListPreferenceOption(
                            id = ChargingLimiterMode.ALARM.id,
                            text = context.getString(R.string.charging_limiter_mode_alarm),
                            summary = alarmSummary,
                        ),
                        ListPreferenceOption(
                            id = ChargingLimiterMode.CUSTOM.id,
                            text = context.getString(R.string.charging_limiter_mode_custom),
                            summary = context.getString(
                                R.string.charging_limiter_mode_custom_summary,
                                startFormatted,
                                endFormatted,
                            ),
                        ),
                        ListPreferenceOption(
                            id = ChargingLimiterMode.LIMIT.id,
                            text = context.getString(R.string.charging_limiter_mode_limit),
                            summary = context.getString(
                                R.string.charging_limiter_mode_limit_summary,
                                state.limitPercent,
                            ),
                        ),
                    )
                    override val selectedId = selectedModeState
                    override val enabled = { state.enabled && controller.isAvailable }
                    override val onIdSelected: (Int) -> Unit = { id ->
                        controller.setMode(ChargingLimiterMode.fromId(id))
                    }
                }
            )

            if (state.mode == ChargingLimiterMode.CUSTOM) {
                Category(title = stringResource(R.string.charging_limiter_schedule_category)) {
                    Preference(
                        model = remember(startFormatted, state.enabled) {
                            object : PreferenceModel {
                                override val title = context.getString(R.string.charging_limiter_start_time)
                                override val summary = { startFormatted }
                                override val icon = @Composable {
                                    SettingsIcon(imageVector = Icons.Outlined.Schedule)
                                }
                                override val enabled = { state.enabled && controller.isAvailable }
                                override val onClick = { editTarget = TimeEditTarget.START }
                            }
                        }
                    )
                    Preference(
                        model = remember(endFormatted, state.enabled) {
                            object : PreferenceModel {
                                override val title = context.getString(R.string.charging_limiter_end_time)
                                override val summary = { endFormatted }
                                override val icon = @Composable {
                                    SettingsIcon(imageVector = Icons.Outlined.Schedule)
                                }
                                override val enabled = { state.enabled && controller.isAvailable }
                                override val onClick = { editTarget = TimeEditTarget.END }
                            }
                        }
                    )
                }
            } else if (state.mode == ChargingLimiterMode.LIMIT) {
                Category(title = stringResource(R.string.charging_limiter_limit_category)) {
                    val resumeTarget = (state.limitPercent - 10).coerceAtLeast(0)
                    RangeSliderPreference(
                        title = stringResource(R.string.charging_limiter_limit_title, state.limitPercent),
                        value = state.limitPercent,
                        valueRange = ChargingLimiterController.MIN_LIMIT..ChargingLimiterController.MAX_LIMIT,
                        enabled = state.enabled && controller.isAvailable,
                        summary = stringResource(R.string.charging_limiter_limit_summary, resumeTarget),
                        showTicks = false,
                        formatValue = { "$it%" },
                        onValueChanged = { controller.setLimitPercent(it) },
                    )
                }
            }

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
                                    serviceClass = ChargingLimiterTileService::class.java,
                                    titleRes = R.string.charging_limiter_tile_title,
                                    iconRes = R.drawable.ic_qs_charging_limiter,
                                ) { added ->
                                    if (added) isTileAdded = true
                                }
                            }
                        }
                    }
                )
            }

            Footer(footerText = stringResource(R.string.charging_limiter_footer))
        }
    }
}

@Composable
private fun ExpressiveTimePickerDialog(
    title: String,
    initialMinutes: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val context = LocalContext.current
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }

    val initHour24 = (initialMinutes / 60).coerceIn(0, 23)
    val initMinute = (initialMinutes % 60).coerceIn(0, 59)

    var selectedHourIdx by remember {
        mutableIntStateOf(if (is24Hour) initHour24 else ((initHour24 % 12).let { if (it == 0) 11 else it - 1 }))
    }
    var selectedMinuteIdx by remember { mutableIntStateOf(initMinute) }
    var selectedAmPmIdx by remember { mutableIntStateOf(if (initHour24 >= 12) 1 else 0) }

    val hourLabels = remember(is24Hour) {
        if (is24Hour) {
            List(24) { String.format(Locale.getDefault(), "%02d", it) }
        } else {
            List(12) { String.format(Locale.getDefault(), "%02d", it + 1) }
        }
    }
    val minuteLabels = remember {
        List(60) { String.format(Locale.getDefault(), "%02d", it) }
    }
    val amPmLabels = remember { listOf("AM", "PM") }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(min = 280.dp, max = 420.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(20.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(144.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WheelColumn(
                            labels = hourLabels,
                            initialIndex = selectedHourIdx,
                            cyclic = true,
                            modifier = Modifier.width(72.dp),
                            onSelectedIndex = { selectedHourIdx = it },
                        )
                        Text(
                            text = ":",
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        WheelColumn(
                            labels = minuteLabels,
                            initialIndex = selectedMinuteIdx,
                            cyclic = true,
                            modifier = Modifier.width(72.dp),
                            onSelectedIndex = { selectedMinuteIdx = it },
                        )
                        if (!is24Hour) {
                            Spacer(modifier = Modifier.width(10.dp))
                            WheelColumn(
                                labels = amPmLabels,
                                initialIndex = selectedAmPmIdx,
                                cyclic = false,
                                modifier = Modifier.width(64.dp),
                                onSelectedIndex = { selectedAmPmIdx = it },
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(android.R.string.cancel))
                    }
                    Button(
                        onClick = {
                            val hour24 = if (is24Hour) {
                                selectedHourIdx
                            } else {
                                val h12 = (selectedHourIdx + 1) % 12
                                if (selectedAmPmIdx == 1) h12 + 12 else h12
                            }
                            onConfirm(hour24 * 60 + selectedMinuteIdx)
                        }
                    ) {
                        Text(stringResource(android.R.string.ok))
                    }
                }
            }
        }
    }
}

@Composable
private fun WheelColumn(
    labels: List<String>,
    initialIndex: Int,
    cyclic: Boolean,
    modifier: Modifier = Modifier,
    onSelectedIndex: (Int) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val size = labels.size
    val repeatCount = if (cyclic) 200 else 1
    val totalCount = size * repeatCount
    val startListIndex = if (cyclic) {
        (repeatCount / 2) * size + initialIndex.coerceIn(0, size - 1)
    } else {
        initialIndex.coerceIn(0, size - 1)
    }

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = startListIndex)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)

    val centerListIndex by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            if (visible.isEmpty()) {
                startListIndex
            } else {
                val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
                visible.minByOrNull { abs((it.offset + it.size / 2) - center) }?.index ?: startListIndex
            }
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { centerListIndex }
            .distinctUntilChanged()
            .drop(1)
            .collect { rawIdx ->
                PartsHaptics.performSliderTick(context)
                onSelectedIndex(rawIdx % size)
            }
    }

    LazyColumn(
        state = listState,
        flingBehavior = flingBehavior,
        contentPadding = PaddingValues(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.height(144.dp),
    ) {
        items(count = totalCount) { rawIdx ->
            val valueIdx = rawIdx % size
            val selected = rawIdx == centerListIndex
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clickable {
                        scope.launch { listState.animateScrollToItem(rawIdx) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = labels[valueIdx],
                    style = if (selected) {
                        MaterialTheme.typography.displaySmall
                    } else {
                        MaterialTheme.typography.titleLarge
                    },
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    },
                )
            }
        }
    }
}

private fun formatMinuteOfDay(context: Context, minuteOfDay: Int): String {
    val clamped = minuteOfDay.coerceIn(0, 24 * 60 - 1)
    val time = LocalTime.of(clamped / 60, clamped % 60)
    val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
    return time.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
}

private fun formatEpochTime(context: Context, epochMs: Long): String {
    val zdt = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
    val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
    val formatter = DateTimeFormatter.ofPattern(pattern, Locale.getDefault())
        ?: DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    return zdt.format(formatter)
}
