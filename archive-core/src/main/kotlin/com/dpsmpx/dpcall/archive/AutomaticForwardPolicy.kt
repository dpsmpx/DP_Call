// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Local, exact, short-lived consent. Network identity is not a tariff quote. */
object AutomaticForwardPolicy {
    const val ATTEMPT_MS=120_000L
    const val OFFER_MS=20_000L
    const val COUNTDOWN_SECONDS=5
    fun homeNetwork(operator:String?,simOperator:String?,roaming:Boolean?,inService:Boolean?):String? =
        operator?.takeIf{it.matches(Regex("[0-9]{5,6}"))&&it==simOperator&&roaming==false&&inService==true}
    fun permits(mode:ContactRoutePolicy.Mode?)=mode!=null&&SimFallbackTracker.permits(mode)
    fun eligible(global:Boolean,technical:Boolean,consent:Boolean,mode:ContactRoutePolicy.Mode?,
                 role:Boolean,permission:Boolean,foreground:Boolean,sessionFree:Boolean,networkMatches:Boolean):Boolean=
        global&&technical&&consent&&permits(mode)&&role&&permission&&foreground&&sessionFree&&networkMatches
}

/** Only an explicitly armed outgoing attempt may yield an offer. No chain or persistence. */
class AutomaticForwardTracker<T:Any>{
    class Permit<T:Any> internal constructor(val row:PhoneContactCandidate,val account:T,val network:String,
                            val generation:Int,val callId:String,val started:Long){
        private var publishable=false
        internal fun authorize(){publishable=true}
        internal fun claimPublication():Boolean=publishable.also{publishable=false}
    }
    data class Offer<T:Any>(val permit:Permit<T>,val generation:Int,val expires:Long)
    private var armed:Permit<T>?=null
    private var reservedAt:Long?=null
    var offer:Offer<T>?=null
        private set
    fun clear(){armed=null;offer=null;reservedAt=null}
    fun arm(row:PhoneContactCandidate,account:T,network:String,generation:Int,callId:String,now:Long):Boolean{
        clear()
        if(!ContactSimPolicy.canonical(row)||row.peerLink?.valid()!=true||
            !network.matches(Regex("[0-9]{5,6}"))||callId.isBlank()||now<0)return false
        armed=Permit(row,account,network,generation,callId,now)
        return true
    }
    fun terminal(generation:Int,callId:String,peer:PhonePeerLink?,outgoing:Boolean,active:Boolean,
                 connectedAt:Long,technical:Boolean,now:Long):Permit<T>?{
        val p=armed
        clear()
        return p?.takeIf{it.generation==generation&&it.callId==callId&&it.row.peerLink==peer&&
            outgoing&&active&&connectedAt==0L&&technical&&now>=it.started&&now-it.started<=AutomaticForwardPolicy.ATTEMPT_MS}
            ?.also{it.authorize()}
    }
    fun publish(p:Permit<T>,generation:Int,now:Long):Offer<T>?{
        if(!p.claimPublication())return null
        clear()
        if(generation!=p.generation+1||now<p.started||now-p.started>AutomaticForwardPolicy.ATTEMPT_MS)return null
        return Offer(p,generation,now+AutomaticForwardPolicy.OFFER_MS).also{offer=it}
    }
    fun reserve(expected:Offer<T>,now:Long):Boolean{
        if(offer!==expected||reservedAt!=null||now<expected.expires-AutomaticForwardPolicy.OFFER_MS||
            now>=expected.expires-AutomaticForwardPolicy.COUNTDOWN_SECONDS*1000L)return false
        reservedAt=now
        return true
    }
    fun take(expected:Offer<T>,now:Long):Boolean{
        val began=reservedAt?:return false
        if(offer!==expected||now<began||now-began<AutomaticForwardPolicy.COUNTDOWN_SECONDS*1000L||now>=expected.expires)return false
        clear();return true
    }
}
