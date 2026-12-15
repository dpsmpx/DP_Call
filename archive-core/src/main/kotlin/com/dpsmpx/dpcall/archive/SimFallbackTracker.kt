// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

/** Main-thread, process-local correlation. No guessing from call history or number alone. */
class SimFallbackTracker {
    data class Attempt(val token:UUID,val number:String,val peer:PhonePeerLink,val generation:Int,val started:Long,val reasons:FallbackReasons,val automatic:Boolean=false)
    data class Offer(val attempt:Attempt,val expires:Long,val cause:FallbackCause)
    private var attempt:Attempt?=null
    private var binding:UUID?=null
    private var setupSeen=false
    private var terminal:FallbackCause?=null
    private var automaticStartedAt:Long?=null
    var offer:Offer?=null
        private set
    fun clear(){attempt=null;binding=null;setupSeen=false;terminal=null;offer=null;automaticStartedAt=null}
    fun arm(number:String,peer:PhonePeerLink,generation:Int,now:Long,token:UUID,reasons:FallbackReasons=FallbackReasons(),automatic:Boolean=false):Attempt?{
        clear()
        if(!peer.valid() || LocalScreeningPolicy.number(number)!=number || now<0 || !reasons.any())return null
        return Attempt(token,number,peer,generation,now,reasons,automatic&&reasons.technical).also{attempt=it}
    }
    fun observe(id:UUID,token:UUID?,number:String?,phase:ManagedCallPhase,outgoing:Boolean,
                simAccount:Boolean,neverConnected:Boolean,ordinary:Boolean,cause:FallbackCause?,alone:Boolean,now:Long,
                liveReasons:FallbackReasons=FallbackReasons()){
        offer=null
        val current=attempt?:return
        if(now<current.started || now-current.started>120_000L || token!=current.token ||
            number!=current.number || !outgoing || !simAccount || !neverConnected || !ordinary ||
            !alone || (binding!=null && binding!=id)){clear();return}
        if(binding==null)binding=id
        when(phase){
            ManagedCallPhase.NEW,ManagedCallPhase.SELECT_ACCOUNT -> if(terminal!=null)clear()
            ManagedCallPhase.CONNECTING,ManagedCallPhase.DIALING -> if(terminal!=null)clear() else setupSeen=true
            ManagedCallPhase.DISCONNECTED -> if(setupSeen&&cause!=null&&
                current.reasons.intersect(liveReasons).permits(cause)&&(terminal==null||terminal==cause))terminal=cause else clear()
            else -> clear()
        }
    }
    fun removed(id:UUID,alone:Boolean,now:Long):Offer?{
        val current=attempt
        val cause=terminal
        val result=if(current!=null&&binding==id&&cause!=null&&alone&&now>=current.started&&
            now-current.started<=120_000L)Offer(current,now+60_000L,cause) else null
        clear();offer=result;return result
    }
    fun beginAutomatic(expected:Offer,now:Long):Boolean{
        if(offer!=expected||automaticStartedAt!=null||!AutomaticReversePolicy.canBegin(expected,now))return false
        automaticStartedAt=now
        return true
    }
    fun takeAutomatic(expected:Offer,now:Long):Boolean{
        val began=automaticStartedAt?:return false
        if(now<began||now-began<AutomaticReversePolicy.COUNTDOWN_SECONDS*1000L)return false
        return take(expected,now)
    }
    fun take(expected:Offer,now:Long):Boolean{
        if(offer!=expected||now<expected.attempt.started||now>=expected.expires)return false
        clear();return true
    }
    companion object{
        fun linkedPeer(number:String,rows:List<PhoneContactCandidate>):PhonePeerLink?=
            rows.singleOrNull{it.number==number}?.peerLink?.takeIf{it.valid()}
        fun permits(mode:ContactRoutePolicy.Mode):Boolean=
            mode!=ContactRoutePolicy.Mode.SIM_ONLY&&mode!=ContactRoutePolicy.Mode.P2P_ONLY
    }
}
