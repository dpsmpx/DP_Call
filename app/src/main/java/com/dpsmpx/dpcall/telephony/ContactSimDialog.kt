// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.PhoneContactCandidate
import com.dpsmpx.dpcall.call.CallManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Explicit confirmation shared by directory cards and the local phonebook. */
@Composable
internal fun ContactSimDialog(row:PhoneContactCandidate,onDismiss:()->Unit){
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val epoch=rememberRouteEpoch(lifecycle)
    val opened=remember(row){epoch.capture()}
    val generation=remember(row){CallManager.generation}
    val scope=rememberCoroutineScope()
    var busy by remember(row){mutableStateOf(false)}
    var failed by remember(row){mutableStateOf(false)}
    fun current()=epoch.valid(opened)&&CallManager.generation==generation&&
        RouteForeground.isAllowed(context,lifecycle)&&ContactSimAuthorization.free()
    DpDialog(onDismissRequest={if(!busy)onDismiss()},
        title={Text(stringResource(R.string.contact_sim_confirm_title))},
        text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(row.name)
            Text(row.number)
            Text(stringResource(R.string.contact_sim_confirm_notice))
            Text(stringResource(R.string.fallback_tariff_unknown),style=MaterialTheme.typography.bodySmall)
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(failed)Text(stringResource(R.string.contact_sim_changed),color=MaterialTheme.colorScheme.error)
        }},
        confirmButton={TextButton(enabled=!busy,onClick={
            if(!busy){
                busy=true;failed=false
                scope.launch{
                    try{
                        if(current()&&ContactSimAuthorization.allowed(context,lifecycle,row,::current)&&
                            current()&&SystemDialer.openContact(context,row))onDismiss()
                        else failed=true
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){failed=true}
                    finally{busy=false}
                }
            }
        }){Text(stringResource(R.string.sim_dial_open))}},
        dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text(stringResource(R.string.cancel))}})
}
