/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class PackageRemovedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pkg = intent.data?.schemeSpecificPart ?: return

        val shouldPurge = when (action) {
            Intent.ACTION_PACKAGE_FULLY_REMOVED -> true
            Intent.ACTION_PACKAGE_REMOVED -> !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
            else -> false
        }

        if (shouldPurge) {
            PerAppSignerStore.forgetAll(context.applicationContext, pkg)
        }
        PartsAppCache.invalidate()
    }
}
