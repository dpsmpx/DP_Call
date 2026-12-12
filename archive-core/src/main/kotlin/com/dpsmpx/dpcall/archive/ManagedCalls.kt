// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

/** Platform-neutral control for system-managed Telecom calls, not WebRTC.
 * No assumed SIM identity or call-audio access. IDs are ephemeral per binding. */
enum class ManagedCallPhase {
    NEW, SELECT_ACCOUNT, CONNECTING, DIALING, RINGING, ACTIVE, HOLDING,
    DISCONNECTING, DISCONNECTED, UNKNOWN
}
enum class ManagedCallDirection { INCOMING, OUTGOING, UNKNOWN }
enum class ManagedCallAction { ANSWER, REJECT, HANG_UP, HOLD, RESUME, DTMF, MERGE_CONFERENCE, SWAP_CONFERENCE, SEPARATE_CONFERENCE }
data class ManagedCallSnapshot(
    val id:UUID,
    val phase:ManagedCallPhase,
    val number:String?=null,
    val canHold:Boolean=false,
    val conference:Boolean=false,
    val accounts:List<ManagedAccountChoice> = emptyList(),
    val conferenceableIds:List<UUID> = emptyList(),
    val direction:ManagedCallDirection=ManagedCallDirection.UNKNOWN,
    val contactName:String?=null,
    val timing:ManagedCallTiming=ManagedCallTiming(),
    val endReason:ManagedCallEndReason?=null,
    val hasParent:Boolean=false,
    val participantCount:Int=0,
    val canMergeConference:Boolean=false,
    val canSwapConference:Boolean=false,
    val canSeparateConference:Boolean=false,
    val accountSelectionPending:Boolean=false
) {
    fun permits(action:ManagedCallAction):Boolean=when(action) {
        ManagedCallAction.ANSWER,ManagedCallAction.REJECT -> phase==ManagedCallPhase.RINGING
        ManagedCallAction.HANG_UP -> phase in setOf(ManagedCallPhase.NEW,ManagedCallPhase.SELECT_ACCOUNT,
            ManagedCallPhase.CONNECTING,ManagedCallPhase.DIALING,ManagedCallPhase.ACTIVE,ManagedCallPhase.HOLDING)
        ManagedCallAction.HOLD -> phase==ManagedCallPhase.ACTIVE && canHold
        ManagedCallAction.RESUME -> phase==ManagedCallPhase.HOLDING && canHold
        ManagedCallAction.DTMF -> phase==ManagedCallPhase.ACTIVE
        ManagedCallAction.MERGE_CONFERENCE -> conference&&!hasParent&&canMergeConference&&connectedPhase()
        ManagedCallAction.SWAP_CONFERENCE -> conference&&!hasParent&&canSwapConference&&connectedPhase()
        ManagedCallAction.SEPARATE_CONFERENCE -> hasParent&&canSeparateConference&&connectedPhase()
    }
    private fun connectedPhase()=phase==ManagedCallPhase.ACTIVE||phase==ManagedCallPhase.HOLDING
}

/** Input validation is intentionally independent of Android's caller-ID presentation. */
object ManagedCallPrivacy {
    fun visibleNumber(raw:String?,allowed:Boolean):String? {
        if(!allowed || raw==null)return null
        return DialInput.parse(raw)?.takeIf{it.kind==DialInput.Kind.NUMBER}?.value
    }
    /** Never display a name for a restricted or invalid handle, even if Telecom supplies one. */
    fun contactLabel(number:String?,raw:String?):String?{
        if(number==null||raw==null)return null
        return raw.take(512).filterNot{it.isISOControl()||Character.getType(it)==Character.FORMAT.toInt()}
            .trim().take(128).takeIf{it.isNotBlank()&&it!=number}
    }
    fun validTone(digit:Char)=digit in "0123456789*#"
}

/** Implemented by a Telecom adapter on its single control thread.
 * read() must read current system state at dispatch time, not cached UI state. */
interface ManagedCallPort {
    fun read(id:UUID):ManagedCallSnapshot
    fun perform(action:ManagedCallAction,digit:Char?=null)
    fun stopTone()
}
enum class ManagedDispatch { SENT, STALE, INVALID, UNAVAILABLE, FAILED }

/** No static/global call ownership. The owner serializes all access on one thread.
 * Registry removal never disconnects the user's actual call. */
class ManagedCallRegistry(private val newId:()->UUID={UUID.randomUUID()}) {
    private val calls=LinkedHashMap<UUID,ManagedCallPort>()
    fun attach(port:ManagedCallPort):UUID {
        require(calls.values.none{it===port})
        val id=newId()
        require(id !in calls)
        calls[id]=port
        return id
    }
    /** An unreadable binding is still occupied. Do not retain stale caller identity
     * or capabilities; an unknown snapshot exposes no actions. */
    fun snapshots():List<ManagedCallSnapshot> = calls.map{(id,port)->
        val current=read(id,port)
        if(current==null){
            stopSafely(port)
            ManagedCallSnapshot(id,ManagedCallPhase.UNKNOWN)
        }else current
    }
    private fun read(id:UUID,port:ManagedCallPort):ManagedCallSnapshot?=
        try{port.read(id).takeIf{it.id==id}}catch(_:Exception){null}
    private fun stopSafely(port:ManagedCallPort){try{port.stopTone()}catch(_:Exception){}}
    fun notificationDispatch(id:UUID,action:ManagedCallAction):ManagedDispatch{
        if(id !in calls)return ManagedDispatch.STALE
        if(!ManagedCallPresentation.notificationActionAllowed(snapshots(),id,action))return ManagedDispatch.UNAVAILABLE
        return dispatch(id,action)
    }
    fun dispatch(id:UUID,action:ManagedCallAction,digit:Char?=null):ManagedDispatch {
        val port=calls[id] ?: return ManagedDispatch.STALE
        if(action==ManagedCallAction.DTMF) {
            if(digit==null || !ManagedCallPrivacy.validTone(digit))return ManagedDispatch.INVALID
        } else if(digit!=null)return ManagedDispatch.INVALID
        return try {
            val current=port.read(id)
            if(current.id!=id || !current.permits(action)){
                if(current.id!=id||current.phase!=ManagedCallPhase.ACTIVE)stopSafely(port)
                return ManagedDispatch.UNAVAILABLE
            }
            if(action==ManagedCallAction.RESUME&&!ManagedCallPresentation.resumeAllowed(current,snapshots()))
                return ManagedDispatch.UNAVAILABLE
            port.perform(action,digit)
            // SENT means Telecom accepted the command invocation, not that state changed.
            ManagedDispatch.SENT
        } catch(_:Exception){stopSafely(port);ManagedDispatch.FAILED}
    }
    fun detach(id:UUID) {
        calls.remove(id)?.let(::stopSafely)
    }
    fun clear() {calls.keys.toList().forEach(::detach)}
    fun refresh(id:UUID) {
        val port=calls[id] ?: return
        val current=read(id,port)
        if(current?.phase!=ManagedCallPhase.ACTIVE)stopSafely(port)
    }
}
