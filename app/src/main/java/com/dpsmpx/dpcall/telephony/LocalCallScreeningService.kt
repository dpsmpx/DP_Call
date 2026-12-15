// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.annotation.SuppressLint
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy
import kotlinx.coroutines.*

/** Only exported by the experimental overlay, protected by BIND_SCREENING_SERVICE.
 * Fail open on errors, role loss and a slow local lookup. Never suppress the system log. */
class LocalCallScreeningService : CallScreeningService() {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onScreenCall(details: Call.Details) {
        if (Build.VERSION.SDK_INT < 29) {
            respondToCall(details, CallResponse.Builder().build())
            return
        }
        if (details.callDirection != Call.Details.DIRECTION_INCOMING) return
        val handle = details.handle
        val raw = handle?.takeIf { it.scheme == "tel" && it.isOpaque && it.fragment == null }
            ?.schemeSpecificPart
        val presented = details.handlePresentation == TelecomManager.PRESENTATION_ALLOWED
        if (!presented || raw == null || LocalScreeningPolicy.number(raw) == null) {
            respondToCall(details, CallResponse.Builder().build())
            return
        }
        // Response and timeout are serialized on the main looper. Slow binder/disk work
        // cannot delay the fail-open response or produce a second response.
        var responded = false
        fun reply(block: Boolean) {
            if (responded) return
            responded = true
            val response = CallResponse.Builder().setDisallowCall(block).setRejectCall(block).build()
            runCatching { respondToCall(details, response) }
        }
        val timeout = Runnable { reply(false) }
        handler.postDelayed(timeout, 1500L)
        scope.launch {
            val block = withContext(Dispatchers.IO) {
                try {
                    val role = ScreeningRole.held(this@LocalCallScreeningService)
                    val rules = if (role) LocalScreeningStore(this@LocalCallScreeningService).read() else null
                    // Classify only an explicit candidate. The system alone knows emergency routing.
                    val datasets = ScreeningDatasetStore(this@LocalCallScreeningService)
                    val matched = com.dpsmpx.dpcall.archive.ScreeningDataset.blocks(rules,
                        if (rules?.enabled == true) datasets.read() else null, role, true, true, raw, false)
                    if (!matched) false else {
                        val emergency = emergency(raw)
                        val latest = LocalScreeningStore(this@LocalCallScreeningService).read()
                        com.dpsmpx.dpcall.archive.ScreeningDataset.blocks(latest,
                            if (latest?.enabled == true) datasets.read() else null,
                            ScreeningRole.held(this@LocalCallScreeningService), true, true, raw, emergency)
                    }
                } catch (_: RuntimeException) { false }
            }
            handler.removeCallbacks(timeout)
            reply(block)
        }
    }

    @SuppressLint("MissingPermission") // Public API; missing permission/unsupported device means unknown.
    private fun emergency(raw: String): Boolean? {
        if (Build.VERSION.SDK_INT < 29) return null
        return runCatching { getSystemService(TelephonyManager::class.java)
            ?.isEmergencyNumber(raw) }.getOrNull()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        super.onDestroy()
    }
}
