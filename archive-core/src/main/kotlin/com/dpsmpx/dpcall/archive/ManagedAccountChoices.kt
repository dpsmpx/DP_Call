// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

data class ManagedAccountChoice(val token:UUID,val label:String?=null)

/** Main-thread, per-call opaque choices. Keep identities while the offer is
 * unchanged; invalidate all on changes or when leaving SELECT_ACCOUNT.
 * No PhoneAccountHandle, phone number, or subscription ID is exposed to UI. */
class ManagedAccountChoices<T:Any>{
    private var offered:List<T> = emptyList()
    private var tokens:Map<UUID,T> = emptyMap()
    fun update(values:List<T>,label:(T)->String?={null}):List<ManagedAccountChoice>{
        val unique=values.distinct()
        if(unique.size>32){clear();return emptyList()}
        if(unique!=offered){
            offered=unique
            tokens=unique.associateBy{UUID.randomUUID()}
        }
        return tokens.map{(id,value)->ManagedAccountChoice(id,label(value)?.filterNot{it.isISOControl()}?.trim()?.take(80)?.takeIf{it.isNotBlank()})}
    }
    fun resolve(token:UUID,current:List<T>):T?{
        if(current.distinct()!=offered){clear();return null}
        return tokens[token]
    }
    fun clear(){offered=emptyList();tokens=emptyMap()}
}

object DialEntryInput{
    /** No implicit execution; validate incoming ACTION_DIAL data only. */
    fun initial(hasData:Boolean,scheme:String?,part:String?,hasFragment:Boolean):String?{
        if(!hasData)return ""
        if(scheme!="tel"||hasFragment||part==null)return null
        return DialInput.parse(part)?.value
    }
}
