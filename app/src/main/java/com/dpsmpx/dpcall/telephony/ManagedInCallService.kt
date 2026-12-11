// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.os.Build
import android.os.OutcomeReceiver
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.InCallService
import android.telecom.TelecomManager
import androidx.annotation.RequiresApi
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.webrtc.CallState
import java.util.UUID

/** Registered only in the opt-in experimental dialer overlay; production remains isolated. */
class ManagedInCallService:InCallService() {
    private var owner:UUID?=null
    private var watchingRole=false
    private val roleReceiver=object:BroadcastReceiver(){
        override fun onReceive(context:Context?,intent:Intent?){if(!hasRole())release()}
    }
    override fun onCreate(){
        super.onCreate()
        ContextCompat.registerReceiver(this,roleReceiver,IntentFilter(TelecomManager.ACTION_DEFAULT_DIALER_CHANGED),ContextCompat.RECEIVER_EXPORTED)
        watchingRole=true
    }
    private var audio=ManagedAudioSnapshot()
    private var endpoints:List<CallEndpoint> = emptyList()
    private var routeRequest=0L
    private var lastNotification:Pair<UUID,Pair<UUID,ManagedCallPhase>>?=null
    internal val adapter by lazy { ManagedTelecomAdapter(onChanged=::changed,accountLabel={handle->
        runCatching{getSystemService(TelecomManager::class.java)?.getPhoneAccount(handle)?.label?.toString()}.getOrNull()
    }) }
    private fun hasRole():Boolean=ExperimentalDialer.isHeld(this)
    private fun changed(){
        val token=owner?:return
        if(!ManagedCallUiBridge.owns(token))return
        if(!hasRole()){
            release()
            return
        }
        if(!adapter.hasBindings()){
            release()
            return
        }
        ManagedCallUiBridge.publish(token)
        val calls=adapter.state.value
        val target=ManagedCallPresentation.target(calls)
        val key=target?.let{token to (it.id to it.phase)}
        if(key!=lastNotification){
            lastNotification=key
            ManagedCallNotifications.publish(this,token,calls)
        }
    }
    override fun onCallAdded(call:Call) {
        super.onCallAdded(call)
        if(call.details.hasProperty(Call.Details.PROPERTY_SELF_MANAGED)||!hasRole())return
        if(owner==null)owner=ManagedCallUiBridge.bind(adapter,::changeRoute,::changeMute,::hasRole)
        try{adapter.add(call)}catch(_:RuntimeException){
            // A failed platform callback registration must not leave an empty owner or crash Telecom UI.
            if(!adapter.hasBindings())release()
            return
        }
        if(owner==null)return
        if(Build.VERSION.SDK_INT<34){
            @Suppress("DEPRECATION")
            callAudioState?.let{legacyAudio(it)}
        }else publishAudio()
    }
    override fun onCallRemoved(call:Call) {
        try {
            adapter.remove(call)
            if(!adapter.hasBindings())release()
        } finally {super.onCallRemoved(call)}
    }
    private fun publishAudio(){owner?.let{ManagedCallUiBridge.publishAudio(it,audio)}}
    private fun audioAllowed():Boolean=hasRole() && owner?.let(ManagedCallUiBridge::owns)==true &&
        adapter.state.value.any{it.phase==ManagedCallPhase.ACTIVE||it.phase==ManagedCallPhase.DIALING||it.phase==ManagedCallPhase.CONNECTING} &&
        CallManager.uiState.value.state==CallState.IDLE

    @Suppress("DEPRECATION")
    private fun legacyAudio(state:CallAudioState){
        val routes=listOf(CallAudioState.ROUTE_EARPIECE to ManagedAudioKind.EARPIECE,
            CallAudioState.ROUTE_SPEAKER to ManagedAudioKind.SPEAKER,
            CallAudioState.ROUTE_WIRED_HEADSET to ManagedAudioKind.WIRED,
            CallAudioState.ROUTE_BLUETOOTH to ManagedAudioKind.BLUETOOTH)
        audio=ManagedAudioSnapshot(state.route.toString(),
            routes.filter{state.supportedRouteMask and it.first !=0}.map{ManagedAudioEndpoint(it.first.toString(),it.second)},
            state.isMuted)
        publishAudio()
    }
    @Suppress("DEPRECATION")
    override fun onCallAudioStateChanged(audioState:CallAudioState){
        super.onCallAudioStateChanged(audioState)
        if(Build.VERSION.SDK_INT<34)legacyAudio(audioState)
    }
    @RequiresApi(34)
    private fun endpoint(value:CallEndpoint)=ManagedAudioEndpoint(value.identifier.toString(),when(value.endpointType){
        CallEndpoint.TYPE_EARPIECE->ManagedAudioKind.EARPIECE
        CallEndpoint.TYPE_SPEAKER->ManagedAudioKind.SPEAKER
        CallEndpoint.TYPE_WIRED_HEADSET->ManagedAudioKind.WIRED
        CallEndpoint.TYPE_BLUETOOTH->ManagedAudioKind.BLUETOOTH
        CallEndpoint.TYPE_STREAMING->ManagedAudioKind.STREAMING
        else->ManagedAudioKind.UNKNOWN
    })
    @RequiresApi(34)
    override fun onAvailableCallEndpointsChanged(availableEndpoints:MutableList<CallEndpoint>){
        super.onAvailableCallEndpointsChanged(availableEndpoints)
        endpoints=availableEndpoints.toList()
        audio=audio.copy(available=endpoints.map(::endpoint),routeFailed=false)
        publishAudio()
    }
    @RequiresApi(34)
    override fun onCallEndpointChanged(callEndpoint:CallEndpoint){
        super.onCallEndpointChanged(callEndpoint)
        audio=audio.copy(currentId=callEndpoint.identifier.toString(),routeFailed=false)
        publishAudio()
    }
    @RequiresApi(34)
    override fun onMuteStateChanged(isMuted:Boolean){
        super.onMuteStateChanged(isMuted)
        audio=audio.copy(muted=isMuted);publishAudio()
    }
    private fun changeMute(value:Boolean):ManagedDispatch{
        if(!audioAllowed() || audio.muted==null)return ManagedDispatch.UNAVAILABLE
        return try{setMuted(value);ManagedDispatch.SENT}catch(_:Exception){ManagedDispatch.FAILED}
    }
    @Suppress("DEPRECATION")
    private fun changeRoute(id:String):ManagedDispatch{
        if(!audioAllowed() || !audio.permitsRoute(id))return ManagedDispatch.UNAVAILABLE
        return try{
            if(Build.VERSION.SDK_INT>=34)requestEndpoint(id)
            else{
                val route=id.toIntOrNull()?:return ManagedDispatch.INVALID
                val current=callAudioState?:return ManagedDispatch.UNAVAILABLE
                if(current.supportedRouteMask and route==0)return ManagedDispatch.UNAVAILABLE
                setAudioRoute(route)
                ManagedDispatch.SENT
            }
        }catch(_:Exception){ManagedDispatch.FAILED}
    }
    @RequiresApi(34)
    private fun requestEndpoint(id:String):ManagedDispatch{
        val token=owner?:return ManagedDispatch.STALE
        val target=endpoints.singleOrNull{it.identifier.toString()==id}?:return ManagedDispatch.UNAVAILABLE
        val sequence=++routeRequest
        audio=audio.copy(routeFailed=false);publishAudio()
        requestCallEndpointChange(target,mainExecutor,object:OutcomeReceiver<Void,CallEndpointException>{
            override fun onResult(result:Void?){/* actual state is delivered by onCallEndpointChanged */}
            override fun onError(error:CallEndpointException){
                if(owner==token && ManagedCallUiBridge.owns(token) && sequence==routeRequest){
                    audio=audio.copy(routeFailed=true);publishAudio()
                }
            }
        })
        return ManagedDispatch.SENT
    }
    private fun release(){
        val token=owner
        owner=null
        if(token!=null && ManagedCallUiBridge.owns(token)){
            ManagedCallUiBridge.release(token)
            ManagedCallNotifications.cancel(this)
        }
        audio=ManagedAudioSnapshot()
        endpoints=emptyList()
        routeRequest++
        lastNotification=null
        adapter.clear()
    }
    override fun onUnbind(intent:Intent?):Boolean{
        release()
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        try {release()}
        finally {
            if(watchingRole){unregisterReceiver(roleReceiver);watchingRole=false}
            super.onDestroy()
        }
    }
}
