/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.core

import android.util.Log
import java.io.File

object SysfsIo {
    private const val TAG = "SysfsIo"

    fun exists(path: String): Boolean = path.isNotEmpty() && File(path).exists()

    fun readLine(path: String): String? {
        if (path.isEmpty()) return null
        return try {
            File(path).bufferedReader().use { it.readLine()?.trim() }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read $path: ${e.message}")
            null
        }
    }

    fun writeLine(path: String, value: String): Boolean {
        if (path.isEmpty()) return false
        return try {
            File(path).bufferedWriter().use { it.write(value) }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to write '$value' to $path: ${e.message}")
            false
        }
    }
}
