// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale
import java.util.UUID

/** Explicit snapshot of identifiers selected by the user, not proof of identity. */
class HistoryContactScope private constructor(private val peer:String?,private val numbers:Set<String>){
    val includesPeer:Boolean get()=peer!=null
    fun noteKeys():List<PrivateContactNoteKey> = listOfNotNull(peer?.let{PrivateContactNoteKey(ContactNoteKind.PEER,it)})+
        numbers.sorted().map{PrivateContactNoteKey(ContactNoteKind.NUMBER,it)}
    fun allowsNote(key:PrivateContactNoteKey):Boolean=when(key.kind){
        ContactNoteKind.PEER->key.value==peer
        ContactNoteKind.NUMBER->key.value in numbers
    }
    fun matchesPeer(entry:PeerHistoryEntry):Boolean=peer!=null&&entry.code.uppercase(Locale.ROOT)==peer
    fun matchesSystem(entry:SystemCallEntry):Boolean=entry.number!=null&&entry.number in numbers
    fun matches(row:UnifiedHistoryRow):Boolean=when(row){
        is UnifiedHistoryRow.Peer->matchesPeer(row.entry)
        is UnifiedHistoryRow.System->matchesSystem(row.entry)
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
class HistoryTokenHandoff<T:Any>(private val now:()->Long){
    private data class Pending<T:Any>(val token:String,val scope:T,val issued:Long)
    private var pending:Pending<T>?=null
    @Synchronized fun issue(scope:T):String{
        val token=UUID.randomUUID().toString()
        pending=Pending(token,scope,now())
        return token
    }
    @Synchronized fun take(token:String?):T?{
        val item=pending?:return null
        val age=now()-item.issued
        if(age !in 0..30_000L){pending=null;return null}
        if(token!=item.token)return null
        pending=null
        return item.scope
    }
    @Synchronized fun revoke(token:String){if(pending?.token==token)pending=null}
}

/** Retain the original typed contact API for existing callers. */
typealias HistoryScopeHandoff = HistoryTokenHandoff<HistoryContactScope>

/** Navigation intent only: never an authorization or permission grant. */
class HistoryLaunchRequest private constructor(val source:HistorySource,val scope:HistoryContactScope?){
    companion object{
        fun all(source:HistorySource=HistorySource.ALL)=HistoryLaunchRequest(source,null)
        fun contact(peer:String?,numbers:List<String>):HistoryLaunchRequest?=
            HistoryContactScope.create(peer,numbers)?.let{HistoryLaunchRequest(HistorySource.ALL,it)}
    }
    fun canOpen(unlocked:Boolean,authorized:Boolean,resumed:Boolean,busy:Boolean,callsPermit:Boolean):Boolean=
        unlocked&&authorized&&resumed&&!busy&&callsPermit
}
