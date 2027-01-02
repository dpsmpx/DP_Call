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

internal val simWindow = com.dpsmpx.dpcall.call.IncomingWindow(true, ManagedCallNotifications.INCOMING)

/** Android Telecom binds this service for system calls while DP Call holds the dialer role. */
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
    private var muteTimeout:Runnable?=null
    private var muteRequest=0L
    private var pendingAudioTarget:UUID?=null
    private fun cancelMuteTimeout(){
        muteTimeout?.let{routeHandler.removeCallbacks(it)}
        muteTimeout=null
    }
    private fun cancelRouteTimeout(){
        routeTimeout?.let{routeHandler.removeCallbacks(it)}
        routeTimeout=null
    }
    private fun settleAudio(next:ManagedAudioSnapshot){
        if(audio.pendingRouteId!=null&&next.pendingRouteId==null){
            cancelRouteTimeout()
            routeRequest++
        }
        if(audio.pendingMute!=null&&next.pendingMute==null){
            cancelMuteTimeout()
            muteRequest++
        }
        audio=next
        if(audio.pendingRouteId==null&&audio.pendingMute==null)pendingAudioTarget=null
        publishAudio()
    }
    private fun beginRoute(id:String):Long?{
        val token=owner?:return null
        val target=liveAudioTarget()?:return null
        val next=audio.beginRoute(id)?:return null
        val sequence=++routeRequest
        pendingAudioTarget=target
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
    private data class NotificationKey(val owner:UUID,val id:UUID,val phase:ManagedCallPhase,val pending:ManagedCallAction?)
    private val outgoingScreen = ManagedOutgoingScreen()
    private var lastNotification:NotificationKey?=null
    internal val adapter by lazy { ManagedTelecomAdapter(onChanged=::changed,accountLabel={handle->
        runCatching{getSystemService(TelecomManager::class.java)?.getPhoneAccount(handle)?.label?.toString()}.getOrNull()
    },onObserved={call,row,alone->SimFallbackBridge.observe(this,call,row,alone)}) }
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
        SimSound.revalidate(token)
        if(pendingAudioTarget!=null&&liveAudioTarget()!=pendingAudioTarget)
            settleAudio(audio.failPending().failMute())
        val calls=adapter.state.value
        val target=ManagedCallPresentation.target(calls)
        val key=target?.let{NotificationKey(token,it.id,it.phase,it.pendingCommand)}
        if(key!=lastNotification){
            try{
                // One Android notification ID is shared by active and waiting calls.
                // A distinct ring must be able to alert even while another call is ongoing.
                val previous = lastNotification
                val newRing = key?.phase == ManagedCallPhase.RINGING && (previous?.id != key.id ||
                    previous.owner != key.owner || previous.phase != ManagedCallPhase.RINGING)
                ManagedCallNotifications.publish(this, token, calls, newRing)
                lastNotification=key
            }catch(_:Exception){
                // Notification failure must not tear down the call or other bindings.
                lastNotification=null
            }
        }
        if (target?.phase == ManagedCallPhase.RINGING && target.pendingCommand == null) {
            val id = target.id
            simWindow.show(this, token to id, target.contactName?.takeIf { target.number != null },
                target.number, ManagedCallPresentation.waiting(target, calls),
                current = {
                    val live = ManagedCallPresentation.target(adapter.state.value)
                    hasRole() && ManagedCallUiBridge.owns(token) && live?.id == id &&
                        live.phase == ManagedCallPhase.RINGING && live.pendingCommand == null
                },
                answer = {
                    ManagedCallUiBridge.notificationAction(token, id, ManagedCallAction.ANSWER)
                    showCall(token, id, false)
                },
                decline = { ManagedCallUiBridge.notificationAction(token, id, ManagedCallAction.REJECT) },
                systemDialer = { showCall(token, id, false) })
        } else simWindow.reset()
        outgoingScreen.next(calls)?.let { showCall(token,it,false) }
    }

    private fun showCall(token:UUID,id:UUID,showDialpad:Boolean) {
        val state = ManagedCallUiBridge.state.value
        if (!hasRole() || !ManagedCallPresentation.screenAllowed(state.owner,state.calls,token,id)) return
        try {
            startActivity(ManagedCallNotifications.screenIntent(this,token,id,showDialpad))
        } catch (_: RuntimeException) {
            // OEM background launch restrictions must leave the call and its notification intact.
        }
    }

    override fun onBringToForeground(showDialpad:Boolean) {
        val token = owner ?: return
        val target = ManagedCallPresentation.target(adapter.state.value) ?: return
        showCall(token,target.id,showDialpad && target.commandAllowed(ManagedCallAction.DTMF))
    }

    override fun onCallAdded(call:Call) {
        super.onCallAdded(call)
        if(!hasRole()||runCatching{call.details.hasProperty(Call.Details.PROPERTY_SELF_MANAGED)}.getOrNull()==true)return
        if(owner==null) {
            val token=ManagedCallUiBridge.bind(adapter,::changeRoute,::changeMute,::hasRole)
            owner=token
            SimSound.bind(this, token) { id -> hasRole() && adapter.cellular(this,id) }
        }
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
    private fun liveAudioTarget():UUID?=
        if(!hasRole()||owner?.let(ManagedCallUiBridge::owns)!=true)null
        else ManagedCallPresentation.audioTarget(adapter.liveSnapshots(),CallManager.uiState.value.state==CallState.IDLE)
    private fun audioAllowed():Boolean=liveAudioTarget()!=null
    private fun invalidateChangedAudioTarget(){
        if(pendingAudioTarget!=null&&liveAudioTarget()!=pendingAudioTarget)
            settleAudio(audio.failPending().failMute())
    }

    @Suppress("DEPRECATION")
    private fun legacyAudio(state:CallAudioState){
        val routes=listOf(CallAudioState.ROUTE_EARPIECE to ManagedAudioKind.EARPIECE,
            CallAudioState.ROUTE_SPEAKER to ManagedAudioKind.SPEAKER,
            CallAudioState.ROUTE_WIRED_HEADSET to ManagedAudioKind.WIRED,
            CallAudioState.ROUTE_BLUETOOTH to ManagedAudioKind.BLUETOOTH)
        if(owner==null)return
        invalidateChangedAudioTarget()
        settleAudio(audio.observedRoute(state.route.toString()).observedAvailable(
            routes.filter{state.supportedRouteMask and it.first !=0}.map{ManagedAudioEndpoint(it.first.toString(),it.second)}
        ).observedMute(state.isMuted))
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
        if(owner==null)return
        invalidateChangedAudioTarget()
        endpoints=availableEndpoints.toList()
        settleAudio(audio.observedAvailable(endpoints.map(::endpoint)))
    }
    @RequiresApi(34)
    override fun onCallEndpointChanged(callEndpoint:CallEndpoint){
        super.onCallEndpointChanged(callEndpoint)
        if(owner==null)return
        invalidateChangedAudioTarget()
        settleAudio(audio.observedRoute(callEndpoint.identifier.toString()))
    }
    @RequiresApi(34)
    override fun onMuteStateChanged(isMuted:Boolean){
        super.onMuteStateChanged(isMuted)
        if(owner==null)return
        invalidateChangedAudioTarget()
        settleAudio(audio.observedMute(isMuted))
    }
    private fun changeMute(value:Boolean):ManagedDispatch{
        val token=owner?:return ManagedDispatch.STALE
        invalidateChangedAudioTarget()
        val target=liveAudioTarget()?:return ManagedDispatch.UNAVAILABLE
        if(Build.VERSION.SDK_INT<34){
            @Suppress("DEPRECATION")
            val current=try{callAudioState}catch(_:Exception){null}?:return ManagedDispatch.UNAVAILABLE
            legacyAudio(current)
        }
        val next=audio.beginMute(value)?:return ManagedDispatch.UNAVAILABLE
        val sequence=++muteRequest
        pendingAudioTarget=target
        audio=next
        val timeout=Runnable{
            if(owner==token&&ManagedCallUiBridge.owns(token)&&sequence==muteRequest)
                settleAudio(audio.failMute())
        }
        muteTimeout=timeout
        if(!routeHandler.postDelayed(timeout,5_000L)){
            settleAudio(audio.failMute());return ManagedDispatch.FAILED
        }
        publishAudio()
        return try{
            if(liveAudioTarget()!=target){settleAudio(audio.failMute());return ManagedDispatch.UNAVAILABLE}
            setMuted(value)
            ManagedDispatch.SENT
        }catch(_:Exception){settleAudio(audio.failMute());ManagedDispatch.FAILED}
    }
    @Suppress("DEPRECATION")
    private fun changeRoute(id:String):ManagedDispatch{
        invalidateChangedAudioTarget()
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
        if(!hasRole())SimFallbackBridge.clear()
        val token=owner
        owner=null
        if(token!=null) SimSound.release(this,token)
        if(token!=null && ManagedCallUiBridge.owns(token)){
            simWindow.reset()
            ManagedCallUiBridge.release(token)
            try{ManagedCallNotifications.cancel(this)}catch(_:Exception){}
        }
        cancelRouteTimeout()
        cancelMuteTimeout()
        muteRequest++
        pendingAudioTarget=null
        audio=ManagedAudioSnapshot()
        endpoints=emptyList()
        routeRequest++
        lastNotification=null
        outgoingScreen.clear()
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
