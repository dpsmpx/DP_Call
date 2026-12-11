// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.ui.theme.DPCallTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Non-exported screen. The capability report works now; managed call controls
 * only appear for genuine live calls delivered by a bound service. */
class ManagedCallsActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent{DPCallTheme{Content()}}
    }
    @Composable private fun Content(){
        val state by ManagedCallUiBridge.state.collectAsStateWithLifecycle()
        var report by remember{mutableStateOf<SimAudioCapabilities?>(null)}
        var refresh by remember{mutableIntStateOf(0)}
        LaunchedEffect(refresh){
            report=withContext(Dispatchers.IO){SimAudioProbe.read(applicationContext)}
        }
        Scaffold{padding->
            LazyColumn(Modifier.fillMaxSize().padding(padding),contentPadding=PaddingValues(16.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp)){
                item(key="header"){
                    Text(stringResource(R.string.managed_calls_title),style=MaterialTheme.typography.titleLarge)
                    TextButton(onClick={finish()}){Text(stringResource(R.string.close))}
                }
                if(state.owner==null)item(key="inactive"){
                    Text(stringResource(R.string.managed_calls_inactive))
                }else if(state.calls.isEmpty())item(key="empty"){
                    Text(stringResource(R.string.managed_calls_empty))
                }
                items(state.calls,key={it.id.toString()}){call->
                    val token=state.owner
                    if(token!=null)ManagedCallCard(call){action,digit->
                        ManagedCallUiBridge.dispatch(token,call.id,action,digit)
                    }
                }
                item(key="capabilities"){
                    Text(stringResource(R.string.sim_audio_capabilities),style=MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.sim_audio_limitation))
                    report?.let{c->
                        CapabilityRow(R.string.sim_audio_telephony,c.telephony)
                        CapabilityRow(R.string.sim_audio_default_dialer,c.defaultDialer)
                        CapabilityRow(R.string.sim_audio_capture_permission,c.captureAudioOutputPermission)
                        CapabilityRow(R.string.sim_audio_live_backend,c.liveProcessingSupported)
                        Text(stringResource(R.string.sim_audio_effect_notice),style=MaterialTheme.typography.bodySmall)
                        CapabilityRow(R.string.sim_audio_aec,c.acousticEchoCanceler)
                        CapabilityRow(R.string.sim_audio_ns,c.noiseSuppressor)
                        CapabilityRow(R.string.sim_audio_agc,c.automaticGainControl)
                    }
                    TextButton(onClick={refresh++}){Text(stringResource(R.string.sim_audio_refresh))}
                }
            }
        }
    }
}

@Composable private fun CapabilityRow(label:Int,value:Boolean?){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Text(stringResource(label),modifier=Modifier.weight(1f))
        Text(stringResource(when(value){true->R.string.sim_audio_yes;false->R.string.sim_audio_no;null->R.string.sim_audio_unknown}))
    }
}

@Composable private fun ManagedCallCard(call:ManagedCallSnapshot,dispatch:(ManagedCallAction,Char?)->ManagedDispatch){
    var result by remember(call.id){mutableStateOf<ManagedDispatch?>(null)}
    var keypad by remember(call.id){mutableStateOf(false)}
    Card(Modifier.fillMaxWidth()){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(call.number?:stringResource(R.string.managed_call_private),style=MaterialTheme.typography.titleMedium)
            Text(stringResource(when(call.phase){
                ManagedCallPhase.NEW->R.string.managed_phase_new
                ManagedCallPhase.SELECT_ACCOUNT->R.string.managed_phase_account
                ManagedCallPhase.CONNECTING->R.string.managed_phase_connecting
                ManagedCallPhase.DIALING->R.string.managed_phase_dialing
                ManagedCallPhase.RINGING->R.string.managed_phase_ringing
                ManagedCallPhase.ACTIVE->R.string.managed_phase_active
                ManagedCallPhase.HOLDING->R.string.managed_phase_holding
                ManagedCallPhase.DISCONNECTING->R.string.managed_phase_disconnecting
                ManagedCallPhase.DISCONNECTED->R.string.managed_phase_disconnected
                ManagedCallPhase.UNKNOWN->R.string.sim_audio_unknown
            }))
            if(call.conference)Text(stringResource(R.string.managed_conference))
            for((action,label) in listOf(
                ManagedCallAction.ANSWER to R.string.managed_answer,
                ManagedCallAction.REJECT to R.string.managed_reject,
                ManagedCallAction.HANG_UP to R.string.managed_hangup,
                ManagedCallAction.HOLD to R.string.managed_hold,
                ManagedCallAction.RESUME to R.string.managed_resume
            )){
                if(call.permits(action))OutlinedButton(onClick={result=dispatch(action,null)},modifier=Modifier.fillMaxWidth()){
                    Text(stringResource(label))
                }
            }
            if(call.permits(ManagedCallAction.DTMF)){
                TextButton(onClick={keypad=!keypad}){Text(stringResource(R.string.managed_dtmf))}
                if(keypad)for(row in listOf("123","456","789","*0#"))Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    for(digit in row)OutlinedButton(onClick={result=dispatch(ManagedCallAction.DTMF,digit)},
                        modifier=Modifier.weight(1f)){Text(digit.toString())}
                }
            }
            result?.let{r->
                Text(stringResource(if(r==ManagedDispatch.SENT)R.string.managed_command_sent else R.string.managed_command_failed),
                    style=MaterialTheme.typography.bodySmall,
                    color=if(r==ManagedDispatch.SENT)MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
            }
        }
    }
}
