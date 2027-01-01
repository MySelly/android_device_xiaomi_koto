/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.core

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.util.Log
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.hlcyn.xiaomiparts.features.gametouch.GameTouchController
import org.hlcyn.xiaomiparts.features.refreshrate.RefreshRateController
import org.hlcyn.xiaomiparts.features.saturation.SaturationController
import org.hlcyn.xiaomiparts.features.thermal.ThermalController

object PerAppSignerStore {

    private const val TAG = "PerAppSignerStore"
    private const val PREFIX_SIGNERS = "pkg_signers_"

    private val _cleanupEpoch = MutableStateFlow(0L)
    val cleanupEpoch: StateFlow<Long> = _cleanupEpoch.asStateFlow()

    fun recordPackageSigner(context: Context, packageName: String) {
        val current = querySignerDigests(context, packageName)
        if (current.isEmpty()) return
        PartsPrefs.get(context).edit()
            .putStringSet(PREFIX_SIGNERS + packageName, current)
            .apply()
    }

    /**
     * Verifies [packageName] still carries an expected signing certificate before
     * applying privileged per-app overrides. Automatically cleans up stored rules
     * if a spoofed/re-signed package replaces the original app.
     */
    fun verifyPackageSigner(context: Context, packageName: String): Boolean {
        val current = querySignerDigests(context, packageName)
        if (current.isEmpty()) return false

        val prefs = PartsPrefs.get(context)
        val stored = prefs.getStringSet(PREFIX_SIGNERS + packageName, null)
        if (stored.isNullOrEmpty()) {
            prefs.edit().putStringSet(PREFIX_SIGNERS + packageName, current).apply()
            return true
        }

        // Key rotation preserves at least one signer across signingCertificateHistory.
        if (current.any { it in stored }) {
            if (current != stored) {
                prefs.edit().putStringSet(PREFIX_SIGNERS + packageName, current).apply()
            }
            return true
        }

        Log.w(TAG, "Signing certificate mismatch for $packageName; purging per-app overrides")
        forgetAll(context, packageName)
        return false
    }

    fun forgetAll(context: Context, packageName: String) {
        PartsPrefs.get(context).edit()
            .remove(PREFIX_SIGNERS + packageName)
            .apply()

        ThermalController.get(context).forgetPackage(packageName)
        SaturationController.get(context).forgetPackage(packageName)
        RefreshRateController.get(context).forgetPackage(packageName)
        GameTouchController.get(context).forgetPackage(packageName)

        _cleanupEpoch.value = _cleanupEpoch.value + 1
    }

    private fun querySignerDigests(context: Context, packageName: String): Set<String> =
        runCatching {
            val info = context.packageManager.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
            )
            val signingInfo = info.signingInfo ?: return emptySet()
            val signatures: Array<Signature> = if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            } ?: return emptySet()
            signatures.mapTo(HashSet()) { sha256Hex(it.toByteArray()) }
        }.getOrElse { emptySet() }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(HEX_CHARS[(b.toInt() ushr 4) and 0xF])
            sb.append(HEX_CHARS[b.toInt() and 0xF])
        }
        return sb.toString()
    }

    private val HEX_CHARS = "0123456789abcdef".toCharArray()
}
