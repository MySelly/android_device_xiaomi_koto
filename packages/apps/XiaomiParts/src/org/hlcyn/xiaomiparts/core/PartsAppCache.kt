/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.core

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.SystemClock
import java.text.Collator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppEntry(
    val packageName: String,
    val label: String,
    val icon: Drawable,
    val isGame: Boolean,
    val isSystem: Boolean,
    val hasLauncher: Boolean,
    val hiddenByDefault: Boolean,
)

object PartsAppCache {

    private const val MAX_AGE_MS = 60_000L

    private val EXCLUDED_SUFFIXES = arrayOf(
        ".auto_generated",
        ".appsearch",
        ".backup",
        ".carrier",
        ".cellbroadcast",
        ".cts",
        ".federated",
        ".ims",
        ".overlay",
        ".qti",
        ".qualcomm",
        ".resources",
        ".systemui.clocks",
        ".systemui.plugin",
        ".theme",
        ".iconpack",
    )

    private val lock = Any()

    @Volatile
    private var cachedApps: List<AppEntry>? = null

    @Volatile
    private var lastLoadedAtMs: Long = 0L

    fun invalidate() {
        synchronized(lock) {
            cachedApps = null
            lastLoadedAtMs = 0L
        }
    }

    suspend fun loadApps(context: Context, forceRefresh: Boolean = false): List<AppEntry> {
        val now = SystemClock.elapsedRealtime()
        if (!forceRefresh) {
            cachedApps?.let { existing ->
                if (now - lastLoadedAtMs < MAX_AGE_MS) {
                    return existing
                }
            }
        }

        return withContext(Dispatchers.IO) {
            val loaded = queryInstalledApps(context)
            synchronized(lock) {
                cachedApps = loaded
                lastLoadedAtMs = SystemClock.elapsedRealtime()
            }
            loaded
        }
    }

    suspend fun loadInstalledGames(context: Context): List<AppEntry> =
        loadApps(context).filter { it.isGame }

    suspend fun loadForPackages(context: Context, packages: Collection<String>): List<AppEntry> {
        if (packages.isEmpty()) return emptyList()
        val target = packages.toSet()
        return loadApps(context).filter { it.packageName in target }
    }

    fun loadSingle(context: Context, packageName: String): AppEntry? {
        cachedApps?.firstOrNull { it.packageName == packageName }?.let { return it }
        val pm = context.packageManager
        return runCatching {
            val info = pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
            toEntry(pm, info)
        }.getOrNull()
    }

    private fun queryInstalledApps(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }

        val entries = pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
            .asSequence()
            .filter { info ->
                val pkg = info.packageName
                pkg != selfPkg &&
                    !info.isResourceOverlay &&
                    !isExcludedPackage(pkg)
            }
            .map { info -> toEntry(pm, info) }
            .toMutableList()

        entries.sortWith { a, b ->
            val cmp = collator.compare(a.label, b.label)
            if (cmp != 0) cmp else a.packageName.compareTo(b.packageName)
        }
        return entries
    }

    private fun isExcludedPackage(packageName: String): Boolean =
        EXCLUDED_SUFFIXES.any { packageName.endsWith(it) }

    private fun toEntry(pm: PackageManager, info: ApplicationInfo): AppEntry {
        val hasLauncher = pm.getLaunchIntentForPackage(info.packageName) != null
        val isSystem = (info.flags and
            (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
        return AppEntry(
            packageName = info.packageName,
            label = pm.getApplicationLabel(info).toString(),
            icon = pm.getApplicationIcon(info),
            isGame = info.category == ApplicationInfo.CATEGORY_GAME,
            isSystem = isSystem,
            hasLauncher = hasLauncher,
            hiddenByDefault = !hasLauncher,
        )
    }
}
