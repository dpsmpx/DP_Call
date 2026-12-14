// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.SimFallbackTracker
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.carrier.CarrierTransport
import com.dpsmpx.dpcall.data.ContactsRepository
import com.dpsmpx.dpcall.domain.Contact
import com.dpsmpx.dpcall.telephony.*
import com.dpsmpx.dpcall.webrtc.CallState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Explicit suggestion only, after Telecom removal, never calls a peer itself. */
@Composable
internal fun ReverseFallbackOffer(onChoose:(Contact)->Unit){
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val epoch=rememberRouteEpoch(lifecycle)
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val offer by SimFallbackBridge.offer.collectAsStateWithLifecycle()
    val managed by ManagedCallUiBridge.state.collectAsStateWithLifecycle()
    val call by CallManager.uiState.collectAsStateWithLifecycle()
    val prefs=remember(context){ContactRoutePreferences(context)}
    val scope=rememberCoroutineScope()
    var busy by remember(offer){mutableStateOf(false)}
    val current=offer?:return
    fun eligible():Boolean=ExperimentalDialer.isHeld(context)&&prefs.reverseReasons().permits(current.cause)&&
        CallManager.generation==current.attempt.generation&&CallManager.uiState.value.state==CallState.IDLE&&
        !ManagedCallUiBridge.occupiesCallSession()&&!CarrierTransport.active&&
        RouteForeground.isAllowed(context,lifecycle)&&SimFallbackBridge.idleTelecom(context)&&
        SimFallbackTracker.permits(prefs.effective(current.attempt.peer))
    if(!lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)||managed.owner!=null||
        call.state!=CallState.IDLE||!eligible())return
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
        Text(stringResource(if(current.cause==com.dpsmpx.dpcall.archive.FallbackCause.BUSY) R.string.reverse_fallback_busy_notice else R.string.reverse_fallback_notice),style=MaterialTheme.typography.bodySmall)
        OutlinedButton(enabled=!busy,modifier=Modifier.fillMaxWidth(),onClick={
            if(!busy&&eligible()){
                val expectedEpoch=epoch.capture()
                busy=true
                scope.launch{
                    try{
                        val rows=PhoneContactsRepository(context).list()
                        val peer=ContactsRepository(context.applicationContext).getAllStrict()
                            .filter{it.code.equals(current.attempt.peer.code,ignoreCase=true)}.singleOrNull()
                        val exact=peer!=null&&peer.code==current.attempt.peer.code&&peer.createdAt==current.attempt.peer.createdAt&&
                            SimFallbackTracker.linkedPeer(current.attempt.number,rows)==current.attempt.peer
                        if(exact&&peer!=null&&epoch.valid(expectedEpoch)&&eligible()&&SimFallbackBridge.take(current))
                            onChoose(peer)
                        else SimFallbackBridge.take(current)
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){SimFallbackBridge.take(current)}
                    finally{busy=false}
                }
            }
        }){Text(stringResource(R.string.reverse_fallback_choose))}
        TextButton(onClick={SimFallbackBridge.take(current)}){Text(stringResource(R.string.cancel))}
    }
}
