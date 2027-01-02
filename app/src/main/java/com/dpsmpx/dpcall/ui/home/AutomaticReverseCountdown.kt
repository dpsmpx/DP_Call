// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import com.dpsmpx.dpcall.ui.components.DpDialog
import android.os.SystemClock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.AutomaticReversePolicy
import com.dpsmpx.dpcall.archive.SimFallbackTracker
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.call.RelaySignaling
import com.dpsmpx.dpcall.carrier.CarrierTransport
import com.dpsmpx.dpcall.data.ContactsRepository
import com.dpsmpx.dpcall.telephony.*
import com.dpsmpx.dpcall.util.CodeValidator
import com.dpsmpx.dpcall.webrtc.CallState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** No service/background retry. One visible, cancellable countdown; no rearming after disposal. */
@Composable
internal fun AutomaticReverseCountdown(offer:SimFallbackTracker.Offer?,allow:Boolean,canStartPeer:()->Boolean={true}){
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val epoch=rememberRouteEpoch(lifecycle)
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val prefs=remember(context){ContactRoutePreferences(context)}
    val latestAllow by rememberUpdatedState(allow)
    val latestCanStart by rememberUpdatedState(canStartPeer)
    val current=offer?:return
    var remaining by remember(current){mutableStateOf<Int?>(null)}
    fun eligible(expectedEpoch:Long):Boolean=latestAllow&&latestCanStart()&&SimFallbackBridge.offer.value==current&&
        AutomaticReversePolicy.canContinue(current,SystemClock.elapsedRealtime(),prefs.autoReverse(),
            prefs.reverseReasons().technical,prefs.effective(current.attempt.peer),ExperimentalDialer.isHeld(context),
            CallManager.generation==current.attempt.generation&&CallManager.uiState.value.state==CallState.IDLE&&
                !ManagedCallUiBridge.occupiesCallSession()&&!CarrierTransport.active&&SimFallbackBridge.idleTelecom(context),
            RouteForeground.isAllowed(context,lifecycle),epoch.valid(expectedEpoch),
            CodeValidator.isValid(current.attempt.peer.code),RelaySignaling.status.value.online,CallManager.hasMicPermission())
    LaunchedEffect(current,allow,lifecycleState){
        val expectedEpoch=epoch.capture()
        if(!eligible(expectedEpoch)||!SimFallbackBridge.beginAutomatic(current))return@LaunchedEffect
        try{
            for(seconds in AutomaticReversePolicy.COUNTDOWN_SECONDS downTo 1){
                if(!eligible(expectedEpoch))return@LaunchedEffect
                remaining=seconds
                delay(1000L)
            }
            if(!eligible(expectedEpoch))return@LaunchedEffect
            val rows=PhoneContactsRepository(context).list()
            val peer=ContactsRepository(context.applicationContext).getAllStrict()
                .filter{it.code.equals(current.attempt.peer.code,ignoreCase=true)}.singleOrNull()
            if(peer!=null&&peer.code==current.attempt.peer.code&&peer.createdAt==current.attempt.peer.createdAt&&
                SimFallbackTracker.linkedPeer(current.attempt.number,rows)==current.attempt.peer&&eligible(expectedEpoch)&&
                SimFallbackBridge.takeAutomatic(current)){
                // Main-thread synchronous dispatch after all fresh checks; token already consumed.
                CallManager.startOutgoing(peer.name,peer.code)
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){/* Leave manual suggestion; automatic reservation is never rearmed. */}
        finally{remaining=null}
    }
    remaining?.let{seconds->
        DpDialog(onDismissRequest={SimFallbackBridge.take(current);remaining=null},
            title={Text(stringResource(R.string.auto_reverse_title))},
            text={Text(stringResource(R.string.auto_reverse_countdown,seconds))},
            confirmButton={TextButton(onClick={SimFallbackBridge.take(current);remaining=null}){
                Text(stringResource(R.string.cancel))
            }})
    }
}
