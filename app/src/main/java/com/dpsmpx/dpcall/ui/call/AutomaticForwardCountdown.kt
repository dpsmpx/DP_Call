// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.call

import com.dpsmpx.dpcall.ui.components.DpDialog
import android.os.SystemClock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.call.CallUiState
import com.dpsmpx.dpcall.carrier.CarrierTransport
import com.dpsmpx.dpcall.data.ContactsRepository
import com.dpsmpx.dpcall.telephony.*
import com.dpsmpx.dpcall.webrtc.CallState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Only the terminal call screen may consume the one-shot permit. */
@Composable
internal fun AutomaticForwardCountdown(state:CallUiState,manualOpen:Boolean){
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val epoch=rememberRouteEpoch(lifecycle)
    val prefs=remember(context){ContactRoutePreferences(context)}
    val offer by AutomaticForwardBridge.offer.collectAsStateWithLifecycle()
    val current=offer?:return
    val p=current.permit
    val identity=p.row.peerLink?:return
    var remaining by remember(current){mutableStateOf<Int?>(null)}
    val manual by rememberUpdatedState(manualOpen)
    fun eligible(expectedEpoch:Long,requireIdle:Boolean,requireOffer:Boolean=true):Boolean =
        !manual&&(!requireOffer||AutomaticForwardBridge.offer.value===current)&&CallManager.uiState.value===state&&
            CallManager.generation==current.generation&&state.state==CallState.FAILED&&
            state.fallbackCause==FallbackCause.TECHNICAL&&state.fallbackPeerCreatedAt==identity.createdAt&&
            state.contactCode==identity.code&&SystemClock.elapsedRealtime()<current.expires&&
            epoch.valid(expectedEpoch)&&AutomaticForwardPolicy.eligible(prefs.autoForward(),prefs.forwardReasons().technical,
                true,prefs.effective(identity),ExperimentalDialer.isHeld(context),ExperimentalDialer.canCall(context),
                RouteForeground.isAllowed(context,lifecycle),
                !CarrierTransport.active&&!ManagedCallUiBridge.occupiesCallSession()&&
                    (!requireIdle||SimFallbackBridge.idleTelecom(context)),
                AutomaticForwardBridge.accountMatches(context,p.row.number,p.account,p.network))
    LaunchedEffect(current,state,manualOpen){
        val expectedEpoch=epoch.capture()
        if(!eligible(expectedEpoch,false)||!AutomaticForwardBridge.reserve(current))return@LaunchedEffect
        try{
            // Allow Telecom to finish releasing the original self-managed connection.
            repeat(4){
                if(!eligible(expectedEpoch,false))return@LaunchedEffect
                if(!SimFallbackBridge.idleTelecom(context))delay(500L)
            }
            if(!eligible(expectedEpoch,true))return@LaunchedEffect
            for(seconds in AutomaticForwardPolicy.COUNTDOWN_SECONDS downTo 1){
                if(!eligible(expectedEpoch,true))return@LaunchedEffect
                remaining=seconds;delay(1000L)
            }
            val rows=PhoneContactsRepository(context).list()
            val identities=ContactsRepository(context.applicationContext).getAllStrict().map{PhonePeerLink(it.code,it.createdAt)}
            if(eligible(expectedEpoch,true)&&ContactSimPolicy.allowed(p.row,rows,identities,
                prefs.effective(identity),true,true)){
                if(AutomaticForwardBridge.place(context,current){eligible(expectedEpoch,true,false)})CallManager.dismiss()
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){/* No automatic retry after an exception. Manual chooser remains. */}
        finally{remaining=null;if(AutomaticForwardBridge.offer.value===current)AutomaticForwardBridge.clear()}
    }
    remaining?.let{seconds->
        DpDialog(onDismissRequest={AutomaticForwardBridge.clear();remaining=null},
            title={Text(stringResource(R.string.auto_forward_title))},
            text={Text(stringResource(R.string.auto_forward_countdown,p.row.number,seconds))},
            confirmButton={TextButton(onClick={AutomaticForwardBridge.clear();remaining=null}){
                Text(stringResource(R.string.cancel))
            }})
    }
}
