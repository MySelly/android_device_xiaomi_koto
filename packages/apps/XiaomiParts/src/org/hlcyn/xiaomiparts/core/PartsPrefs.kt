/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.core

import android.content.Context
import android.content.SharedPreferences

object PartsPrefs {
    private const val PREFS_NAME = "xiaomi_parts"

    @Volatile
    private var prefs: SharedPreferences? = null

    fun get(context: Context): SharedPreferences =
        prefs ?: synchronized(this) {
            prefs ?: context.applicationContext
                .createDeviceProtectedStorageContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .also { prefs = it }
        }
}
