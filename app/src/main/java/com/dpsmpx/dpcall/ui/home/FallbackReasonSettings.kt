// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.telephony.ContactRoutePreferences
import com.dpsmpx.dpcall.telephony.ExperimentalDialer

@Composable
internal fun FallbackReasonSettings(prefs:ContactRoutePreferences){
    var peerBusy by remember(prefs){mutableStateOf(prefs.forwardReasons().busy)}
    var peerRejected by remember(prefs){mutableStateOf(prefs.forwardReasons().rejected)}
    var simBusy by remember(prefs){mutableStateOf(prefs.reverseReasons().busy)}
    var automatic by remember(prefs){mutableStateOf(prefs.autoReverse())}
    var forward by remember(prefs){mutableStateOf(prefs.autoForward())}
    Text(stringResource(R.string.fallback_extra_notice),style=MaterialTheme.typography.bodySmall)
    ReasonSwitch(R.string.fallback_peer_busy,peerBusy){prefs.setPeerBusy(it);peerBusy=it}
    ReasonSwitch(R.string.fallback_peer_rejected,peerRejected){prefs.setPeerRejected(it);peerRejected=it}
    if(ExperimentalDialer.enabled){
        ReasonSwitch(R.string.fallback_sim_busy,simBusy){prefs.setSimBusy(it);simBusy=it}
        ReasonSwitch(R.string.auto_reverse_setting,automatic){prefs.setAutoReverse(it);automatic=it}
        Text(stringResource(R.string.auto_reverse_setting_notice),style=MaterialTheme.typography.bodySmall)
        ReasonSwitch(R.string.auto_forward_setting,forward){prefs.setAutoForward(it);forward=it}
        Text(stringResource(R.string.auto_forward_notice),style=MaterialTheme.typography.bodySmall)
    }
}
@Composable
private fun ReasonSwitch(label:Int,checked:Boolean,onChange:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Text(stringResource(label),modifier=Modifier.weight(1f))
        Switch(checked=checked,onCheckedChange=onChange)
    }
}
