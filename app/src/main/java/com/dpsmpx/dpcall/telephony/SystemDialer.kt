// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telecom.TelecomManager
import com.dpsmpx.dpcall.archive.DialInput

/** Interim handoff; the selected system dialer owns final call placement.
 * In an opted-in debug default dialer, contacts open the inert internal keypad. */
internal object SystemDialer {
    fun open(context:Context,raw:String):Boolean{
        val dest=DialInput.parse(raw)?:return false
        val telecom=context.getSystemService(TelecomManager::class.java)
        val current=try{telecom?.defaultDialerPackage}catch(_:RuntimeException){return false}
        if(current==context.packageName && ExperimentalDialer.isHeld(context)){
            return launch(context,Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",dest.value,null))
                .setClass(context,DialEntryActivity::class.java))
        }
        return handoff(context,dest.value)
    }
    fun openContact(context:Context,row:com.dpsmpx.dpcall.archive.PhoneContactCandidate):Boolean{
        if(!com.dpsmpx.dpcall.archive.ContactSimPolicy.canonical(row))return false
        if(!ExperimentalDialer.isHeld(context))return handoff(context,row.number)
        val token=ContactSimNavigation.issue(row)?:return false
        val ok=launch(context,Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",row.number,null))
            .setClass(context,DialEntryActivity::class.java).putExtra(ContactSimNavigation.EXTRA,token.toString()))
        if(!ok)ContactSimNavigation.revoke(token)
        return ok
    }
    fun handoff(context:Context,raw:String):Boolean{
        val dest=DialInput.parse(raw)?:return false
        val telecom=context.getSystemService(TelecomManager::class.java)
        val current=try{telecom?.defaultDialerPackage}catch(_:RuntimeException){return false}
        // Unknown role in an exported experimental dialer must not recurse via an implicit intent.
        if(current.isNullOrBlank()&&ExperimentalDialer.enabled)return false
        val target=if(current==context.packageName){
            if(Build.VERSION.SDK_INT>=29)try{telecom.systemDialerPackage}catch(_:RuntimeException){null}
            else null
        }else current
        // Never send an unpinned ACTION_DIAL if our own package holds the role.
        if(target==context.packageName || (current==context.packageName && target.isNullOrBlank()))return false
        val intent=Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",dest.value,null))
        if(!target.isNullOrBlank())intent.setPackage(target)
        return launch(context,intent)
    }
    private fun launch(context:Context,intent:Intent):Boolean=try{context.startActivity(intent);true}
        catch(_:RuntimeException){false}
}
