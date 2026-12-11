// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import androidx.compose.foundation.layout.*
import android.Manifest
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
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.webrtc.CallState
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Deliberately local transient state; system dialer asks for the final call action. */
@Composable
internal fun SimDialDialog(initial:String="",onDismiss:()->Unit) {
    val context=LocalContext.current
    val call by CallManager.uiState.collectAsStateWithLifecycle()
    var input by remember(initial){mutableStateOf(initial)}
    var failed by remember{mutableStateOf(false)}
    var confirmed by remember{mutableStateOf(false)}
    val destination=remember(input){DialInput.parse(input)}
    val managed=ExperimentalDialer.isHeld(context)
    // Telecom arbitrates calls, including emergencies, in default-dialer mode.
    // The handoff-only mode keeps its existing P2P busy gate.
    val available=managed||call.state==CallState.IDLE
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->failed=!granted}
    fun open() {
        // Check the live state again, not just the previously composed snapshot.
        if(ExperimentalDialer.isHeld(context)){
            if(!ExperimentalDialer.canCall(context)){permission.launch(Manifest.permission.CALL_PHONE);return}
            if(ExperimentalDialer.place(context,input))onDismiss() else failed=true
        }else{
            if(CallManager.uiState.value.state!=CallState.IDLE){failed=true;return}
            if(SystemDialer.handoff(context,input))onDismiss() else failed=true
        }
    }
    AlertDialog(onDismissRequest=onDismiss,title={Text(stringResource(R.string.sim_dial_title))},
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(stringResource(if(managed)R.string.experimental_dial_notice else R.string.sim_dial_notice),style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(input,{input=it.take(DialInput.MAX_LENGTH);failed=false;confirmed=false},
                    singleLine=true,modifier=Modifier.fillMaxWidth(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),
                    label={Text(stringResource(R.string.sim_dial_number))},isError=input.isNotBlank()&&destination==null)
                for(row in listOf("123","456","789","*0#")) Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    for(c in row) OutlinedButton(onClick={
                        if(input.length<DialInput.MAX_LENGTH)input+=c
                        failed=false;confirmed=false
                    },modifier=Modifier.weight(1f)){Text(c.toString())}
                }
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick={if(input.isEmpty())input="+";confirmed=false},modifier=Modifier.weight(1f),enabled=input.isEmpty()){Text("+")}
                    TextButton(onClick={input=input.dropLast(1);failed=false;confirmed=false},modifier=Modifier.weight(1f),enabled=input.isNotEmpty()){Text("⌫")}
                    TextButton(onClick={input="";failed=false;confirmed=false},modifier=Modifier.weight(1f)){Text(stringResource(R.string.sim_dial_clear))}
                }
                if(destination?.kind==DialInput.Kind.SERVICE_CODE) {
                    Row {
                        Checkbox(checked=confirmed,onCheckedChange={confirmed=it})
                        Text(stringResource(R.string.sim_dial_service_confirm),modifier=Modifier.padding(top=10.dp))
                    }
                }
                if(!available)Text(stringResource(R.string.finish_current_call),color=MaterialTheme.colorScheme.error)
                if(failed)Text(stringResource(R.string.sim_dial_error),color=MaterialTheme.colorScheme.error)
            }
        },
        confirmButton={TextButton(enabled=available&&destination!=null&&(destination.kind!=DialInput.Kind.SERVICE_CODE||confirmed),onClick=::open){
            Text(stringResource(if(managed)R.string.experimental_dial_call else R.string.sim_dial_open))}},
        dismissButton={TextButton(onClick=onDismiss){Text(stringResource(R.string.close))}})
}
