// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import com.dpsmpx.dpcall.archive.DialInput

/** The held dialer role permits reading call-capable accounts. No extra permission request.
 * Unknown emergency classification, unavailable role, or unavailable accounts: never force SIM. */
internal object PreDialSimAccounts {
    data class Offered(val handle: PhoneAccountHandle, val label: String?)
    @SuppressLint("MissingPermission") // Telecom API allows the default dialer; role rechecked, failures closed.
    fun read(context: Context, raw: String): List<Offered> {
        if (Build.VERSION.SDK_INT < 29 || !ExperimentalDialer.isHeld(context)) return emptyList()
        val dest = DialInput.parse(raw)?.takeIf { it.kind == DialInput.Kind.NUMBER } ?: return emptyList()
        return try {
            val phone = context.getSystemService(TelephonyManager::class.java) ?: return emptyList()
            if (phone.isEmergencyNumber(dest.value)) return emptyList()
            val telecom = context.getSystemService(TelecomManager::class.java) ?: return emptyList()
            val handles = telecom.callCapablePhoneAccounts.orEmpty().distinct()
            if (handles.size > 32) return emptyList()
            handles.mapNotNull { handle ->
                val account = telecom.getPhoneAccount(handle) ?: return@mapNotNull null
                if (account.isEnabled && account.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION) &&
                    account.supportsUriScheme(PhoneAccount.SCHEME_TEL))
                    Offered(handle, listOfNotNull(account.label?.toString()?.take(40),SimRoamingNotice.label(context,handle)).joinToString(" · ")) else null
            }
        } catch (_: RuntimeException) { emptyList() }
    }
}
