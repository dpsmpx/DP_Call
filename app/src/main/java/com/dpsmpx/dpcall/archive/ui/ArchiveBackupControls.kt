// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.ActionFlow
import com.dpsmpx.dpcall.ui.components.DpDialog
import android.net.Uri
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

internal enum class BackupAction{EXPORT,VERIFY,RESTORE}
internal data class BackupSelection(val uri:Uri,val action:BackupAction)

@Composable internal fun ArchiveBackupControls(
    backupSelection:BackupSelection?,backupRunning:Boolean,busy:Boolean,awaitingCredential:Boolean,
    recoveryAwaiting:Boolean,recoveryPermitPending:Boolean,passwordMode:Boolean,unlocked:Boolean,
    backupVerifying:Boolean,backupProgress:Long,backupReport:ArchiveBackupReport?,backupDeepVerified:Boolean,
    onChoose:(BackupAction)->Unit,onCancelSelection:()->Unit,onClearSelection:()->Unit,
    onRun:(BackupSelection,CharArray,Boolean,Boolean)->Unit,onCancelOperation:()->Unit,onClearReport:()->Unit
){
    val selection=backupSelection
    if(selection==null&&!backupRunning){
        ActionFlow {
            TextButton(enabled=!busy&&!awaitingCredential&&!recoveryAwaiting&&!recoveryPermitPending&&!passwordMode,onClick={onChoose(BackupAction.EXPORT)}){
                Text(stringResource(R.string.archive_backup_export))
            }
            TextButton(enabled=!busy&&!awaitingCredential&&!recoveryAwaiting&&!recoveryPermitPending&&!passwordMode,onClick={onChoose(BackupAction.VERIFY)}){
                Text(stringResource(R.string.archive_backup_verify))
            }
        }
        TextButton(enabled=!busy&&!awaitingCredential&&!recoveryAwaiting&&!recoveryPermitPending&&!passwordMode,onClick={onChoose(BackupAction.RESTORE)}){
            Text(stringResource(R.string.archive_backup_restore))
        }
    }
    if(selection!=null&&selection.action!=BackupAction.VERIFY&&!unlocked){
        Text(stringResource(R.string.archive_backup_reauth))
        TextButton(enabled=!busy&&!awaitingCredential,onClick={onCancelSelection()}){
            Text(stringResource(R.string.archive_cancel))
        }
    }
    if(selection!=null&&(selection.action==BackupAction.VERIFY||unlocked)&&!busy){
        key(selection){
            var password by remember{mutableStateOf("")}
            var repeat by remember{mutableStateOf("")}
            val exporting=selection.action==BackupAction.EXPORT
            val restoring=selection.action==BackupAction.RESTORE
            var consent by remember{mutableStateOf(false)}
            var deepVerify by remember{mutableStateOf(false)}
            var includeRecentPeers by remember{mutableStateOf(false)}
            val actionLabel=when(selection.action){
                BackupAction.EXPORT->R.string.archive_backup_export
                BackupAction.VERIFY->R.string.archive_backup_verify
                BackupAction.RESTORE->R.string.archive_backup_restore
            }
            DpDialog(
                bodyScrolls = true, onDismissRequest={onClearSelection()},
                title={Text(stringResource(actionLabel))},
                text={Column(Modifier.verticalScroll(rememberScrollState())){
                    Text(stringResource(if(exporting)R.string.archive_backup_notice else if(restoring)R.string.archive_backup_restore_notice else R.string.archive_backup_verify_notice))
                    OutlinedTextField(password,{password=it.take(256)},Modifier.fillMaxWidth(),singleLine=true,
                        label={Text(stringResource(R.string.archive_password))},
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
                        visualTransformation=PasswordVisualTransformation())
                    if(exporting)OutlinedTextField(repeat,{repeat=it.take(256)},Modifier.fillMaxWidth(),singleLine=true,
                        label={Text(stringResource(R.string.archive_password_repeat))},
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
                        visualTransformation=PasswordVisualTransformation())
                    if(exporting)Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        Checkbox(checked=includeRecentPeers,onCheckedChange={includeRecentPeers=it})
                        Text(stringResource(R.string.peer_history_backup_opt_in))
                    }
                    if(selection.action==BackupAction.VERIFY)Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        Checkbox(checked=deepVerify,onCheckedChange={deepVerify=it})
                        Text(stringResource(R.string.archive_backup_verify_deep))
                    }
                    if(restoring)Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        Checkbox(checked=consent,onCheckedChange={consent=it})
                        Text(stringResource(R.string.archive_backup_restore_consent))
                    }
                }},
                confirmButton={TextButton(enabled=(if(exporting)password.length>=12&&password==repeat else password.length>=8)&&(!restoring||consent),
                    onClick={
                        val chars=password.toCharArray();password="";repeat=""
                        onRun(selection,chars,deepVerify,includeRecentPeers)
                    }){Text(stringResource(actionLabel))}},
                dismissButton={TextButton(onClick={password="";repeat="";onClearSelection()}){
                    Text(stringResource(R.string.archive_cancel))
                }})
        }
    }
    if(backupRunning){
        Text(stringResource(if(backupVerifying)R.string.archive_backup_verifying else R.string.archive_backup_writing,
            backupProgress/(1024.0*1024.0)))
        TextButton(onClick={onCancelOperation()}){Text(stringResource(R.string.archive_cancel))}
    }
    backupReport?.let{report->
        DpDialog(onDismissRequest={onClearReport()},
            title={Text(stringResource(R.string.archive_backup_verified))},
            text={Column{
                Text(stringResource(R.string.archive_backup_report,report.files,report.ciphertextBytes/(1024.0*1024.0)))
                Text(stringResource(if(backupDeepVerified)R.string.archive_backup_deep_verified else R.string.archive_backup_container_only))
            }},
            confirmButton={TextButton(onClick={onClearReport()}){Text(stringResource(R.string.close))}})
    }
}
