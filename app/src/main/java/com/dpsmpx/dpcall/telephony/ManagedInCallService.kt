// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.os.Build
import android.os.OutcomeReceiver
import android.os.Handler
import android.os.Looper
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
    private val routeHandler=Handler(Looper.getMainLooper())
    private var routeTimeout:Runnable?=null
    private fun cancelRouteTimeout(){
        routeTimeout?.let{routeHandler.removeCallbacks(it)}
        routeTimeout=null
    }
    private fun settleAudio(next:ManagedAudioSnapshot){
        if(audio.pendingRouteId!=null&&next.pendingRouteId==null){
            cancelRouteTimeout()
            routeRequest++
        }
        audio=next
        publishAudio()
    }
    private fun beginRoute(id:String):Long?{
        val token=owner?:return null
        val next=audio.beginRoute(id)?:return null
        val sequence=++routeRequest
        audio=next
        val timeout=Runnable{
            if(owner==token&&ManagedCallUiBridge.owns(token)&&sequence==routeRequest)
                settleAudio(audio.failPending())
        }
        routeTimeout=timeout
        if(!routeHandler.postDelayed(timeout,5_000L)){
            settleAudio(audio.failPending())
            return null
        }
        publishAudio()
        return sequence
    }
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
        if(audio.pendingRouteId!=null&&!audioAllowed())settleAudio(audio.failPending())
        val calls=adapter.state.value
        val target=ManagedCallPresentation.target(calls)
        val key=target?.let{token to (it.id to it.phase)}
        if(key!=lastNotification){
            try{
                ManagedCallNotifications.publish(this,token,calls)
                lastNotification=key
            }catch(_:Exception){
                // Notification failure must not tear down the call or other bindings.
                lastNotification=null
            }
        }
    }
    override fun onCallAdded(call:Call) {
        super.onCallAdded(call)
        if(!hasRole()||runCatching{call.details.hasProperty(Call.Details.PROPERTY_SELF_MANAGED)}.getOrNull()==true)return
        if(owner==null)owner=ManagedCallUiBridge.bind(adapter,::changeRoute,::changeMute,::hasRole)
        try{adapter.add(call)}catch(_:RuntimeException){
            // A failed platform callback registration must not leave an empty owner or crash Telecom UI.
            if(!adapter.hasBindings())release()
            return
        }
        if(owner==null)return
        if(Build.VERSION.SDK_INT<34){
            @Suppress("DEPRECATION")
            try{callAudioState?.let{legacyAudio(it)}}catch(_:Exception){settleAudio(ManagedAudioSnapshot())}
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
        ManagedCallPresentation.audioAllowed(adapter.liveSnapshots(),CallManager.uiState.value.state==CallState.IDLE)

    @Suppress("DEPRECATION")
    private fun legacyAudio(state:CallAudioState){
        val routes=listOf(CallAudioState.ROUTE_EARPIECE to ManagedAudioKind.EARPIECE,
            CallAudioState.ROUTE_SPEAKER to ManagedAudioKind.SPEAKER,
            CallAudioState.ROUTE_WIRED_HEADSET to ManagedAudioKind.WIRED,
            CallAudioState.ROUTE_BLUETOOTH to ManagedAudioKind.BLUETOOTH)
        settleAudio(audio.observedRoute(state.route.toString()).observedAvailable(
            routes.filter{state.supportedRouteMask and it.first !=0}.map{ManagedAudioEndpoint(it.first.toString(),it.second)}
        ).copy(muted=state.isMuted))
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
        settleAudio(audio.observedAvailable(endpoints.map(::endpoint)))
    }
    @RequiresApi(34)
    override fun onCallEndpointChanged(callEndpoint:CallEndpoint){
        super.onCallEndpointChanged(callEndpoint)
        settleAudio(audio.observedRoute(callEndpoint.identifier.toString()))
    }
    @RequiresApi(34)
    override fun onMuteStateChanged(isMuted:Boolean){
        super.onMuteStateChanged(isMuted)
        audio=audio.copy(muted=isMuted);publishAudio()
    }
    private fun changeMute(value:Boolean):ManagedDispatch{
        if(!audioAllowed() || audio.muted==null || audio.muted==value)return ManagedDispatch.UNAVAILABLE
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
                if(route !in listOf(CallAudioState.ROUTE_EARPIECE,CallAudioState.ROUTE_SPEAKER,
                        CallAudioState.ROUTE_WIRED_HEADSET,CallAudioState.ROUTE_BLUETOOTH)||
                    current.supportedRouteMask and route==0||current.route==route)return ManagedDispatch.UNAVAILABLE
                if(beginRoute(id)==null)return ManagedDispatch.FAILED
                setAudioRoute(route)
                ManagedDispatch.SENT
            }
        }catch(_:Exception){settleAudio(audio.failPending());ManagedDispatch.FAILED}
    }
    @RequiresApi(34)
    private fun requestEndpoint(id:String):ManagedDispatch{
        val token=owner?:return ManagedDispatch.STALE
        val target=endpoints.singleOrNull{it.identifier.toString()==id}?:return ManagedDispatch.UNAVAILABLE
        val sequence=beginRoute(id)?:return ManagedDispatch.FAILED
        requestCallEndpointChange(target,mainExecutor,object:OutcomeReceiver<Void,CallEndpointException>{
            override fun onResult(result:Void?){/* actual state is delivered by onCallEndpointChanged */}
            override fun onError(error:CallEndpointException){
                if(owner==token && ManagedCallUiBridge.owns(token) && sequence==routeRequest){
                    settleAudio(audio.failPending())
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
            try{ManagedCallNotifications.cancel(this)}catch(_:Exception){}
        }
        cancelRouteTimeout()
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
