// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import androidx.lifecycle.Lifecycle

internal object RouteForeground {
    fun isAllowed(context: Context, lifecycle: Lifecycle): Boolean = runCatching {
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            context.getSystemService(PowerManager::class.java)?.isInteractive == true &&
            context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false
    }.getOrDefault(false)
}
