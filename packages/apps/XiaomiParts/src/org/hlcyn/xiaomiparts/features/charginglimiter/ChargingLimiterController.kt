/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.charginglimiter

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.service.quicksettings.TileService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.hlcyn.xiaomiparts.R
import org.hlcyn.xiaomiparts.core.PartsConfig
import org.hlcyn.xiaomiparts.core.PartsPrefs
import org.hlcyn.xiaomiparts.core.SysfsIo
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

enum class ChargingLimiterMode(val id: Int) {
    ADAPTIVE(0),
    ALARM(1),
    CUSTOM(2),
    LIMIT(3);

    companion object {
        fun fromId(id: Int): ChargingLimiterMode = entries.firstOrNull { it.id == id } ?: ADAPTIVE
    }
}

data class ChargingLimiterState(
    val enabled: Boolean,
    val mode: ChargingLimiterMode,
    val limitPercent: Int,
    val startMinute: Int,
    val endMinute: Int,
    val isPaused: Boolean,
    val isPlugged: Boolean,
    val batteryLevel: Int,
    val adaptiveDays: Int,
    val learnedWindow: LearnedWindow?,
    val nextAlarmMillis: Long?,
) {
    fun formatStatusSummary(context: Context): String = when {
        !enabled -> context.getString(R.string.charging_limiter_summary_off)
        isPaused -> context.getString(R.string.charging_limiter_summary_paused, batteryLevel)
        mode == ChargingLimiterMode.ADAPTIVE ->
            context.getString(R.string.charging_limiter_mode_adaptive)
        mode == ChargingLimiterMode.ALARM ->
            context.getString(R.string.charging_limiter_mode_alarm)
        mode == ChargingLimiterMode.CUSTOM ->
            context.getString(R.string.charging_limiter_mode_custom)
        else -> context.getString(R.string.charging_limiter_summary_limit, limitPercent)
    }
}

class ChargingLimiterController private constructor(private val appContext: Context) {

    val config = PartsConfig.get(appContext)
    private val prefs = PartsPrefs.get(appContext)
    private val estimator = UsageWindowEstimator(prefs)
    private val alarmManager = appContext.getSystemService(AlarmManager::class.java)

    private val _state = MutableStateFlow(readInitialState())
    val state: StateFlow<ChargingLimiterState> = _state.asStateFlow()

    val isAvailable: Boolean
        get() = config.chargingLimiterSupported && SysfsIo.exists(config.chargingLimiterNode)

    private fun readInitialState(): ChargingLimiterState = ChargingLimiterState(
        enabled = prefs.getBoolean(KEY_ENABLED, false),
        mode = ChargingLimiterMode.fromId(prefs.getInt(KEY_MODE, ChargingLimiterMode.ADAPTIVE.id)),
        limitPercent = prefs.getInt(KEY_LIMIT, DEFAULT_LIMIT).coerceIn(MIN_LIMIT, MAX_LIMIT),
        startMinute = prefs.getInt(KEY_START_MIN, DEFAULT_START_MIN).coerceIn(0, MINUTES_PER_DAY - 1),
        endMinute = prefs.getInt(KEY_END_MIN, DEFAULT_END_MIN).coerceIn(0, MINUTES_PER_DAY - 1),
        isPaused = false,
        isPlugged = false,
        batteryLevel = 0,
        adaptiveDays = estimator.recordedDayCount(),
        learnedWindow = estimator.estimateWindow(),
        nextAlarmMillis = readNextAlarmMillis(System.currentTimeMillis()),
    )

    fun setEnabled(enable: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enable).apply()
        evaluate(forceWrite = !enable)
    }

    fun toggle() {
        setEnabled(!_state.value.enabled)
    }

    fun setMode(mode: ChargingLimiterMode) {
        prefs.edit().putInt(KEY_MODE, mode.id).apply()
        evaluate(forceWrite = true)
    }

    fun setLimitPercent(percent: Int) {
        val clamped = percent.coerceIn(MIN_LIMIT, MAX_LIMIT)
        prefs.edit().putInt(KEY_LIMIT, clamped).apply()
        evaluate(forceWrite = true)
    }

    fun setSchedule(startMinute: Int, endMinute: Int) {
        prefs.edit()
            .putInt(KEY_START_MIN, startMinute.coerceIn(0, MINUTES_PER_DAY - 1))
            .putInt(KEY_END_MIN, endMinute.coerceIn(0, MINUTES_PER_DAY - 1))
            .apply()
        evaluate(forceWrite = true)
    }

    fun recordInteractiveEvent(nowMs: Long = System.currentTimeMillis()) {
        estimator.recordInteractiveEvent(nowMs)
        estimator.bootstrapFromUsageStatsIfNeeded(appContext, nowMs)
        evaluate()
    }

    fun onBoot() {
        writeHardwarePause(false)
        estimator.bootstrapFromUsageStatsIfNeeded(appContext)
        evaluate(forceWrite = true)
    }

    fun onBatteryOrPowerChanged(intent: Intent? = null, forceWrite: Boolean = false) {
        estimator.bootstrapFromUsageStatsIfNeeded(appContext)
        evaluate(batteryIntent = intent, forceWrite = forceWrite)
    }

    @Synchronized
    fun resetOnShutdown() {
        cancelWakeupAlarm()
        writeHardwarePause(false)
        _state.value = _state.value.copy(isPaused = false)
        requestTileUpdate()
    }

    @Synchronized
    fun evaluate(
        nowMs: Long = System.currentTimeMillis(),
        batteryIntent: Intent? = null,
        forceWrite: Boolean = false,
    ) {
        val enabled = prefs.getBoolean(KEY_ENABLED, false)
        val mode = ChargingLimiterMode.fromId(prefs.getInt(KEY_MODE, ChargingLimiterMode.ADAPTIVE.id))
        val limitPercent = prefs.getInt(KEY_LIMIT, DEFAULT_LIMIT).coerceIn(MIN_LIMIT, MAX_LIMIT)
        val startMinute = prefs.getInt(KEY_START_MIN, DEFAULT_START_MIN).coerceIn(0, MINUTES_PER_DAY - 1)
        val endMinute = prefs.getInt(KEY_END_MIN, DEFAULT_END_MIN).coerceIn(0, MINUTES_PER_DAY - 1)

        val (isPlugged, batteryLevel) = readBatterySnapshot(batteryIntent)
        val nextAlarm = readNextAlarmMillis(nowMs)
        val learned = estimator.estimateWindow(nowMs)
        val days = estimator.recordedDayCount()

        val prevPaused = _state.value.isPaused
        var nextWakeupMs: Long? = null

        val shouldPause = if (!config.chargingLimiterSupported || !enabled || !isPlugged) {
            false
        } else {
            when (mode) {
                ChargingLimiterMode.LIMIT -> evaluateLimitMode(batteryLevel, limitPercent, prevPaused)
                ChargingLimiterMode.CUSTOM -> {
                    val (paused, wake) = evaluateWindowMode(
                        nowMs = nowMs,
                        soc = batteryLevel,
                        prevPaused = prevPaused,
                        startMinute = startMinute,
                        endMinute = endMinute,
                        clampEndMillis = null,
                    )
                    nextWakeupMs = wake
                    paused
                }
                ChargingLimiterMode.ALARM -> {
                    val (paused, wake) = evaluateAlarmDeadline(nowMs, batteryLevel, prevPaused, nextAlarm)
                    nextWakeupMs = wake
                    paused
                }
                ChargingLimiterMode.ADAPTIVE -> {
                    if (learned != null) {
                        val (paused, wake) = evaluateWindowMode(
                            nowMs = nowMs,
                            soc = batteryLevel,
                            prevPaused = prevPaused,
                            startMinute = learned.startMinuteOfDay,
                            endMinute = learned.endMinuteOfDay,
                            clampEndMillis = nextAlarm,
                        )
                        nextWakeupMs = wake
                        paused
                    } else if (nextAlarm != null) {
                        val (paused, wake) = evaluateAlarmDeadline(nowMs, batteryLevel, prevPaused, nextAlarm)
                        nextWakeupMs = wake
                        paused
                    } else {
                        val (paused, wake) = evaluateWindowMode(
                            nowMs = nowMs,
                            soc = batteryLevel,
                            prevPaused = prevPaused,
                            startMinute = DEFAULT_START_MIN,
                            endMinute = DEFAULT_END_MIN,
                            clampEndMillis = null,
                        )
                        nextWakeupMs = wake
                        paused
                    }
                }
            }
        }

        val effectivePaused = if (shouldPause != prevPaused || forceWrite) {
            if (shouldPause) writeHardwarePause(true) else {
                writeHardwarePause(false)
                false
            }
        } else {
            prevPaused
        }

        if (nextWakeupMs != null && nextWakeupMs > nowMs) {
            scheduleWakeupAlarm(nextWakeupMs)
        } else {
            cancelWakeupAlarm()
        }

        _state.value = ChargingLimiterState(
            enabled = enabled,
            mode = mode,
            limitPercent = limitPercent,
            startMinute = startMinute,
            endMinute = endMinute,
            isPaused = effectivePaused,
            isPlugged = isPlugged,
            batteryLevel = batteryLevel,
            adaptiveDays = days,
            learnedWindow = learned,
            nextAlarmMillis = nextAlarm,
        )
        requestTileUpdate()
    }

    private fun evaluateLimitMode(soc: Int, limitPercent: Int, prevPaused: Boolean): Boolean {
        if (limitPercent >= 100) return false
        val resumeSoc = (limitPercent - HYSTERESIS_PERCENT).coerceAtLeast(0)
        return when {
            soc >= limitPercent -> true
            soc <= resumeSoc -> false
            else -> prevPaused
        }
    }

    private fun evaluateAlarmDeadline(
        nowMs: Long,
        soc: Int,
        prevPaused: Boolean,
        alarmMs: Long?,
    ): Pair<Boolean, Long?> {
        if (alarmMs == null || alarmMs <= nowMs || alarmMs - nowMs > ALARM_LOOKAHEAD_MS) {
            return false to null
        }
        val finishAt = alarmMs - computeFinishLeadMs(soc)
        return if (nowMs < finishAt) {
            val paused = evaluateLimitMode(soc, SCHEDULE_HOLD_PERCENT, prevPaused)
            paused to finishAt
        } else {
            false to null
        }
    }

    private fun evaluateWindowMode(
        nowMs: Long,
        soc: Int,
        prevPaused: Boolean,
        startMinute: Int,
        endMinute: Int,
        clampEndMillis: Long?,
    ): Pair<Boolean, Long?> {
        val (winStart, rawWinEnd) = resolveScheduleBounds(startMinute, endMinute, nowMs)
        val winEnd = if (clampEndMillis != null && clampEndMillis in (winStart + 1) until rawWinEnd) {
            clampEndMillis
        } else {
            rawWinEnd
        }
        val finishAt = (winEnd - computeFinishLeadMs(soc)).coerceAtLeast(winStart)
        return when {
            nowMs < winStart -> false to winStart
            nowMs < finishAt -> evaluateLimitMode(soc, SCHEDULE_HOLD_PERCENT, prevPaused) to finishAt
            nowMs < winEnd -> false to winEnd
            else -> false to null
        }
    }

    private fun resolveScheduleBounds(startMinute: Int, endMinute: Int, nowMs: Long): Pair<Long, Long> {
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val startTime = LocalTime.of(startMinute / 60, startMinute % 60)
        val endTime = LocalTime.of(endMinute / 60, endMinute % 60)
        val wrapsMidnight = endMinute <= startMinute

        fun windowFor(startDate: LocalDate): Pair<Long, Long> {
            val endDate = if (wrapsMidnight) startDate.plusDays(1) else startDate
            val s = startDate.atTime(startTime).atZone(zone).toInstant().toEpochMilli()
            val e = endDate.atTime(endTime).atZone(zone).toInstant().toEpochMilli()
            return s to e
        }

        val yesterday = windowFor(today.minusDays(1))
        if (nowMs in yesterday.first..yesterday.second) return yesterday

        val current = windowFor(today)
        if (nowMs <= current.second) return current

        return windowFor(today.plusDays(1))
    }

    private fun computeFinishLeadMs(soc: Int): Long {
        val minutesNeeded = (100 - soc).coerceAtLeast(1) + 15L
        return (minutesNeeded * 60_000L).coerceIn(MIN_FINISH_LEAD_MS, MAX_FINISH_LEAD_MS)
    }

    private fun readBatterySnapshot(intentOverride: Intent?): Pair<Boolean, Int> {
        val intent = if (intentOverride?.action == Intent.ACTION_BATTERY_CHANGED) {
            intentOverride
        } else {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }
        if (intent == null) return false to 0
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else 0
        return plugged to pct
    }

    private fun readNextAlarmMillis(nowMs: Long): Long? {
        val trigger = alarmManager?.nextAlarmClock?.triggerTime ?: return null
        return if (trigger > nowMs && trigger - nowMs <= ALARM_LOOKAHEAD_MS) trigger else null
    }

    private fun writeHardwarePause(pause: Boolean): Boolean {
        if (!config.chargingLimiterSupported || !SysfsIo.exists(config.chargingLimiterNode)) {
            return false
        }
        val value = if (pause) {
            config.chargingLimiterPauseValue
        } else {
            config.chargingLimiterResumeValue
        }
        return SysfsIo.writeLine(config.chargingLimiterNode, value)
    }

    private fun scheduleWakeupAlarm(triggerAtMs: Long) {
        val am = alarmManager ?: return
        val pending = createWakeupPendingIntent()
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pending)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pending)
        }
    }

    private fun cancelWakeupAlarm() {
        alarmManager?.cancel(createWakeupPendingIntent())
    }

    private fun createWakeupPendingIntent(): PendingIntent {
        val intent = Intent(ACTION_EVALUATE).setPackage(appContext.packageName)
        return PendingIntent.getBroadcast(
            appContext,
            WAKEUP_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun requestTileUpdate() {
        runCatching {
            TileService.requestListeningState(
                appContext,
                ComponentName(appContext, ChargingLimiterTileService::class.java),
            )
        }
    }

    companion object {
        const val ACTION_EVALUATE = "org.hlcyn.xiaomiparts.action.EVALUATE_CHARGING_LIMITER"
        const val MIN_LIMIT = 70
        const val MAX_LIMIT = 100
        private const val DEFAULT_LIMIT = 80
        private const val SCHEDULE_HOLD_PERCENT = 80
        private const val HYSTERESIS_PERCENT = 10
        private const val MINUTES_PER_DAY = 24 * 60
        private const val DEFAULT_START_MIN = 22 * 60
        private const val DEFAULT_END_MIN = 6 * 60
        private const val ALARM_LOOKAHEAD_MS = 14 * 3_600_000L
        private const val MIN_FINISH_LEAD_MS = 20 * 60_000L
        private const val MAX_FINISH_LEAD_MS = 120 * 60_000L
        private const val WAKEUP_REQUEST_CODE = 4201

        private const val KEY_ENABLED = "charging_limiter_enabled"
        private const val KEY_MODE = "charging_limiter_mode"
        private const val KEY_LIMIT = "charging_limiter_limit"
        private const val KEY_START_MIN = "charging_limiter_start_min"
        private const val KEY_END_MIN = "charging_limiter_end_min"

        @Volatile
        private var instance: ChargingLimiterController? = null

        fun get(context: Context): ChargingLimiterController =
            instance ?: synchronized(this) {
                instance ?: ChargingLimiterController(context.applicationContext).also {
                    instance = it
                }
            }
    }
}
