// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.annotation.SuppressLint
import android.content.Context
import android.telecom.PhoneAccountHandle
import android.telephony.TelephonyManager
import com.dpsmpx.dpcall.R

/** Subscription-scoped network indicator only, not a carrier price estimate. */
internal object SimRoamingNotice {
    @SuppressLint("MissingPermission")
    fun label(context:Context,handle:PhoneAccountHandle):String {
        val value=runCatching{
            val phone=context.getSystemService(TelephonyManager::class.java)?.createForPhoneAccountHandle(handle)
                ?:return@runCatching null
            if(phone.networkOperator.isNullOrBlank())null else phone.isNetworkRoaming
        }.getOrNull()
        return context.getString(when(value){
            true->R.string.fallback_roaming_reported
            false->R.string.fallback_roaming_not_reported
            null->R.string.fallback_roaming_unknown
        })
    }
}
