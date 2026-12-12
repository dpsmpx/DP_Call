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
    var pendingToken:UUID?=null
        private set
    val pending:Boolean get()=pendingToken!=null
    fun update(values:List<T>,label:(T)->String?={null}):List<ManagedAccountChoice>{
        val unique=values.distinct()
        if(unique.size>32){clear();return emptyList()}
        if(unique!=offered){
            offered=unique
            pendingToken=null
            tokens=unique.associateBy{UUID.randomUUID()}
        }
        if(pending)return emptyList()
        return tokens.map{(id,value)->ManagedAccountChoice(id,runCatching{label(value)}.getOrNull()
            ?.take(320)?.filterNot{it.isISOControl()||Character.getType(it)==Character.FORMAT.toInt()}
            ?.trim()?.take(80)?.takeIf{it.isNotBlank()})}
    }
    fun resolve(token:UUID,current:List<T>):T?{
        if(current.distinct()!=offered){clear();return null}
        return if(pending)null else tokens[token]
    }
    fun consume(token:UUID,current:List<T>):T?{
        val choice=resolve(token,current)?:return null
        pendingToken=token
        tokens=emptyMap()
        return choice
    }
    /** Retry only after explicit failure/timeout; never reuse an old selection token. */
    fun retry(token:UUID):Boolean{
        if(pendingToken!=token)return false
        pendingToken=null
        tokens=offered.associateBy{UUID.randomUUID()}
        return true
    }
    fun clear(){offered=emptyList();tokens=emptyMap();pendingToken=null}
}

object DialEntryInput{
    /** No implicit execution; validate incoming ACTION_DIAL data only. */
    fun initial(hasData:Boolean,scheme:String?,part:String?,hasFragment:Boolean,opaque:Boolean=true):String?{
        if(!hasData)return if(scheme==null&&part==null&&!hasFragment)"" else null
        if(scheme!="tel"||hasFragment||!opaque||part==null)return null
        return DialInput.parse(part)?.value
    }
}
