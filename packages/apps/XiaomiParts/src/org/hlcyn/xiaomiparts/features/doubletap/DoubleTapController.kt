/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.doubletap

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.hlcyn.xiaomiparts.features.gametouch.TouchFeatureBackend

/**
 * Hands the tap to wake setting of the framework to the touch panel. The framework itself only
 * tells the power HAL, which does not know the panel of this device.
 */
class DoubleTapController(
    private val appContext: Context,
    private val scope: CoroutineScope,
) {

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = apply()
    }

    fun start() {
        appContext.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.DOUBLE_TAP_TO_WAKE),
            false,
            observer,
            UserHandle.USER_ALL,
        )
        apply()
    }

    fun stop() {
        appContext.contentResolver.unregisterContentObserver(observer)
    }

    fun apply() {
        scope.launch {
            val enabled = Settings.Secure.getIntForUser(
                appContext.contentResolver,
                Settings.Secure.DOUBLE_TAP_TO_WAKE,
                0,
                UserHandle.USER_CURRENT,
            ) != 0
            TouchFeatureBackend.setModeValue(TOUCH_DOUBLE_TAP, if (enabled) 1 else 0)
        }
    }

    companion object {
        private const val TOUCH_DOUBLE_TAP = 14
    }
}
