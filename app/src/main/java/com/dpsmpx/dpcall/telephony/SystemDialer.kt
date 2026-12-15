// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telecom.TelecomManager
import com.dpsmpx.dpcall.archive.DialInput

/** Primary role-capable builds always open the internal keypad. External handoff is an
 * explicit optional companion action, never an implicit fallback while holding the role. */
internal object SystemDialer {
    fun open(context:Context,raw:String):Boolean{
        val dest=DialInput.parse(raw)?:return false
        if(ExperimentalDialer.enabled){
            return launch(context,Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",dest.value,null))
                .setClass(context,DialEntryActivity::class.java))
        }
        return handoff(context,dest.value)
    }
    fun openContact(context:Context,row:com.dpsmpx.dpcall.archive.PhoneContactCandidate):Boolean{
        if(!com.dpsmpx.dpcall.archive.ContactSimPolicy.canonical(row))return false
        if(!ExperimentalDialer.enabled)return handoff(context,row.number)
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
        // A held role means DP Call owns ordinary calls. Telecom, not our app, chooses
        // the preinstalled emergency dialer when required by the platform.
        if(current==context.packageName)return false
        val target=current
        val intent=Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",dest.value,null))
        if(!target.isNullOrBlank())intent.setPackage(target)
        return launch(context,intent)
    }
    private fun launch(context:Context,intent:Intent):Boolean=try{context.startActivity(intent);true}
        catch(_:RuntimeException){false}
}
