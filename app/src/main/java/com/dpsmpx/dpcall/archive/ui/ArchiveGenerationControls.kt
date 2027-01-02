// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*

@Composable internal fun ArchiveGenerationControls(
    unlocked:Boolean,busy:Boolean,recoveryPermitPending:Boolean,backupSelectionPending:Boolean,
    awaitingCredential:Boolean,recoveryAwaiting:Boolean,passwordMode:Boolean,
    generationInventory:ArchiveGenerationInventory?,generationTarget:ArchiveGeneration?,
    emergencyPlan:ArchiveRecoveryInventory?,recoveryDeviceConfirmed:Boolean,
    onList:()->Unit,onEmergency:()->Unit,onClose:()->Unit,onTarget:(ArchiveGeneration?)->Unit,
    onRecover:(ArchiveGeneration,CharArray?)->Unit,onSwitch:(ArchiveGeneration,CharArray?)->Unit
){
    if(unlocked)TextButton(enabled=!busy,onClick=onList){Text(stringResource(R.string.archive_generations))}
    else if(!recoveryPermitPending&&!backupSelectionPending)TextButton(
        enabled=!busy&&!awaitingCredential&&!recoveryAwaiting&&!passwordMode,onClick=onEmergency){
        Text(stringResource(R.string.archive_emergency_recovery))
    }
    generationInventory?.let{inventory->
        if(generationTarget==null)DpDialog(
            bodyScrolls = true, onDismissRequest=onClose,
            title={Text(stringResource(R.string.archive_generations))},
            text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState())){
                Text(stringResource(R.string.archive_generations_notice))
                if(emergencyPlan!=null)Text(stringResource(R.string.archive_emergency_notice))
                if(emergencyPlan?.pointerInvalid==true)Text(stringResource(R.string.archive_emergency_pointer_invalid),color=MaterialTheme.colorScheme.error)
                if(inventory.incomplete>0)Text(stringResource(R.string.archive_generations_incomplete,inventory.incomplete))
                for(row in inventory.generations){
                    val name=if(row.id==ArchiveGenerationLayout.LEGACY)stringResource(R.string.archive_generation_original) else row.id
                    Text(name,style=MaterialTheme.typography.bodySmall)
                    Text(stringResource(if(row.passwordProtected)R.string.archive_generation_password else R.string.archive_generation_device))
                    if(row.active)Text(stringResource(R.string.archive_generation_active))
                    else TextButton(enabled=!busy&&(emergencyPlan==null||recoveryDeviceConfirmed||row.passwordProtected),onClick={onTarget(row)}){Text(stringResource(R.string.archive_generation_switch))}
                }
            }},
            confirmButton={TextButton(onClick=onClose){Text(stringResource(R.string.close))}})
    }
    generationTarget?.let{target->
        key(target.id){
            var password by remember{mutableStateOf("")}
            var consent by remember{mutableStateOf(false)}
            DpDialog(
                bodyScrolls = true, onDismissRequest={onTarget(null)},
                title={Text(stringResource(R.string.archive_generation_switch))},
                text={Column(Modifier.verticalScroll(rememberScrollState())){
                    Text(stringResource(R.string.archive_generation_switch_notice))
                    if(target.passwordProtected)OutlinedTextField(password,{password=it.take(256)},Modifier.fillMaxWidth(),
                        singleLine=true,label={Text(stringResource(R.string.archive_password))},
                        visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password))
                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        Checkbox(checked=consent,onCheckedChange={consent=it})
                        Text(stringResource(R.string.archive_backup_restore_consent))
                    }
                }},
                confirmButton={TextButton(enabled=consent&&(!target.passwordProtected||password.length>=8),onClick={
                    val chars=if(target.passwordProtected)password.toCharArray()else null
                    password="";if(emergencyPlan!=null)onRecover(target,chars) else onSwitch(target,chars)
                }){Text(stringResource(R.string.archive_generation_switch))}},
                dismissButton={TextButton(onClick={onTarget(null)}){Text(stringResource(R.string.archive_cancel))}})
        }
    }
}
