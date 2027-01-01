/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.features.gametouch

import android.os.Binder
import android.os.IBinder
import android.os.ServiceManager
import android.util.Log
import vendor.xiaomi.hw.touchfeature.ITouchFeature

data class TouchModeQuery(
    val cur: Int?,
    val def: Int?,
    val min: Int?,
    val max: Int?,
)

object TouchFeatureBackend {

    private const val TAG = "TouchFeatureBackend"
    private const val TOUCH_ID = 0

    @Volatile
    private var service: ITouchFeature? = null

    private val deathRecipient = IBinder.DeathRecipient {
        Log.w(TAG, "ITouchFeature service died")
        service = null
    }

    @Synchronized
    private fun getService(): ITouchFeature? =
        service ?: runCatching {
            val fqName = "${ITouchFeature.DESCRIPTOR}/default"
            val binder = Binder.allowBlocking(ServiceManager.waitForDeclaredService(fqName))
            ITouchFeature.Stub.asInterface(binder).apply {
                asBinder().linkToDeath(deathRecipient, 0)
            }
        }.onSuccess {
            service = it
        }.onFailure { e ->
            Log.e(TAG, "Unable to connect to ITouchFeature: ${e.message}")
        }.getOrNull()

    fun isAvailable(): Boolean = getService() != null

    fun setModeValue(mode: Int, value: Int) {
        val hal = getService() ?: return
        runCatching { hal.setModeValue(TOUCH_ID, mode, value) }
            .onFailure { e -> Log.e(TAG, "setModeValue($mode, $value) failed: ${e.message}") }
    }

    fun queryMode(mode: Int): TouchModeQuery {
        val hal = getService()
        fun attempt(block: (ITouchFeature) -> Int): Int? =
            hal?.let { runCatching { block(it) }.getOrNull() }
        return TouchModeQuery(
            cur = attempt { it.getModeCurValue(TOUCH_ID, mode) },
            def = attempt { it.getModeDefaultValue(TOUCH_ID, mode) },
            min = attempt { it.getModeMinValue(TOUCH_ID, mode) },
            max = attempt { it.getModeMaxValue(TOUCH_ID, mode) },
        )
    }
}
