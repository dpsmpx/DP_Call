// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.Call
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.carrier.CarrierTransport
import com.dpsmpx.dpcall.webrtc.CallState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** No persistence, notification, network request or automatic call. */
internal object SimFallbackBridge{
    const val TOKEN="com.dpsmpx.dpcall.extra.SIM_ATTEMPT"
    private val tracker=SimFallbackTracker()
    private val mutable=MutableStateFlow<SimFallbackTracker.Offer?>(null)
    val offer=mutable.asStateFlow()
    private val handler=Handler(Looper.getMainLooper())
    private val expire=Runnable{clear()}
    private fun sync(){mutable.value=tracker.offer}
    fun clear(){handler.removeCallbacks(expire);tracker.clear();sync()}
    @SuppressLint("MissingPermission")
    private fun nonEmergency(context:Context,number:String):Boolean=
        Build.VERSION.SDK_INT>=29&&runCatching{
            context.getSystemService(TelephonyManager::class.java)?.isEmergencyNumber(number)==false
        }.getOrDefault(false)
    @SuppressLint("MissingPermission")
    fun idleTelecom(context:Context):Boolean=runCatching{
        context.getSystemService(TelecomManager::class.java)?.isInCall==false
    }.getOrDefault(false)
    fun arm(context:Context,number:String,peer:PhonePeerLink?,automaticConsent:Boolean=false):UUID?{
        clear()
        if(peer==null||!ExperimentalDialer.isHeld(context)||!ContactRoutePreferences(context).reverseReasons().any()||
            !SimFallbackTracker.permits(ContactRoutePreferences(context).effective(peer))||
            CallManager.uiState.value.state!=CallState.IDLE||CarrierTransport.active||
            ManagedCallUiBridge.occupiesCallSession()||!idleTelecom(context)||!nonEmergency(context,number))return null
        val prefs=ContactRoutePreferences(context)
        val reasons=prefs.reverseReasons()
        val automatic=automaticConsent&&AutomaticReversePolicy.consentAvailable(prefs.autoReverse(),reasons.technical,peer,prefs.effective(peer))
        return tracker.arm(number,peer,CallManager.generation,SystemClock.elapsedRealtime(),UUID.randomUUID(),reasons,automatic)?.token
    }
    @SuppressLint("MissingPermission")
    fun observe(context:Context,call:Call,row:ManagedCallSnapshot,alone:Boolean){
        handler.removeCallbacks(expire)
        try{
            val d=call.details
            val extras=d.intentExtras
            val direct=extras?.getString(TOKEN)
            val nested=extras?.getBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS)?.getString(TOKEN)
            val token=if(direct!=null&&nested!=null&&direct!=nested)null
                else (direct?:nested)?.let{runCatching{UUID.fromString(it)}.getOrNull()}
            val account=d.accountHandle?.let{context.getSystemService(TelecomManager::class.java)?.getPhoneAccount(it)}
            val sim=account?.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION)==true
            tracker.observe(row.id,token,row.number,row.phase,row.direction==ManagedCallDirection.OUTGOING,sim,
                d.connectTimeMillis==0L&&row.timing.startedAtMs==null,
                !row.conference&&!row.hasParent&&row.participantCount==0&&
                    !d.hasProperty(Call.Details.PROPERTY_SELF_MANAGED)&&ExperimentalDialer.isHeld(context)&&
                    row.number?.let{nonEmergency(context,it)}==true,
                FallbackCausePolicy.sim(d.disconnectCause?.code==DisconnectCause.ERROR,d.disconnectCause?.code==DisconnectCause.BUSY),
                alone,SystemClock.elapsedRealtime(),ContactRoutePreferences(context).reverseReasons())
        }catch(_:RuntimeException){tracker.clear()}
        sync()
    }
    fun removed(id:UUID,alone:Boolean){
        val result=tracker.removed(id,alone,SystemClock.elapsedRealtime())
        sync();handler.removeCallbacks(expire)
        if(result!=null)handler.postDelayed(expire,60_000L)
    }
    fun beginAutomatic(expected:SimFallbackTracker.Offer):Boolean=
        tracker.beginAutomatic(expected,SystemClock.elapsedRealtime())
    fun takeAutomatic(expected:SimFallbackTracker.Offer):Boolean{
        val result=tracker.takeAutomatic(expected,SystemClock.elapsedRealtime())
        sync();if(result)handler.removeCallbacks(expire);return result
    }
    fun take(expected:SimFallbackTracker.Offer):Boolean{
        val result=tracker.take(expected,SystemClock.elapsedRealtime())
        sync();if(result)handler.removeCallbacks(expire);return result
    }
}
