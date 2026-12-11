// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telecom.TelecomManager
import android.content.ActivityNotFoundException
import com.dpsmpx.dpcall.archive.DialInput

/** Interim SIM handoff. No CALL_PHONE/READ_CALL_LOG permission, no default role
 * claim, no call-audio capture. The system dialer handles SIM and emergency rules. */
internal object SystemDialer {
    fun open(context:Context,raw:String):Boolean {
        val dest=DialInput.parse(raw) ?: return false
        val intent=Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",dest.value,null))
        // Pin the currently selected dialer when known. Never recurse into DP Call.
        val telecom=context.getSystemService(TelecomManager::class.java)
        val pkg=try{
            val current=telecom?.defaultDialerPackage
            if(current==context.packageName)telecom.systemDialerPackage else current
        }catch(_:SecurityException){null}
        if(pkg==context.packageName)return false
        if(!pkg.isNullOrBlank())intent.setPackage(pkg)
        else if(runCatching{telecom?.defaultDialerPackage==context.packageName}.getOrDefault(false))return false
        return try{context.startActivity(intent);true}
        catch(_:ActivityNotFoundException){false}
        catch(_:SecurityException){false}
    }
}
