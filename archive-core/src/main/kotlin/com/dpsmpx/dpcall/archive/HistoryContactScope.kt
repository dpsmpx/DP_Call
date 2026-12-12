// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale
import java.util.UUID

/** Explicit snapshot of identifiers selected by the user, not proof of identity. */
class HistoryContactScope private constructor(private val peer:String?,private val numbers:Set<String>){
    fun matches(row:UnifiedHistoryRow):Boolean=when(row){
        is UnifiedHistoryRow.Peer->peer!=null&&row.entry.code.uppercase(Locale.ROOT)==peer
        is UnifiedHistoryRow.System->row.entry.number!=null&&row.entry.number in numbers
    }
    companion object{
        fun create(peer:String?,numbers:List<String>):HistoryContactScope?{
            if(numbers.size>PhoneContactImport.MAX_CONTACTS)return null
            val code=peer?.uppercase(Locale.ROOT)
            if(code!=null&&(code.length !in listOf(26,52)||code.any{it !in "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"}))return null
            if(numbers.any{n->DialInput.parse(n)?.let{it.kind==DialInput.Kind.NUMBER&&it.value==n}!=true})return null
            if(code==null&&numbers.isEmpty())return null
            return HistoryContactScope(code,numbers.toSet())
        }
    }
}

/** Single bounded process-local handoff. Wrong, expired and replayed tokens cannot recover a scope. */
class HistoryScopeHandoff(private val now:()->Long){
    private data class Pending(val token:String,val scope:HistoryContactScope,val issued:Long)
    private var pending:Pending?=null
    @Synchronized fun issue(scope:HistoryContactScope):String{
        val token=UUID.randomUUID().toString()
        pending=Pending(token,scope,now())
        return token
    }
    @Synchronized fun take(token:String?):HistoryContactScope?{
        val item=pending?:return null
        val age=now()-item.issued
        if(age !in 0..30_000L){pending=null;return null}
        if(token!=item.token)return null
        pending=null
        return item.scope
    }
    @Synchronized fun revoke(token:String){if(pending?.token==token)pending=null}
}
