// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.app.Activity
import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.tasks.*
import java.time.LocalDate
import java.util.UUID
import com.dpsmpx.dpcall.archive.platform.ArchiveMediaSource
import com.dpsmpx.dpcall.archive.platform.ArchiveKeyVault
import com.dpsmpx.dpcall.archive.platform.ArchiveBackupFiles
import com.dpsmpx.dpcall.archive.platform.ArchiveSettings
import com.dpsmpx.dpcall.archive.platform.AsrScheduleReminder
import com.dpsmpx.dpcall.archive.platform.BackgroundAsrService
import com.dpsmpx.dpcall.archive.platform.BackgroundAsrCoordinator
import com.dpsmpx.dpcall.archive.platform.ArchiveStorageNotifications
import com.dpsmpx.dpcall.archive.platform.XiaomiCallSource
import com.dpsmpx.dpcall.archive.platform.VoskModelRepository
import com.dpsmpx.dpcall.archive.platform.PrivateReminderScheduler
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.data.CallLogRepository
import com.dpsmpx.dpcall.data.toPeerHistory
import com.dpsmpx.dpcall.telephony.ExperimentalDialer
import com.dpsmpx.dpcall.telephony.ManagedCallUiBridge
import com.dpsmpx.dpcall.telephony.SystemCallLogSource
import com.dpsmpx.dpcall.telephony.SystemCallLogScan
import com.dpsmpx.dpcall.telephony.PhoneContactsRepository
import com.dpsmpx.dpcall.ui.theme.DPCallTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun ArchiveActivity.acceptBackupSelection(action:BackupAction,uri:Uri?){
    val expected=backupPicker==action
    backupPicker=null
    lock()
    if(expected&&uri!=null&&uri.scheme=="content"&&callsPermitArchive()){
        backupSelection=BackupSelection(uri,action)
        if(action!=BackupAction.VERIFY)status=R.string.archive_backup_reauth
    }
}
private fun ArchiveActivity.chooseBackup(action:BackupAction){
    if(busy||awaitingCredential||recoveryAwaiting||recoveryPermit!=null||backupPicker!=null||!resumed||!callsPermitArchive()||BackgroundAsrCoordinator.active.value)return
    lock()
    backupPicker=action
    try{
        when(action){
            BackupAction.EXPORT->backupExportPicker.launch("DP_Call_archive.dpb")
            BackupAction.VERIFY->backupVerifyPicker.launch(arrayOf("application/octet-stream","*/*"))
            BackupAction.RESTORE->backupRestorePicker.launch(arrayOf("application/octet-stream","*/*"))
        }
    }catch(_:Exception){backupPicker=null;status=R.string.archive_io_error}
}


private fun ArchiveActivity.runArchiveBackup(selection:BackupSelection,password:CharArray,deepVerify:Boolean=false,includeRecentPeers:Boolean=false){
    val active=archive
    val exporting=selection.action==BackupAction.EXPORT
    val restoring=selection.action==BackupAction.RESTORE
    val selectedVault=vault
    if(backupSelection!=selection||busy||!resumed||!callsPermitArchive()||BackgroundAsrCoordinator.active.value||
        ((exporting||restoring)&&active?.isAuthorized()!=true)||password.size !in (if(exporting)12 else 8)..256){
        password.fill('\u0000');return
    }
    backupSelection=null
    backupReport=null
    backupDeepVerified=false
    backupRunning=true
    backupVerifying=!exporting
    backupProgress=0L
    busy=true
    status=null
    closePlayer()
    val stamp=generation
    val app=applicationContext
    val switched=java.util.concurrent.atomic.AtomicBoolean(false)
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val report=withContext(Dispatchers.IO){
                ArchiveActivity.WRITER.withLock{
                    val cancelled={ !job.isActive||!callsPermitArchive()||((exporting||restoring)&&active?.isAuthorized()!=true) }
                    var last=0L
                    var lastUpdate=SystemClock.elapsedRealtime()
                    var phase=!exporting
                    val publish:(Long)->Unit={bytes->
                        val now=SystemClock.elapsedRealtime()
                        if(bytes-last>=1024*1024L&&now-lastUpdate>=250L){
                            last=bytes
                            lastUpdate=now
                            val verifying=phase
                            runOnUiThread{
                                if(stamp==generation&&backupRunning){
                                    backupProgress=bytes
                                    backupVerifying=verifying
                                }
                            }
                        }
                    }
                    if(exporting){
                        if(includeRecentPeers){
                            val recent=recentPeerSnapshot()
                            requireNotNull(active).savePeerHistory(recent,cancelled)
                        }
                        ArchiveBackupFiles.exportAndVerify(app,selection.uri,requireNotNull(active),password,cancelled,publish){
                            last=0L;lastUpdate=SystemClock.elapsedRealtime();phase=true
                            runOnUiThread{if(stamp==generation&&backupRunning){backupVerifying=true;backupProgress=0L}}
                        }
                    }else if(restoring){
                        val staged=ArchiveBackupFiles.stage(app,selection.uri,password,selectedVault.restoreParent(),cancelled,publish)
                        val guard={if(cancelled())throw CancellationException("Restore cancelled")}
                        try{
                            guard()
                            resetArchiveAutomation()
                            selectedVault.activateRestored(staged,password,guard)
                            switched.set(true)
                            staged.report
                        }finally{
                            ArchiveGenerationLayout.discardStaging(selectedVault.restoreParent(),staged.directory)
                        }
                    }else if(deepVerify){
                        val parent=selectedVault.restoreParent()
                        val staged=ArchiveBackupFiles.stage(app,selection.uri,password,parent,cancelled,publish)
                        try{
                            ArchiveBackup.validateStaged(staged,password){
                                if(cancelled())throw CancellationException("Verification cancelled")
                            }
                            staged.report
                        }finally{ArchiveGenerationLayout.discardStaging(parent,staged.directory)}
                    }else ArchiveBackupFiles.verify(app,selection.uri,password,cancelled,publish)
                }
            }
            if(restoring)return@launch
            if(stamp==generation&&(!exporting||active?.isAuthorized()==true)){
                backupReport=report
                backupDeepVerified=deepVerify&&!exporting&&!restoring
                backupProgress=report.ciphertextBytes
            }
        }catch(e:CancellationException){
            if(stamp==generation)status=if(exporting)R.string.archive_backup_unverified else R.string.archive_import_stopped
            throw e
        }catch(_:Exception){
            if(stamp==generation)status=if(exporting)R.string.archive_backup_unverified else if(restoring)R.string.archive_backup_restore_failed else R.string.archive_backup_verify_failed
        }finally{
            password.fill('\u0000')
            if(restoring&&(switched.get()||runCatching{!selectedVault.isCurrent()}.getOrDefault(true))){
                lock();finish()
            }else if(stamp==generation){
                backupRunning=false;busy=false
                if(restoring){autoArchivePeers=settings.autoArchivePeerHistory;autoAsr=settings.autoAsr;autoImportOnUnlock=settings.autoImportOnUnlock;asrReminderEnabled=asrReminder.enabled()}
            }
        }
    }
    operation?.invokeOnCompletion{password.fill('\u0000')}
}


@Composable internal fun ArchiveActivity.BackupControls(){
    ArchiveBackupControls(backupSelection,backupRunning,busy,awaitingCredential,recoveryAwaiting,
        recoveryPermit!=null,passwordMode,unlocked,backupVerifying,backupProgress,backupReport,
        backupDeepVerified,onChoose=::chooseBackup,onCancelSelection={backupSelection=null;status=null},
        onClearSelection={backupSelection=null},onRun=::runArchiveBackup,onCancelOperation={operation?.cancel()},
        onClearReport={backupReport=null})
}
