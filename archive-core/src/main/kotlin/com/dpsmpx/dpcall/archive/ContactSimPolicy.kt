// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

/** Explicit directory SIM action. Raw keypad dialing is a distinct user action. */
object ContactSimPolicy {
    fun canonical(row:PhoneContactCandidate):Boolean =
        DialInput.parse(row.number)?.let{it.kind==DialInput.Kind.NUMBER&&it.value==row.number}==true
    fun allowed(expected:PhoneContactCandidate,rows:List<PhoneContactCandidate>,peers:List<PhonePeerLink>,
                mode:ContactRoutePolicy.Mode?,sessionFree:Boolean,foreground:Boolean):Boolean {
        if(!sessionFree||!foreground||!canonical(expected)||rows.singleOrNull{it.number==expected.number}!=expected)return false
        val link=expected.peerLink?:return true
        return link.valid()&&peers.filter{it.code.equals(link.code,ignoreCase=true)}.singleOrNull()==link&&
            mode!=null&&mode!=ContactRoutePolicy.Mode.P2P_ONLY
    }
}

/** A single short-lived, process-local handoff. No contact details in Intent extras. */
class ContactSimHandoff(private val elapsed:()->Long,private val newToken:()->UUID={UUID.randomUUID()}){
    private data class Pending(val row:PhoneContactCandidate,val token:UUID,val issued:Long)
    private var pending:Pending?=null
    fun issue(row:PhoneContactCandidate):UUID? {
        pending=null
        if(!ContactSimPolicy.canonical(row))return null
        val now=elapsed()
        if(now<0)return null
        return newToken().also{pending=Pending(row,it,now)}
    }
    fun take(token:UUID?,number:String):PhoneContactCandidate?{
        val value=pending?:return null
        if(token!=value.token)return null
        pending=null
        val now=elapsed()
        return value.row.takeIf{now>=value.issued&&now-value.issued<30_000L&&it.number==number}
    }
    fun revoke(token:UUID){if(pending?.token==token)pending=null}
}
