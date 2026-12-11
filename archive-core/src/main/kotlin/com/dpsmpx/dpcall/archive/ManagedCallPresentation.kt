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
    fun target(calls:List<ManagedCallSnapshot>):ManagedCallSnapshot?=
        calls.filter{priority(it.phase)!=Int.MAX_VALUE}.minWithOrNull(compareBy({priority(it.phase)},{it.id}))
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
                                val muted:Boolean?=null,val routeFailed:Boolean=false){
    fun permitsRoute(id:String):Boolean=id!=currentId && available.count{it.id==id}==1
}
