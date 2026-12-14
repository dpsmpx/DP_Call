// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import android.telecom.PhoneAccountHandle
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.call.RelaySignaling
import com.dpsmpx.dpcall.carrier.CarrierTransport
import com.dpsmpx.dpcall.data.ContactsRepository
import com.dpsmpx.dpcall.domain.Contact
import com.dpsmpx.dpcall.telephony.*
import com.dpsmpx.dpcall.util.CodeValidator
import com.dpsmpx.dpcall.webrtc.CallState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Explicit P2P call with an independently approved, exact SIM contingency. */
@Composable
internal fun AutomaticForwardConsent(contact:Contact,rows:List<PhoneContactCandidate>,
    mode:ContactRoutePolicy.Mode,enabled:Boolean,onStarted:()->Unit,
    begin:()->Long?,owns:(Long)->Boolean,end:(Long)->Unit,canStartPeer:()->Boolean){
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val prefs=remember(context){ContactRoutePreferences(context)}
    val identity=remember(contact.code,contact.createdAt){PhonePeerLink(contact.code,contact.createdAt)}
    val epoch=rememberRouteEpoch(lifecycle)
    val opened=remember(identity){epoch.capture()}
    val scope=rememberCoroutineScope()
    var expanded by remember(identity){mutableStateOf(false)}
    var row by remember(identity,mode){mutableStateOf<PhoneContactCandidate?>(null)}
    var accounts by remember(row){mutableStateOf<List<PreDialSimAccounts.Offered>>(emptyList())}
    var handle by remember(row){mutableStateOf<PhoneAccountHandle?>(null)}
    var network by remember(row){mutableStateOf<String?>(null)}
    var accept by remember(row){mutableStateOf(false)}
    data class Target(val row:PhoneContactCandidate,val account:PhoneAccountHandle,val network:String)
    val consent=remember(identity,mode){RouteConsentSession<Target>()}
    var revision by remember(consent){mutableLongStateOf(consent.revision)}
    val renderedRevision=revision
    DisposableEffect(consent){onDispose{consent.invalidate()}}
    fun change():Boolean=enabled&&consent.change(renderedRevision).also{if(it){revision=consent.revision;accept=false}}
    var busy by remember(identity){mutableStateOf(false)}
    var failed by remember(identity){mutableStateOf(false)}
    val choices=ContactRoutePolicy.choices(identity,mode,rows,true,true,true)
        .filter{it.transport==ContactRoutePolicy.Transport.SIM}.mapNotNull{choice->
            rows.singleOrNull{it.number==choice.number&&it.peerLink==identity}
        }
    if(!prefs.autoForward()||!prefs.forwardReasons().technical||!ExperimentalDialer.isHeld(context)||
        !AutomaticForwardPolicy.permits(mode)||choices.isEmpty())return
    fun current():Boolean=canStartPeer()&&epoch.valid(opened)&&RouteForeground.isAllowed(context,lifecycle)&&
        CallManager.uiState.value.state==CallState.IDLE&&!ManagedCallUiBridge.occupiesCallSession()&&
        !CarrierTransport.active&&SimFallbackBridge.idleTelecom(context)&&RelaySignaling.status.value.online&&
        CallManager.hasMicPermission()
    OutlinedButton(enabled=enabled&&!busy,onClick={if(change())expanded=!expanded},modifier=Modifier.fillMaxWidth()){
        Text(stringResource(R.string.auto_forward_prepare))
    }
    if(!expanded)return
    Text(stringResource(R.string.auto_forward_notice),style=MaterialTheme.typography.bodySmall)
    for(candidate in choices)Row{
        RadioButton(selected=row==candidate,enabled=enabled&&!busy,onClick={
            if(change()){row=candidate;accounts=emptyList();handle=null;network=null;failed=false}
        })
        Text(candidate.number,modifier=Modifier.padding(top=12.dp))
    }
    val selectedRow=row
    if(selectedRow!=null){
        OutlinedButton(enabled=enabled&&!busy,onClick={
            if(change()){
                accounts=if(current())PreDialSimAccounts.read(context,selectedRow.number) else emptyList()
                handle=null;network=null;failed=accounts.isEmpty()
            }
        }){Text(stringResource(R.string.predial_sim_refresh))}
        accounts.forEachIndexed{index,account->
            Row{
                RadioButton(selected=handle==account.handle,enabled=enabled&&!busy,onClick={
                    if(change()){
                        handle=account.handle;network=AutomaticForwardBridge.homeNetwork(context,account.handle)
                        failed=network==null
                    }
                })
                Text(stringResource(R.string.predial_sim_account,index+1,
                    account.label.orEmpty().filterNot{it.isISOControl()||Character.getType(it)==Character.FORMAT.toInt()}.take(120)),
                    modifier=Modifier.padding(top=12.dp))
            }
        }
        if(handle!=null&&network==null)Text(stringResource(R.string.auto_forward_network_required),color=MaterialTheme.colorScheme.error)
        if(handle!=null&&network!=null)Row{
            Checkbox(checked=accept,enabled=enabled&&!busy,onCheckedChange={checked->
                val h=handle;val n=network
                if(enabled&&!busy&&current()&&h!=null&&n!=null&&consent.approve(renderedRevision,
                    if(checked)Target(selectedRow,h,n) else null)){
                    revision=consent.revision;accept=checked
                }
            })
            Text(stringResource(R.string.auto_forward_consent),modifier=Modifier.padding(top=10.dp))
        }
    }
    Button(enabled=enabled&&!busy&&accept&&selectedRow!=null&&handle!=null&&network!=null,onClick={
        val chosen=selectedRow?:return@Button
        val chosenHandle=handle?:return@Button
        val chosenNetwork=network?:return@Button
        if(!enabled||busy||!current())return@Button
        val ticket=begin()?:return@Button
        if(!consent.claim(renderedRevision,Target(chosen,chosenHandle,chosenNetwork))){end(ticket);return@Button}
        val generation=CallManager.generation
        busy=true;failed=false
        scope.launch{
            try{
                val freshRows=PhoneContactsRepository(context).list()
                val peer=ContactsRepository(context.applicationContext).getAllStrict()
                    .filter{it.code.equals(identity.code,ignoreCase=true)}.singleOrNull()
                val ok=owns(ticket)&&consent.current(renderedRevision)&&peer!=null&&peer.code==identity.code&&peer.createdAt==identity.createdAt&&
                    CodeValidator.isValid(peer.code)&&chosen.peerLink==identity&&
                    ContactSimPolicy.allowed(chosen,freshRows,listOf(identity),prefs.effective(identity),current(),true)&&
                    generation==CallManager.generation&&AutomaticForwardPolicy.eligible(prefs.autoForward(),
                        prefs.forwardReasons().technical,accept,prefs.effective(identity),ExperimentalDialer.isHeld(context),
                        ExperimentalDialer.canCall(context),current(),true,
                        AutomaticForwardBridge.accountMatches(context,chosen.number,chosenHandle,chosenNetwork))
                if(ok&&peer!=null){
                    CallManager.startOutgoing(peer.name,peer.code)
                    if(CallManager.generation==generation+1)AutomaticForwardBridge.arm(chosen,chosenHandle,chosenNetwork)
                    onStarted()
                }else failed=true
            }catch(e:CancellationException){throw e}
            catch(_:Exception){failed=true}
            finally{busy=false;accept=false;consent.invalidate();revision=consent.revision;end(ticket)}
        }
    },modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.auto_forward_start))}
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(failed)Text(stringResource(R.string.auto_forward_unavailable),color=MaterialTheme.colorScheme.error)
}
