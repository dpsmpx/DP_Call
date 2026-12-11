// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import com.dpsmpx.dpcall.archive.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.IdentityHashMap
import java.util.UUID

/** Adapter for a future InCallService. No role request or service registration here.
 * Keeps only live managed call state; never logs numbers or persists call data.
 * All callbacks, commands and teardown occur on the main looper. */
internal class ManagedTelecomAdapter(private val handler:Handler=Handler(Looper.getMainLooper()),
                                     private val onChanged:()->Unit={}) {
    private val registry=ManagedCallRegistry()
    private data class Binding(val id:UUID,val callback:Call.Callback)
    private val bindings=IdentityHashMap<Call,Binding>()
    private val mutable=MutableStateFlow<List<ManagedCallSnapshot>>(emptyList())
    val state:StateFlow<List<ManagedCallSnapshot>> = mutable.asStateFlow()
    private fun assertThread(){check(Looper.myLooper()==handler.looper)}
    private fun publish(){mutable.value=registry.snapshots();onChanged()}

    fun add(call:Call) {
        assertThread()
        if(bindings.containsKey(call))return
        // Self-managed P2P calls have their own TelecomBridge and UI.
        if(call.details.hasProperty(Call.Details.PROPERTY_SELF_MANAGED))return
        val id=registry.attach(AndroidPort(call,handler))
        val callback=object:Call.Callback(){
            override fun onStateChanged(call:Call,state:Int){changed(call)}
            override fun onDetailsChanged(call:Call,details:Call.Details){changed(call)}
            override fun onCallDestroyed(call:Call){remove(call)}
        }
        bindings[call]=Binding(id,callback)
        try {
            call.registerCallback(callback,handler)
        } catch(e:Exception) {
            bindings.remove(call);registry.detach(id);throw e
        }
        publish()
    }
    private fun changed(call:Call) {
        assertThread()
        val binding=bindings[call] ?: return
        if(call.details.hasProperty(Call.Details.PROPERTY_SELF_MANAGED)){remove(call);return}
        registry.refresh(binding.id)
        publish()
    }
    fun dispatch(id:UUID,action:ManagedCallAction,digit:Char?=null):ManagedDispatch {
        assertThread()
        val result=registry.dispatch(id,action,digit)
        publish()
        return result
    }
    fun remove(call:Call) {
        assertThread()
        val binding=bindings.remove(call) ?: return
        try {call.unregisterCallback(binding.callback)}
        finally {registry.detach(binding.id);publish()}
    }
    fun clear() {
        assertThread()
        for(call in bindings.keys.toList())runCatching{remove(call)}
        registry.clear()
        mutable.value=emptyList()
        onChanged()
    }

    private class AndroidPort(private val call:Call,private val handler:Handler):ManagedCallPort {
        private var tonePlaying=false
        private val stop=Runnable{stopTone()}
        @Suppress("DEPRECATION")
        override fun read(id:UUID):ManagedCallSnapshot {
            val d=call.details
            val state=if(Build.VERSION.SDK_INT>=31)d.state else call.state
            val number=ManagedCallPrivacy.visibleNumber(
                d.handle?.takeIf{it.scheme=="tel"}?.schemeSpecificPart,
                d.handlePresentation==TelecomManager.PRESENTATION_ALLOWED)
            return ManagedCallSnapshot(id,phase(state),number,
                d.can(Call.Details.CAPABILITY_HOLD),d.hasProperty(Call.Details.PROPERTY_CONFERENCE))
        }
        override fun perform(action:ManagedCallAction,digit:Char?) {
            if(action!=ManagedCallAction.DTMF)stopTone()
            when(action) {
                ManagedCallAction.ANSWER -> call.answer(VideoProfile.STATE_AUDIO_ONLY)
                ManagedCallAction.REJECT -> call.reject(false,null)
                ManagedCallAction.HANG_UP -> call.disconnect()
                ManagedCallAction.HOLD -> call.hold()
                ManagedCallAction.RESUME -> call.unhold()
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
                tonePlaying=false
                call.stopDtmfTone()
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
