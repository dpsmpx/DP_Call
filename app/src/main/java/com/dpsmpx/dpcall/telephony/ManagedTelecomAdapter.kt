// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.os.Build
import android.telecom.PhoneAccountHandle
import android.telecom.PhoneAccountSuggestion
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.DisconnectCause
import android.telecom.Call
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import com.dpsmpx.dpcall.archive.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.IdentityHashMap
import java.util.UUID

/** Adapter for ManagedInCallService. No role request or service registration here.
 * Keeps only live managed call state; never logs numbers or persists call data.
 * All callbacks, commands and teardown occur on the main looper. */
internal class ManagedTelecomAdapter(private val handler:Handler=Handler(Looper.getMainLooper()),
                                     private val onChanged:()->Unit={},
                                     private val accountLabel:(PhoneAccountHandle)->String?={null},
                                     private val onObserved:(Call,ManagedCallSnapshot,Boolean)->Unit={_,_,_->}) {
    private val registry=ManagedCallRegistry(elapsedMs=SystemClock::elapsedRealtime)
    private val commandTimeout=Runnable{publish()}
    private fun scheduleCommandTimeout(){
        handler.removeCallbacks(commandTimeout)
        registry.nextCommandTimeoutMs()?.let{handler.postDelayed(commandTimeout,it)}
    }
    private data class Binding(val id:UUID,val callback:Call.Callback,val port:AndroidPort)
    private val bindings=IdentityHashMap<Call,Binding>()
    private val mutable=MutableStateFlow<List<ManagedCallSnapshot>>(emptyList())
    val state:StateFlow<List<ManagedCallSnapshot>> = mutable.asStateFlow()
    private fun assertThread(){check(Looper.myLooper()==handler.looper)}
    fun cellular(context: android.content.Context, id: UUID): Boolean {
        assertThread()
        if (Build.VERSION.SDK_INT < 29) return false
        val entry = bindings.entries.singleOrNull()?.takeIf { it.value.id == id } ?: return false
        return runCatching {
            val details = entry.key.details
            val raw = details.handle?.takeIf { it.scheme == "tel" }?.schemeSpecificPart ?: return false
            details.handlePresentation == TelecomManager.PRESENTATION_ALLOWED &&
                !details.hasProperty(Call.Details.PROPERTY_SELF_MANAGED) &&
                !details.hasProperty(Call.Details.PROPERTY_IS_EXTERNAL_CALL) &&
                !details.hasProperty(Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE) &&
                !details.hasProperty(Call.Details.PROPERTY_NETWORK_IDENTIFIED_EMERGENCY_CALL) &&
                PreDialSimAccounts.read(context,raw).any { it.handle == details.accountHandle }
        }.getOrDefault(false)
    }
    fun hasBindings():Boolean{assertThread();return bindings.isNotEmpty()}
    fun liveSnapshots():List<ManagedCallSnapshot>{assertThread();return registry.snapshots()}
    private fun publish(){
        val rows=registry.snapshots()
        val byId=rows.associateBy{it.id}
        val callsById=bindings.entries.associate{it.value.id to it.key}
        mutable.value=rows.map{row->
            val source=callsById[row.id]
            val offered=if(row.phase==ManagedCallPhase.UNKNOWN||row.pendingCommand!=null)emptySet() else
                try{source?.conferenceableCalls.orEmpty().mapNotNull{bindings[it]?.id}.toSet()}
                catch(_:Exception){emptySet()}
            row.copy(conferenceableIds=offered.filter{id->byId[id]?.let{it.pendingCommand==null&&ManagedConferencePolicy.permits(row,it,offered)}==true})
        }
        for(row in rows)callsById[row.id]?.let{onObserved(it,row,bindings.size==1)}
        scheduleCommandTimeout()
        onChanged()
    }

    fun add(call:Call) {
        assertThread()
        if(bindings.containsKey(call))return
        // Self-managed P2P calls have their own TelecomBridge and UI.
        if(isSelfManaged(call)==true)return
        val port=AndroidPort(call,handler,accountLabel)
        val id=registry.attach(port)
        val callback=object:Call.Callback(){
            private fun current(call:Call)=bindings[call]?.callback===this
            override fun onStateChanged(call:Call,state:Int){if(current(call))changed(call)}
            override fun onDetailsChanged(call:Call,details:Call.Details){if(current(call))changed(call)}
            override fun onCallDestroyed(call:Call){if(current(call))remove(call)}
            override fun onConferenceableCallsChanged(call:Call,conferenceableCalls:MutableList<Call>){if(current(call))changed(call)}
            override fun onParentChanged(call:Call,parent:Call?){if(current(call))changed(call)}
            override fun onChildrenChanged(call:Call,children:MutableList<Call>){if(current(call))changed(call)}
        }
        bindings[call]=Binding(id,callback,port)
        try {
            call.registerCallback(callback,handler)
            port.callbackReady=true
        } catch(_:Exception) {
            // Keep occupancy until onCallRemoved even if callback registration failed.
            // No actions or caller identity are exposed for this disabled binding.
            port.callbackReady=false
            try{call.unregisterCallback(callback)}catch(_:Exception){}
        }
        publish()
    }
    private fun changed(call:Call) {
        assertThread()
        val binding=bindings[call] ?: return
        if(isSelfManaged(call)==true){SimFallbackBridge.clear();remove(call);return}
        registry.refresh(binding.id)
        publish()
    }
    fun dispatch(id:UUID,action:ManagedCallAction,digit:Char?=null):ManagedDispatch {
        assertThread()
        if(action==ManagedCallAction.HANG_UP||action==ManagedCallAction.REJECT)SimFallbackBridge.clear()
        val result=registry.dispatch(id,action,digit)
        publish()
        return result
    }
    fun notificationDispatch(id:UUID,action:ManagedCallAction):ManagedDispatch{
        assertThread()
        if(action==ManagedCallAction.HANG_UP||action==ManagedCallAction.REJECT)SimFallbackBridge.clear()
        val result=registry.notificationDispatch(id,action)
        publish()
        return result
    }
    fun conference(sourceId:UUID,targetId:UUID):ManagedDispatch{
        assertThread()
        val source=bindings.entries.singleOrNull{it.value.id==sourceId}?:return ManagedDispatch.STALE
        val target=bindings.entries.singleOrNull{it.value.id==targetId}?:return ManagedDispatch.STALE
        return try{
            if(registry.snapshots().any{(it.id==sourceId||it.id==targetId)&&it.pendingCommand!=null})
                return ManagedDispatch.UNAVAILABLE
            val offered=source.key.conferenceableCalls.mapNotNull{bindings[it]?.id}.toSet()
            if(source.key.details.hasProperty(Call.Details.PROPERTY_SELF_MANAGED)||
                target.key.details.hasProperty(Call.Details.PROPERTY_SELF_MANAGED)||
                !ManagedConferencePolicy.permits(source.value.port.read(sourceId),target.value.port.read(targetId),offered))
                return ManagedDispatch.UNAVAILABLE
            source.value.port.stopTone();target.value.port.stopTone()
            source.key.conference(target.key)
            ManagedDispatch.SENT
        }catch(_:Exception){ManagedDispatch.FAILED}
        finally{publish()}
    }
    fun selectAccount(id:UUID,token:UUID):ManagedDispatch{
        assertThread()
        val binding=bindings.values.singleOrNull{it.id==id}?:return ManagedDispatch.STALE
        if(registry.snapshots().any{it.id==id&&it.pendingCommand!=null})return ManagedDispatch.UNAVAILABLE
        val result=try{binding.port.selectAccount(id,token){
            if(bindings.values.any{it===binding})publish()
        }}catch(_:Exception){ManagedDispatch.FAILED}
        publish()
        return result
    }
    fun remove(call:Call) {
        assertThread()
        val binding=bindings.remove(call) ?: return
        binding.port.callbackReady=false
        try {call.unregisterCallback(binding.callback)}catch(_:Exception){}
        finally {binding.port.clearAccountSelection();registry.detach(binding.id);SimFallbackBridge.removed(binding.id,bindings.isEmpty());publish()}
    }
    fun clear() {
        assertThread()
        // Detach all callbacks before publishing once; old queued callbacks become inert.
        val old=bindings.entries.map{it.key to it.value}
        if(old.isNotEmpty())SimFallbackBridge.clear()
        bindings.clear()
        for((call,binding) in old){
            binding.port.callbackReady=false
            binding.port.clearAccountSelection()
            try{call.unregisterCallback(binding.callback)}catch(_:Exception){}
        }
        registry.clear()
        handler.removeCallbacks(commandTimeout)
        mutable.value=emptyList()
        onChanged()
    }

    private fun isSelfManaged(call:Call):Boolean?=
        try{call.details.hasProperty(Call.Details.PROPERTY_SELF_MANAGED)}catch(_:Exception){null}

    private class AndroidPort(private val call:Call,private val handler:Handler,
                              private val accountLabel:(PhoneAccountHandle)->String?):ManagedCallPort {
        var callbackReady=false
        private val accounts=ManagedAccountChoices<PhoneAccountHandle>()
        private var selectionTimeout:Runnable?=null
        private fun cancelSelectionTimeout(){
            selectionTimeout?.let{handler.removeCallbacks(it)}
            selectionTimeout=null
        }
        fun clearAccountSelection(){cancelSelectionTimeout();accounts.clear()}
        private var timing=ManagedCallTiming()
        private var tonePlaying=false
        private val stop=Runnable{try{stopTone()}catch(_:Exception){}}
        @Suppress("DEPRECATION")
        override fun read(id:UUID):ManagedCallSnapshot {
            check(callbackReady){"Call callback unavailable"}
            val d=call.details
            if(d.hasProperty(Call.Details.PROPERTY_SELF_MANAGED)){
                clearAccountSelection()
                throw IllegalStateException("Call is not system managed")
            }
            val state=if(Build.VERSION.SDK_INT>=31)d.state else call.state
            val number=ManagedCallPrivacy.visibleNumber(
                d.handle?.takeIf{it.scheme=="tel"}?.schemeSpecificPart,
                d.handlePresentation==TelecomManager.PRESENTATION_ALLOWED)
            val currentPhase=phase(state)
            timing=timing.observe(currentPhase,SystemClock.elapsedRealtime())
            val endReason=if(currentPhase==ManagedCallPhase.DISCONNECTED)when(d.disconnectCause?.code){
                DisconnectCause.LOCAL->ManagedCallEndReason.LOCAL
                DisconnectCause.REMOTE->ManagedCallEndReason.REMOTE
                DisconnectCause.MISSED->ManagedCallEndReason.MISSED
                DisconnectCause.REJECTED->ManagedCallEndReason.REJECTED
                DisconnectCause.BUSY->ManagedCallEndReason.BUSY
                DisconnectCause.ERROR,DisconnectCause.RESTRICTED->ManagedCallEndReason.ERROR
                DisconnectCause.CANCELED->ManagedCallEndReason.CANCELED
                else->ManagedCallEndReason.UNKNOWN
            }else null
            val previousToken=accounts.pendingToken
            val choices=if(currentPhase==ManagedCallPhase.SELECT_ACCOUNT)
                accounts.update(offeredAccounts(),accountLabel)
            else {clearAccountSelection();emptyList()}
            if(previousToken!=accounts.pendingToken)cancelSelectionTimeout()
            val direction=if(Build.VERSION.SDK_INT>=29)when(d.callDirection){
                Call.Details.DIRECTION_INCOMING->ManagedCallDirection.INCOMING
                Call.Details.DIRECTION_OUTGOING->ManagedCallDirection.OUTGOING
                else->ManagedCallDirection.UNKNOWN
            }else ManagedCallDirection.UNKNOWN
            // Android's actual contact lookup, not a remote-supplied caller name.
            val contact=if(Build.VERSION.SDK_INT>=30 && number!=null)
                ManagedCallPrivacy.contactLabel(number,d.contactDisplayName) else null
            return ManagedCallSnapshot(id,currentPhase,number,
                d.can(Call.Details.CAPABILITY_HOLD),d.hasProperty(Call.Details.PROPERTY_CONFERENCE),choices,
                direction=direction,contactName=contact,timing=timing,endReason=endReason,
                hasParent=call.parent!=null,participantCount=call.children.size,
                canMergeConference=d.can(Call.Details.CAPABILITY_MERGE_CONFERENCE),
                canSwapConference=d.can(Call.Details.CAPABILITY_SWAP_CONFERENCE),
                canSeparateConference=d.can(Call.Details.CAPABILITY_SEPARATE_FROM_CONFERENCE),
                accountSelectionPending=accounts.pending)
        }
        @Suppress("DEPRECATION")
        private fun offeredAccounts():List<PhoneAccountHandle>{
            val extras=call.details.extras?:return emptyList()
            if(Build.VERSION.SDK_INT>=29){
                val suggested=extras.getParcelableArrayList<PhoneAccountSuggestion>(Call.EXTRA_SUGGESTED_PHONE_ACCOUNTS)
                if(suggested!=null)return suggested.map{it.phoneAccountHandle}
            }
            return extras.getParcelableArrayList<PhoneAccountHandle>(Call.AVAILABLE_PHONE_ACCOUNTS).orEmpty()
        }
        @Suppress("DEPRECATION")
        fun selectAccount(id:UUID,token:UUID,onTimeout:()->Unit):ManagedDispatch{
            if(!callbackReady)return ManagedDispatch.UNAVAILABLE
            val details=call.details
            val state=if(Build.VERSION.SDK_INT>=31)details.state else call.state
            if(state!=Call.STATE_SELECT_PHONE_ACCOUNT || details.hasProperty(Call.Details.PROPERTY_SELF_MANAGED)){
                clearAccountSelection();return ManagedDispatch.UNAVAILABLE
            }
            val previousToken=accounts.pendingToken
            val selected=accounts.consume(token,offeredAccounts())
            if(previousToken!=accounts.pendingToken)cancelSelectionTimeout()
            if(selected==null)return ManagedDispatch.STALE
            // Never change a default account, even if Telecom suggests one.
            val timeout=Runnable{
                if(accounts.pendingToken==token){
                    selectionTimeout=null
                    // Re-read the phase and offered accounts before allowing another selection.
                    val snapshot=runCatching{read(id)}.getOrNull()
                    if(snapshot?.phase==ManagedCallPhase.SELECT_ACCOUNT)accounts.retry(token)
                    else clearAccountSelection()
                    onTimeout()
                }
            }
            selectionTimeout=timeout
            if(!handler.postDelayed(timeout,5_000L)){
                cancelSelectionTimeout();accounts.retry(token)
                return ManagedDispatch.FAILED
            }
            return try{
                call.phoneAccountSelected(selected,false)
                ManagedDispatch.SENT
            }catch(_:RuntimeException){
                cancelSelectionTimeout();accounts.retry(token);ManagedDispatch.FAILED
            }
        }
        override fun perform(action:ManagedCallAction,digit:Char?) {
            check(callbackReady&&!call.details.hasProperty(Call.Details.PROPERTY_SELF_MANAGED))
            if(action!=ManagedCallAction.DTMF)stopTone()
            when(action) {
                ManagedCallAction.ANSWER -> call.answer(VideoProfile.STATE_AUDIO_ONLY)
                ManagedCallAction.REJECT -> call.reject(false,null)
                ManagedCallAction.HANG_UP -> call.disconnect()
                ManagedCallAction.HOLD -> call.hold()
                ManagedCallAction.RESUME -> call.unhold()
                ManagedCallAction.MERGE_CONFERENCE -> call.mergeConference()
                ManagedCallAction.SWAP_CONFERENCE -> call.swapConference()
                ManagedCallAction.SEPARATE_CONFERENCE -> call.splitFromConference()
                ManagedCallAction.DTMF -> {
                    stopTone()
                    call.playDtmfTone(requireNotNull(digit))
                    tonePlaying=true
                    if(!handler.postDelayed(stop,150L))stopTone()
                }
            }
        }
        override fun stopTone() {
            handler.removeCallbacks(stop)
            if(tonePlaying) {
                call.stopDtmfTone()
                tonePlaying=false
            }
        }
        private fun phase(state:Int):ManagedCallPhase=when(state) {
            Call.STATE_NEW -> ManagedCallPhase.NEW
            Call.STATE_SELECT_PHONE_ACCOUNT -> ManagedCallPhase.SELECT_ACCOUNT
            Call.STATE_CONNECTING -> ManagedCallPhase.CONNECTING
            Call.STATE_DIALING -> ManagedCallPhase.DIALING
            Call.STATE_RINGING -> ManagedCallPhase.RINGING
            Call.STATE_ACTIVE -> ManagedCallPhase.ACTIVE
            Call.STATE_HOLDING -> ManagedCallPhase.HOLDING
            Call.STATE_DISCONNECTING -> ManagedCallPhase.DISCONNECTING
            Call.STATE_DISCONNECTED -> ManagedCallPhase.DISCONNECTED
            else -> ManagedCallPhase.UNKNOWN
        }
    }
}
