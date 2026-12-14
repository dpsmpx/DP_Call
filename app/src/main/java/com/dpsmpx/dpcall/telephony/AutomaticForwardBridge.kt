// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.ServiceState
import android.telephony.TelephonyManager
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.call.CallUiState
import com.dpsmpx.dpcall.carrier.CarrierTransport
import com.dpsmpx.dpcall.webrtc.CallState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Main-thread only. One exact account/number, no durable authorization or chained fallback. */
internal object AutomaticForwardBridge {
    private val tracker=AutomaticForwardTracker<PhoneAccountHandle>()
    private val mutable=MutableStateFlow<AutomaticForwardTracker.Offer<PhoneAccountHandle>?>(null)
    val offer=mutable.asStateFlow()
    private val handler=Handler(Looper.getMainLooper())
    private val expiry=Runnable{clear()}
    fun clear(){handler.removeCallbacks(expiry);tracker.clear();mutable.value=null}
    @SuppressLint("MissingPermission")
    fun homeNetwork(context:Context,handle:PhoneAccountHandle):String?=runCatching{
        val phone=context.getSystemService(TelephonyManager::class.java)?.createForPhoneAccountHandle(handle)
            ?:return@runCatching null
        AutomaticForwardPolicy.homeNetwork(phone.networkOperator,phone.simOperator,phone.isNetworkRoaming,
            phone.serviceState?.state?.let{it==ServiceState.STATE_IN_SERVICE})
    }.getOrNull()
    fun accountMatches(context:Context,number:String,handle:PhoneAccountHandle,network:String):Boolean =
        PreDialSimAccounts.read(context,number).count{it.handle==handle}==1&&homeNetwork(context,handle)==network
    fun arm(row:PhoneContactCandidate,handle:PhoneAccountHandle,network:String){
        clear()
        val state=CallManager.uiState.value
        val peer=row.peerLink?:return
        if(!state.state.isActive||state.isIncoming||state.connectedAt!=0L||state.contactCode!=peer.code||
            state.routePeerCreatedAt!=peer.createdAt)return
        if(tracker.arm(row,handle,network,CallManager.generation,CallManager.callId,SystemClock.elapsedRealtime()))
            handler.postDelayed(expiry,AutomaticForwardPolicy.ATTEMPT_MS)
    }
    fun terminal(prev:CallUiState,technical:Boolean):AutomaticForwardTracker.Permit<PhoneAccountHandle>? {
        val peer=prev.routePeerCreatedAt?.let{PhonePeerLink(prev.contactCode,it)}
        handler.removeCallbacks(expiry)
        val p=tracker.terminal(CallManager.generation,CallManager.callId,peer,!prev.isIncoming,
            prev.state.isActive,prev.connectedAt,technical,SystemClock.elapsedRealtime())
        mutable.value=null
        return p
    }
    fun publish(p:AutomaticForwardTracker.Permit<PhoneAccountHandle>?){
        if(p==null)return
        val next=tracker.publish(p,CallManager.generation,SystemClock.elapsedRealtime())
        mutable.value=next
        if(next!=null)handler.postDelayed(expiry,AutomaticForwardPolicy.OFFER_MS)
    }
    fun reserve(expected:AutomaticForwardTracker.Offer<PhoneAccountHandle>)=
        tracker.reserve(expected,SystemClock.elapsedRealtime())
    private fun take(expected:AutomaticForwardTracker.Offer<PhoneAccountHandle>):Boolean{
        val ok=tracker.take(expected,SystemClock.elapsedRealtime())
        if(ok)clear()
        return ok
    }
    /** Called only after consuming a verified permit. Recheck actual Telecom idle, role,
     * account, non-emergency classification and home network immediately before placement. */
    @SuppressLint("MissingPermission")
    fun place(context:Context,expected:AutomaticForwardTracker.Offer<PhoneAccountHandle>,guard:()->Boolean):Boolean{
        val p=expected.permit
        if(!guard()||CallManager.generation!=expected.generation||!take(expected))return false
        val prefs=ContactRoutePreferences(context)
        val peer=p.row.peerLink?:return false
        if(!AutomaticForwardPolicy.eligible(prefs.autoForward(),prefs.forwardReasons().technical,true,
            prefs.effective(peer),ExperimentalDialer.isHeld(context),ExperimentalDialer.canCall(context),true,
            CallManager.uiState.value.state==CallState.FAILED&&!ManagedCallUiBridge.occupiesCallSession()&&
                !CarrierTransport.active&&SimFallbackBridge.idleTelecom(context),
            accountMatches(context,p.row.number,p.account,p.network)))return false
        return runCatching{
            val telecom=context.getSystemService(TelecomManager::class.java)?:return false
            if(!guard()||CallManager.generation!=expected.generation||!ExperimentalDialer.isHeld(context)||
                !ExperimentalDialer.canCall(context)||!SimFallbackBridge.idleTelecom(context))return false
            SimFallbackBridge.clear() // no automatic reverse arm, no retry chain
            telecom.placeCall(Uri.fromParts("tel",p.row.number,null),Bundle().apply{
                putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE,p.account)
            })
            true
        }.getOrDefault(false)
    }
}
