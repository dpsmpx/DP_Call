// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

/** Select one notification target deterministically, without persisting identity. */
object ManagedCallPresentation {
    private fun priority(phase:ManagedCallPhase):Int=when(phase){
        ManagedCallPhase.RINGING->0
        ManagedCallPhase.ACTIVE->1
        ManagedCallPhase.DIALING,ManagedCallPhase.CONNECTING,ManagedCallPhase.SELECT_ACCOUNT,ManagedCallPhase.NEW->2
        ManagedCallPhase.HOLDING->3
        else->Int.MAX_VALUE
    }
    private val order=compareBy<ManagedCallSnapshot>({priority(it.phase)},{it.hasParent},{it.id})
    fun target(calls:List<ManagedCallSnapshot>):ManagedCallSnapshot?=
        calls.asSequence().filter{!it.hasParent&&priority(it.phase)!=Int.MAX_VALUE}.minWithOrNull(order)
    /** Deterministic UI order: incoming, active, outgoing/setup, held, then terminal/unknown. */
    fun ordered(calls:List<ManagedCallSnapshot>):List<ManagedCallSnapshot> = calls.sortedWith(order)
    /** No optimistic audio ownership: only a single eligible root call. */
    fun audioTarget(calls:List<ManagedCallSnapshot>,peerIdle:Boolean):UUID?=
        if(!peerIdle||calls.any{it.phase==ManagedCallPhase.UNKNOWN||it.pendingCommand!=null})null
        else calls.singleOrNull{!it.hasParent&&(it.phase==ManagedCallPhase.ACTIVE||
            it.phase==ManagedCallPhase.DIALING||it.phase==ManagedCallPhase.CONNECTING)}?.id
    fun audioAllowed(calls:List<ManagedCallSnapshot>,peerIdle:Boolean):Boolean=audioTarget(calls,peerIdle)!=null
    fun waiting(call:ManagedCallSnapshot,calls:List<ManagedCallSnapshot>):Boolean=
        call.phase==ManagedCallPhase.RINGING&&calls.any{it.id!=call.id&&!it.hasParent&&
            (it.phase==ManagedCallPhase.ACTIVE||it.phase==ManagedCallPhase.HOLDING)}
    /** Hold and resume are independent commands; never implicitly disconnect or hold a peer.
     * Resume only when no other root is active, setting up, ringing or unreadable. */
    fun resumeAllowed(call:ManagedCallSnapshot,calls:List<ManagedCallSnapshot>):Boolean=
        call.commandAllowed(ManagedCallAction.RESUME)&&!call.hasParent&&calls.none{
            it.id!=call.id&&(it.pendingCommand!=null||it.phase==ManagedCallPhase.UNKNOWN||(!it.hasParent&&
                it.phase!=ManagedCallPhase.HOLDING&&it.phase!=ManagedCallPhase.DISCONNECTED))
        }
    fun setupVisible(calls:List<ManagedCallSnapshot>,locked:Boolean,owner:UUID?=null):Boolean=
        !locked&&owner==null&&calls.isEmpty()
    /** A notification-launched screen must never silently attach to a different service or call. */
    fun screenAllowed(owner:UUID?,calls:List<ManagedCallSnapshot>,requestedOwner:UUID?,requestedCall:UUID?):Boolean{
        return owner!=null && owner==requestedOwner && requestedCall!=null &&
            calls.any{it.id==requestedCall&&!it.hasParent&&priority(it.phase)!=Int.MAX_VALUE}
    }
    /** Keep an already-open incoming screen over keyguard during a pending
     * answer/reject, but do not wake the display again for that command. */
    fun mayShowLocked(owner:UUID?,calls:List<ManagedCallSnapshot>,requestedOwner:UUID?,requestedCall:UUID?):Boolean=
        screenAllowed(owner,calls,requestedOwner,requestedCall) &&
            target(calls)?.let{it.id==requestedCall&&it.phase==ManagedCallPhase.RINGING}==true
    fun mayWakeScreen(owner:UUID?,calls:List<ManagedCallSnapshot>,requestedOwner:UUID?,requestedCall:UUID?):Boolean=
        mayShowLocked(owner,calls,requestedOwner,requestedCall)&&
            target(calls)?.pendingCommand==null
    fun notificationActionAllowed(calls:List<ManagedCallSnapshot>,id:UUID,action:ManagedCallAction):Boolean{
        val target=target(calls)?:return false
        if(target.id!=id || action !in setOf(ManagedCallAction.ANSWER,ManagedCallAction.REJECT,ManagedCallAction.HANG_UP))return false
        return target.commandAllowed(action)
    }
}
enum class ManagedAudioKind{EARPIECE,SPEAKER,WIRED,BLUETOOTH,STREAMING,UNKNOWN}
data class ManagedAudioEndpoint(val id:String,val kind:ManagedAudioKind)
data class ManagedAudioSnapshot(val currentId:String?=null,val available:List<ManagedAudioEndpoint> = emptyList(),
                                val muted:Boolean?=null,val routeFailed:Boolean=false,
                                val pendingRouteId:String?=null,
                                val pendingMute:Boolean?=null,val muteFailed:Boolean=false){
    fun permitsMute(value:Boolean):Boolean=pendingMute==null&&pendingRouteId==null&&muted!=null&&muted!=value
    fun beginMute(value:Boolean):ManagedAudioSnapshot?=
        if(permitsMute(value))copy(pendingMute=value,muteFailed=false) else null
    fun observedMute(value:Boolean):ManagedAudioSnapshot=
        if(pendingMute!=null&&pendingMute==value)copy(muted=value,pendingMute=null,muteFailed=false)
        else copy(muted=value)
    fun failMute():ManagedAudioSnapshot=
        if(pendingMute==null)this else copy(pendingMute=null,muteFailed=true)
    fun permitsRoute(id:String):Boolean=pendingMute==null&&pendingRouteId==null && id.isNotBlank() &&
        id!=currentId && available.count{it.id==id}==1
    fun beginRoute(id:String):ManagedAudioSnapshot?=
        if(permitsRoute(id))copy(pendingRouteId=id,routeFailed=false) else null
    fun observedRoute(id:String?):ManagedAudioSnapshot=
        if(pendingRouteId!=null&&pendingRouteId==id)
            copy(currentId=id,pendingRouteId=null,routeFailed=false)
        else copy(currentId=id)
    fun observedAvailable(routes:List<ManagedAudioEndpoint>):ManagedAudioSnapshot{
        val unique=routes.filter{it.id.isNotBlank()}.groupBy{it.id}
            .values.filter{it.size==1}.map{it.single()}
        val missing=pendingRouteId!=null&&unique.none{it.id==pendingRouteId}
        return copy(available=unique,pendingRouteId=if(missing)null else pendingRouteId,
            routeFailed=routeFailed||missing)
    }
    fun failPending():ManagedAudioSnapshot=
        if(pendingRouteId==null)this else copy(pendingRouteId=null,routeFailed=true)
}
