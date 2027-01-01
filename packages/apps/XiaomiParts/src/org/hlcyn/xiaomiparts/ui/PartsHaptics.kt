/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.ui

import android.content.Context
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import java.util.concurrent.atomic.AtomicLong

object PartsHaptics {

    private const val MIN_INTERVAL_MS = 40L
    private const val DETENT_AMPLITUDE = 0.3f

    private val lastTickMs = AtomicLong(0L)
    private val touchAttributes = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)

    fun performSliderTick(context: Context) {
        val now = SystemClock.elapsedRealtime()
        val prev = lastTickMs.get()
        if (now - prev < MIN_INTERVAL_MS || !lastTickMs.compareAndSet(prev, now)) {
            return
        }

        runCatching {
            val hapticsEnabled = Settings.System.getInt(
                context.contentResolver,
                Settings.System.HAPTIC_FEEDBACK_ENABLED,
                1,
            ) != 0
            if (!hapticsEnabled) return

            val vibrator = context.getSystemService(Vibrator::class.java) ?: return
            if (!vibrator.hasVibrator()) return

            val effect = if (vibrator.areAllPrimitivesSupported(
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                )
            ) {
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, DETENT_AMPLITUDE)
                    .compose()
            } else {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
            }
            vibrator.vibrate(effect, touchAttributes)
        }
    }
}
