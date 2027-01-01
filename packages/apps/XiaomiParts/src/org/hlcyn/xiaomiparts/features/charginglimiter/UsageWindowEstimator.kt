/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.charginglimiter

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class LearnedWindow(
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
    val analyzedDays: Int,
)

/**
 * Tracks hourly interactive activity over a 14-day rolling window to detect
 * the user's primary daily idle window once at least 7 days are recorded.
 */
class UsageWindowEstimator(private val prefs: SharedPreferences) {

    @Volatile
    private var bootstrapped = false

    @Synchronized
    fun recordInteractiveEvent(nowMs: Long) {
        val zone = ZoneId.systemDefault()
        val zdt = Instant.ofEpochMilli(nowMs).atZone(zone)
        val dayKey = zdt.toLocalDate().toString()
        val hour = zdt.hour.coerceIn(0, HOURS_PER_DAY - 1)

        val buckets = loadBuckets()
        val counts = buckets.getOrPut(dayKey) { IntArray(HOURS_PER_DAY) }
        counts[hour] = counts[hour] + 1
        pruneOldDays(buckets, zdt.toLocalDate())
        saveBuckets(buckets)
    }

    @Synchronized
    fun bootstrapFromUsageStatsIfNeeded(context: Context, nowMs: Long = System.currentTimeMillis()) {
        if (bootstrapped) return
        val userManager = context.getSystemService(UserManager::class.java)
        if (userManager?.isUserUnlocked != true) return
        bootstrapped = true

        val buckets = loadBuckets()
        if (buckets.size >= MIN_DAYS_FOR_LEARNING) return

        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return
        val zone = ZoneId.systemDefault()
        val startMs = nowMs - MAX_DAYS * DAY_MS
        val added = HashMap<String, IntArray>()

        runCatching {
            val events = usm.queryEvents(startMs, nowMs)
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.SCREEN_INTERACTIVE ||
                    event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
                ) {
                    val zdt = Instant.ofEpochMilli(event.timeStamp).atZone(zone)
                    val dayKey = zdt.toLocalDate().toString()
                    if (!buckets.containsKey(dayKey)) {
                        val counts = added.getOrPut(dayKey) { IntArray(HOURS_PER_DAY) }
                        counts[zdt.hour.coerceIn(0, HOURS_PER_DAY - 1)] += 1
                    }
                }
            }
        }

        if (added.isNotEmpty()) {
            buckets.putAll(added)
            pruneOldDays(buckets, Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate())
            saveBuckets(buckets)
        }
    }

    @Synchronized
    fun recordedDayCount(): Int = loadBuckets().size

    @Synchronized
    fun estimateWindow(nowMs: Long = System.currentTimeMillis()): LearnedWindow? {
        val today = Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).toLocalDate()
        val buckets = loadBuckets()
        pruneOldDays(buckets, today)
        if (buckets.size < MIN_DAYS_FOR_LEARNING) return null

        val avg = DoubleArray(HOURS_PER_DAY)
        val dayCount = buckets.size.toDouble()
        for (counts in buckets.values) {
            for (h in 0 until HOURS_PER_DAY) {
                avg[h] += counts[h] / dayCount
            }
        }

        val peak = avg.maxOrNull() ?: 0.0
        if (peak <= 0.0) return null
        val threshold = peak * IDLE_PEAK_RATIO
        val isIdle = BooleanArray(HOURS_PER_DAY) { h -> avg[h] <= threshold }

        // Scan doubled array so idle blocks wrapping across midnight are contiguous.
        var bestStart = -1
        var bestLen = 0
        var runStart = -1
        var runLen = 0
        for (i in 0 until HOURS_PER_DAY * 2) {
            if (isIdle[i % HOURS_PER_DAY] && runLen < HOURS_PER_DAY) {
                if (runLen == 0) runStart = i
                runLen++
                if (bestStart < 0 || runLen > bestLen) {
                    bestStart = runStart
                    bestLen = runLen
                }
            } else {
                runLen = 0
                runStart = -1
            }
        }

        if (bestLen < MIN_WINDOW_HOURS) return null
        if (bestLen > MAX_WINDOW_HOURS) {
            var minSubStart = bestStart
            var minSubSum = Double.MAX_VALUE
            for (offset in 0..(bestLen - TARGET_LONG_WINDOW_HOURS)) {
                var sum = 0.0
                for (h in 0 until TARGET_LONG_WINDOW_HOURS) {
                    sum += avg[(bestStart + offset + h) % HOURS_PER_DAY]
                }
                if (sum < minSubSum) {
                    minSubSum = sum
                    minSubStart = bestStart + offset
                }
            }
            bestStart = minSubStart
            bestLen = TARGET_LONG_WINDOW_HOURS
        }

        val startHour = bestStart % HOURS_PER_DAY
        val endHour = (bestStart + bestLen) % HOURS_PER_DAY
        return LearnedWindow(
            startMinuteOfDay = startHour * 60,
            endMinuteOfDay = endHour * 60,
            analyzedDays = buckets.size,
        )
    }

    private fun pruneOldDays(buckets: MutableMap<String, IntArray>, today: LocalDate) {
        val cutoff = today.minusDays(MAX_DAYS.toLong() - 1)
        val iter = buckets.keys.iterator()
        while (iter.hasNext()) {
            val day = runCatching { LocalDate.parse(iter.next()) }.getOrNull()
            if (day == null || day.isBefore(cutoff)) {
                iter.remove()
            }
        }
    }

    private fun loadBuckets(): MutableMap<String, IntArray> {
        val raw = prefs.getString(KEY_USAGE_DAYS, "").orEmpty()
        val result = LinkedHashMap<String, IntArray>()
        if (raw.isEmpty()) return result
        for (entry in raw.split(";")) {
            val parts = entry.split(":", limit = 2)
            if (parts.size != 2) continue
            val values = parts[1].split(",")
            if (values.size != HOURS_PER_DAY) continue
            val arr = IntArray(HOURS_PER_DAY) { i -> values[i].toIntOrNull()?.coerceAtLeast(0) ?: 0 }
            result[parts[0]] = arr
        }
        return result
    }

    private fun saveBuckets(buckets: Map<String, IntArray>) {
        val encoded = buckets.entries
            .sortedBy { it.key }
            .joinToString(";") { (day, counts) -> "$day:${counts.joinToString(",")}" }
        prefs.edit().putString(KEY_USAGE_DAYS, encoded).apply()
    }

    companion object {
        const val MIN_DAYS_FOR_LEARNING = 7
        private const val MAX_DAYS = 14
        private const val HOURS_PER_DAY = 24
        private const val DAY_MS = 86_400_000L
        private const val IDLE_PEAK_RATIO = 0.15
        private const val MIN_WINDOW_HOURS = 4
        private const val MAX_WINDOW_HOURS = 10
        private const val TARGET_LONG_WINDOW_HOURS = 8
        private const val KEY_USAGE_DAYS = "charging_limiter_usage_days"
    }
}
