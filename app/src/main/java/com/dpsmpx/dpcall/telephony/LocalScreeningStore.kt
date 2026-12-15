// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import com.dpsmpx.dpcall.BuildConfig
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy.Rules
import com.dpsmpx.dpcall.archive.ScreeningStorageCodec
import java.io.File

internal object ScreeningRole {
    fun available(context: Context): Boolean {
        if (!BuildConfig.EXPERIMENTAL_DIALER || Build.VERSION.SDK_INT < 29) return false
        return runCatching { context.getSystemService(RoleManager::class.java)
            ?.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) == true }.getOrDefault(false)
    }
    fun held(context: Context): Boolean {
        if (!BuildConfig.EXPERIMENTAL_DIALER || Build.VERSION.SDK_INT < 29) return false
        return runCatching { context.getSystemService(RoleManager::class.java)
            ?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true }.getOrDefault(false)
    }
    fun request(context: Context): Intent? {
        if (!available(context) || held(context) || Build.VERSION.SDK_INT < 29) return null
        return runCatching { context.getSystemService(RoleManager::class.java)
            ?.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING) }.getOrNull()
    }
}

/** One atomic private snapshot; never overwrite unreadable rules. Calls from IO only. */
internal class LocalScreeningStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("local_call_screening", Context.MODE_PRIVATE)

    private val file=AtomicScreeningFile(File(app.noBackupFilesDir,"screening-rules.v1"),ScreeningStorageCodec.RULES_LIMIT)

    private fun legacy(): Rules? = runCatching {
        val all = prefs.all
        val enabled = if ("enabled" in all) all["enabled"] as Boolean else false
        val rows = if ("rules" in all) {
            val stored = all["rules"] as Set<*>
            if (stored.size > LocalScreeningPolicy.MAX_RULES || stored.any { it !is String }) return null
            stored.mapTo(linkedSetOf()) { it as String }
        } else emptySet()
        LocalScreeningPolicy.decode(enabled, rows)
    }.getOrNull()

    fun read():Rules? = synchronized(writer){
        runCatching{val bytes=file.read();if(bytes==null)legacy() else ScreeningStorageCodec.decodeRules(bytes)}.getOrNull()
    }

    fun update(transform: (Rules) -> Rules): Rules = synchronized(writer) {
        val current = read() ?: throw IllegalStateException("Unreadable rules")
        val next = transform(current)
        // Enabling or editing an active list requires the live role. Disabling is always permitted.
        if (next.enabled && !ScreeningRole.held(app)) throw IllegalStateException("Screening role not held")
        file.write(ScreeningStorageCodec.encodeRules(next))
        next
    }

    companion object { private val writer = Any() }
}
