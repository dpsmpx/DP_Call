// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import androidx.compose.foundation.layout.*
import android.Manifest
import android.app.KeyguardManager
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.DialInput
import com.dpsmpx.dpcall.archive.DialActionPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.webrtc.CallState
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Deliberately local transient state; system dialer asks for the final call action. */
@Composable
internal fun SimDialDialog(initial:String="",onDismiss:()->Unit) {
    val context=LocalContext.current
    val call by CallManager.uiState.collectAsStateWithLifecycle()
    var input by remember(initial){mutableStateOf(initial.take(DialInput.MAX_LENGTH+1))}
    var failed by remember{mutableStateOf(false)}
    var confirmedCode by remember{mutableStateOf<String?>(null)}
    var permissionPending by remember{mutableStateOf(false)}
    var dispatched by remember{mutableStateOf(false)}
    var managed by remember{mutableStateOf(ExperimentalDialer.isHeld(context))}
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle,context){
        val observer=LifecycleEventObserver{_,event->
            if(event==Lifecycle.Event.ON_PAUSE||event==Lifecycle.Event.ON_STOP)confirmedCode=null
            if(event==Lifecycle.Event.ON_RESUME){
                val current=ExperimentalDialer.isHeld(context)
                if(current!=managed)confirmedCode=null
                managed=current
            }
        }
        lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer)}
    }
    val destination=remember(input){DialInput.parse(input)}
    val confirmed=destination?.value==confirmedCode&&confirmedCode!=null
    // Telecom arbitrates calls, including emergencies, in default-dialer mode.
    // The handoff-only mode keeps its existing P2P busy gate.
    val available=managed||call.state==CallState.IDLE
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        permissionPending=false;failed=!granted
        // A permission result is never a fresh service-code confirmation.
        confirmedCode=null
        val current=ExperimentalDialer.isHeld(context)
        if(current!=managed)confirmedCode=null
        managed=current
    }
    fun foreground():Boolean=runCatching{
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)&&
            context.getSystemService(PowerManager::class.java)?.isInteractive==true&&
            context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==false
    }.getOrDefault(false)
    val editing=!permissionPending&&!dispatched
    fun open() {
        val liveManaged=ExperimentalDialer.isHeld(context)
        val action=DialActionPolicy.action(input,confirmedCode,managed,liveManaged,
            CallManager.uiState.value.state==CallState.IDLE,ExperimentalDialer.canCall(context),permissionPending,foreground(),dispatched)
        if(managed!=liveManaged)confirmedCode=null
        managed=liveManaged
        when(action){
            DialActionPolicy.Action.REQUEST_PERMISSION->{
                permissionPending=true
                confirmedCode=null
                runCatching{permission.launch(Manifest.permission.CALL_PHONE)}
                    .onFailure{permissionPending=false;failed=true}
            }
            DialActionPolicy.Action.PLACE->{
                dispatched=true
                val code=confirmedCode
                confirmedCode=null
                if(foreground()&&ExperimentalDialer.place(context,input,code))onDismiss()
                else {dispatched=false;failed=true}
            }
            DialActionPolicy.Action.HANDOFF->{
                // Never convert a stale handoff tap into a direct call, or vice versa.
                dispatched=true
                confirmedCode=null
                if(foreground()&&!ExperimentalDialer.isHeld(context)&&CallManager.uiState.value.state==CallState.IDLE&&
                    SystemDialer.handoff(context,input))onDismiss()
                else {dispatched=false;failed=true}
            }
            DialActionPolicy.Action.BLOCKED->failed=true
        }
    }
    AlertDialog(onDismissRequest=onDismiss,title={Text(stringResource(R.string.sim_dial_title))},
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(stringResource(if(managed)R.string.experimental_dial_notice else R.string.sim_dial_notice),style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(input,{input=it.take(DialInput.MAX_LENGTH+1);failed=false;confirmedCode=null},
                    enabled=editing,singleLine=true,modifier=Modifier.fillMaxWidth(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),
                    label={Text(stringResource(R.string.sim_dial_number))},isError=input.isNotBlank()&&destination==null)
                for(row in listOf("123","456","789","*0#")) Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    for(c in row) OutlinedButton(onClick={
                        if(input.length<DialInput.MAX_LENGTH)input+=c
                        failed=false;confirmedCode=null
                    },modifier=Modifier.weight(1f),enabled=editing){Text(c.toString())}
                }
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick={if(input.isEmpty())input="+";confirmedCode=null},modifier=Modifier.weight(1f),enabled=editing&&input.isEmpty()){Text("+")}
                    TextButton(onClick={input=input.dropLast(1);failed=false;confirmedCode=null},modifier=Modifier.weight(1f),enabled=editing&&input.isNotEmpty()){Text("⌫")}
                    TextButton(onClick={input="";failed=false;confirmedCode=null},modifier=Modifier.weight(1f),enabled=editing){Text(stringResource(R.string.sim_dial_clear))}
                }
                if(destination?.kind==DialInput.Kind.SERVICE_CODE) {
                    Row {
                        Checkbox(checked=confirmed,enabled=editing,onCheckedChange={confirmedCode=if(it&&foreground())destination.value else null})
                        Text(stringResource(R.string.sim_dial_service_confirm),modifier=Modifier.padding(top=10.dp))
                    }
                }
                if(permissionPending)Text(stringResource(R.string.dial_permission_pending),style=MaterialTheme.typography.bodySmall)
                if(!available)Text(stringResource(R.string.finish_current_call),color=MaterialTheme.colorScheme.error)
                if(failed)Text(stringResource(R.string.sim_dial_error),color=MaterialTheme.colorScheme.error)
            }
        },
        confirmButton={TextButton(enabled=editing&&available&&destination!=null&&(destination.kind!=DialInput.Kind.SERVICE_CODE||confirmed),onClick=::open){
            Text(stringResource(if(managed)R.string.experimental_dial_call else R.string.sim_dial_open))}},
        dismissButton={TextButton(onClick=onDismiss,enabled=!dispatched){Text(stringResource(R.string.close))}})
}
