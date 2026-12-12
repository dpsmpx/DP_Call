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
        calls.filter{priority(it.phase)!=Int.MAX_VALUE}.minWithOrNull(order)
    /** Deterministic UI order: incoming, active, outgoing/setup, held, then terminal/unknown. */
    fun ordered(calls:List<ManagedCallSnapshot>):List<ManagedCallSnapshot> = calls.sortedWith(order)
    fun audioAllowed(calls:List<ManagedCallSnapshot>,peerIdle:Boolean):Boolean=
        peerIdle && calls.none{it.phase==ManagedCallPhase.UNKNOWN} &&
            calls.count{!it.hasParent&&(it.phase==ManagedCallPhase.ACTIVE||it.phase==ManagedCallPhase.DIALING||it.phase==ManagedCallPhase.CONNECTING)}==1
    fun setupVisible(calls:List<ManagedCallSnapshot>,locked:Boolean):Boolean=!locked&&calls.isEmpty()
    /** A notification-launched screen must never silently attach to a different service or call. */
    fun screenAllowed(owner:UUID?,calls:List<ManagedCallSnapshot>,requestedOwner:UUID?,requestedCall:UUID?):Boolean{
        return owner!=null && owner==requestedOwner && requestedCall!=null &&
            calls.any{it.id==requestedCall && priority(it.phase)!=Int.MAX_VALUE}
    }
    fun mayWakeScreen(owner:UUID?,calls:List<ManagedCallSnapshot>,requestedOwner:UUID?,requestedCall:UUID?):Boolean=
        screenAllowed(owner,calls,requestedOwner,requestedCall) &&
            target(calls)?.let{it.id==requestedCall && it.phase==ManagedCallPhase.RINGING}==true
    fun notificationActionAllowed(calls:List<ManagedCallSnapshot>,id:UUID,action:ManagedCallAction):Boolean{
        val target=target(calls)?:return false
        if(target.id!=id || action !in setOf(ManagedCallAction.ANSWER,ManagedCallAction.REJECT,ManagedCallAction.HANG_UP))return false
        return target.permits(action)
    }
}
enum class ManagedAudioKind{EARPIECE,SPEAKER,WIRED,BLUETOOTH,STREAMING,UNKNOWN}
data class ManagedAudioEndpoint(val id:String,val kind:ManagedAudioKind)
data class ManagedAudioSnapshot(val currentId:String?=null,val available:List<ManagedAudioEndpoint> = emptyList(),
                                val muted:Boolean?=null,val routeFailed:Boolean=false,
                                val pendingRouteId:String?=null){
    fun permitsRoute(id:String):Boolean=pendingRouteId==null && id.isNotBlank() &&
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
