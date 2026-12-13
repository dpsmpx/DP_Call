// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.BlockedNumberContract
import android.provider.BlockedNumberContract.BlockedNumbers
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import com.dpsmpx.dpcall.archive.SystemBlockPolicy
import com.dpsmpx.dpcall.archive.SystemBlockPolicy.Action
import com.dpsmpx.dpcall.archive.SystemBlockPolicy.Status

/** Public Android provider, independent of screening role. Only explicit user actions.
 * All provider operations run on IO; never bulk copy local rules to system storage. */
internal object SystemBlockedNumbers {
    enum class Result { ADDED, ALREADY_BLOCKED, UNAVAILABLE, UNCONFIRMED }

    fun available(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 29 && ExperimentalDialer.isHeld(context) &&
            runCatching { BlockedNumberContract.canCurrentUserBlockNumbers(context) }.getOrDefault(false)

    fun status(context: Context, raw: String): Status {
        val number = SystemBlockPolicy.number(raw) ?: return Status.UNKNOWN
        if (!available(context)) return Status.UNKNOWN
        return runCatching {
            if (BlockedNumberContract.isBlocked(context, number)) Status.BLOCKED else Status.NOT_BLOCKED
        }.getOrDefault(Status.UNKNOWN)
    }

    @SuppressLint("MissingPermission") // Public emergency API; denial/unknown prevents provider writes.
    private fun emergency(context: Context, number: String): Boolean? {
        if (Build.VERSION.SDK_INT < 29) return null
        return runCatching { context.getSystemService(TelephonyManager::class.java)?.isEmergencyNumber(number) }.getOrNull()
    }

    fun add(context: Context, raw: String, confirmed: String, foreground: () -> Boolean): Result {
        val number = SystemBlockPolicy.number(raw) ?: return Result.UNAVAILABLE
        val before = status(context, number)
        val emergency = emergency(context, number)
        val held = ExperimentalDialer.isHeld(context)
        val supported = available(context)
        return when (SystemBlockPolicy.action(raw, confirmed, held, supported, foreground(), emergency, before)) {
            Action.UNAVAILABLE -> Result.UNAVAILABLE
            Action.ALREADY_BLOCKED -> Result.ALREADY_BLOCKED
            Action.ADD -> {
                // Recheck the live role and foreground immediately before the single insert.
                if (!available(context) || !foreground()) return Result.UNAVAILABLE
                try {
                    val values = ContentValues().apply { put(BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number) }
                    val inserted = context.contentResolver.insert(BlockedNumbers.CONTENT_URI, values)
                    // A missing/ambiguous result is NOT permission to issue another insert.
                    if (inserted != null && status(context, number) == Status.BLOCKED) Result.ADDED
                    else Result.UNCONFIRMED
                } catch (_: RuntimeException) { Result.UNCONFIRMED }
            }
        }
    }

    /** Native management for unblocking: provider normalization can match multiple entries. */
    fun manageIntent(context: Context): Intent? {
        if (!available(context)) return null
        return runCatching { context.getSystemService(TelecomManager::class.java)?.createManageBlockedNumbersIntent() }.getOrNull()
    }
}
