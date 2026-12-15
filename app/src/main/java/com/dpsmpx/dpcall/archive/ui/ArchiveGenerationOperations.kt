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

internal fun ArchiveActivity.resetArchiveAutomation(){
    reminders.invalidate()
    settings.autoImportOnUnlock=false
    settings.autoArchivePeerHistory=false
    settings.autoAsr=AutoAsrPolicy()
    asrReminder.configure(false,settings.autoAsr.hour)
}
internal fun ArchiveActivity.issueRecoveryPermit(confirmed:Boolean){
    recoveryPermit?.set(false)
    recoveryPermit=java.util.concurrent.atomic.AtomicBoolean(true)
    recoveryDeadline=SystemClock.elapsedRealtime()+15*60_000L
    recoveryDeviceConfirmed=confirmed
}
private fun ArchiveActivity.beginEmergencyRecovery(){
    if(unlocked||busy||awaitingCredential||recoveryAwaiting||backupPicker!=null||!resumed||
        !callsPermitArchive()||BackgroundAsrCoordinator.active.value)return
    lock()
    try{
        vault=ArchiveKeyVault(this)
        if(vault.deviceIsSecure()){
            val intent=vault.confirmationIntent(getString(R.string.archive_emergency_recovery))
                ?:throw SecurityException("Device confirmation unavailable")
            recoveryAwaiting=true
            recoveryCredential.launch(intent)
        }else{
            issueRecoveryPermit(false)
            loadEmergencyInventory()
        }
    }catch(_:Exception){recoveryAwaiting=false;lock();status=R.string.archive_auth_error}
}
internal fun ArchiveActivity.loadEmergencyInventory(){
    val permit=recoveryPermit?:return
    if(busy||!resumed||unlocked)return
    val deadline=recoveryDeadline
    val confirmed=recoveryDeviceConfirmed
    val selectedVault=vault
    val stamp=generation
    busy=true
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val result=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                selectedVault.recoveryGenerations{
                    if(!job.isActive||!permit.get()||SystemClock.elapsedRealtime()>=deadline||
                        !callsPermitArchive()||!selectedVault.recoveryDeviceAllowed(confirmed))
                        throw CancellationException("Recovery cancelled")
                }
            }}
            if(stamp==generation&&permit.get()){
                emergencyPlan=result
                generationInventory=result.inventory
            }
        }catch(e:CancellationException){if(stamp==generation)lock();throw e}
        catch(_:Exception){if(stamp==generation){lock();status=R.string.archive_backup_restore_failed}}
        finally{if(stamp==generation)busy=false}
    }
}
private fun ArchiveActivity.recoverSavedGeneration(target:ArchiveGeneration,password:CharArray?){
    val plan=emergencyPlan
    val permit=recoveryPermit
    val confirmed=recoveryDeviceConfirmed
    val deadline=recoveryDeadline
    if(plan==null||permit==null||!permit.get()||busy||unlocked||!resumed||target.active||
        SystemClock.elapsedRealtime()>=deadline||!callsPermitArchive()||BackgroundAsrCoordinator.active.value||
        target !in plan.inventory.generations||(!confirmed&&!target.passwordProtected)||
        (target.passwordProtected&&(password==null||password.size !in 8..256))){
        password?.fill('\u0000');return
    }
    if(target.passwordProtected&&!settings.passwordAllowed()){
        password?.fill('\u0000');status=R.string.archive_password_wait;return
    }
    if(target.passwordProtected)settings.passwordAttempt()
    val selectedVault=vault
    val stamp=generation
    val switched=java.util.concurrent.atomic.AtomicBoolean(false)
    generationTarget=null;generationInventory=null
    busy=true;backupRunning=true;backupVerifying=true;backupProgress=0L
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        var failure=false
        try{
            withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                val guard={if(!job.isActive||!permit.get()||SystemClock.elapsedRealtime()>=deadline||
                    !callsPermitArchive()||BackgroundAsrCoordinator.active.value)throw CancellationException("Recovery cancelled")}
                selectedVault.recoverGeneration(target.id,plan,password,confirmed,guard,::resetArchiveAutomation)
                switched.set(true)
                if(target.passwordProtected)settings.passwordSuccess()
            }}
        }catch(e:CancellationException){throw e}
        catch(_:Exception){failure=true}
        finally{
            password?.fill('\u0000')
            if(switched.get()){lock();finish()}
            else if(stamp==generation){
                lock()
                autoArchivePeers=settings.autoArchivePeerHistory;autoAsr=settings.autoAsr;autoImportOnUnlock=settings.autoImportOnUnlock;asrReminderEnabled=asrReminder.enabled()
                if(failure)status=R.string.archive_backup_restore_failed
            }
        }
    }
    operation?.invokeOnCompletion{password?.fill('\u0000')}
}
private fun ArchiveActivity.closeGenerationInventory(){
    if(emergencyPlan!=null)lock() else generationInventory=null
}
private fun ArchiveActivity.listGenerations(){
    val active=archive?:return
    if(busy||!active.isAuthorized()||!callsPermitArchive()||BackgroundAsrCoordinator.active.value)return
    val stamp=generation
    val selectedVault=vault
    busy=true
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val result=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                selectedVault.generations{
                    if(!job.isActive||!active.isAuthorized()||!callsPermitArchive())throw CancellationException("Archive locked")
                }
            }}
            if(stamp==generation&&active.isAuthorized())generationInventory=result
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
        finally{if(stamp==generation)busy=false}
    }
}
private fun ArchiveActivity.switchGeneration(target:ArchiveGeneration,password:CharArray?){
    val active=archive
    if(busy||!resumed||active?.isAuthorized()!=true||!callsPermitArchive()||BackgroundAsrCoordinator.active.value||
        target.active||generationInventory?.generations?.contains(target)!=true||
        (target.passwordProtected&&(password==null||password.size !in 8..256))){
        password?.fill('\u0000');return
    }
    if(target.passwordProtected&&!settings.passwordAllowed()){
        password?.fill('\u0000');status=R.string.archive_password_wait;return
    }
    if(target.passwordProtected)settings.passwordAttempt()
    val selectedVault=vault
    val stamp=generation
    val switched=java.util.concurrent.atomic.AtomicBoolean(false)
    generationTarget=null;generationInventory=null
    busy=true;backupRunning=true;backupVerifying=true;backupProgress=0L
    closePlayer()
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                val guard={if(!job.isActive||!active.isAuthorized()||!callsPermitArchive())throw CancellationException("Switch cancelled")}
                selectedVault.switchGeneration(target.id,password,guard,::resetArchiveAutomation)
                switched.set(true)
                if(target.passwordProtected)settings.passwordSuccess()
            }}
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_backup_restore_failed}
        finally{
            password?.fill('\u0000')
            if(switched.get()||runCatching{!selectedVault.isCurrent()}.getOrDefault(true)){lock();finish()}
            else if(stamp==generation){
                busy=false;backupRunning=false
                autoArchivePeers=settings.autoArchivePeerHistory;autoAsr=settings.autoAsr;autoImportOnUnlock=settings.autoImportOnUnlock;asrReminderEnabled=asrReminder.enabled()
            }
        }
    }
    operation?.invokeOnCompletion{password?.fill('\u0000')}
}
@Composable internal fun ArchiveActivity.GenerationControls(){
    ArchiveGenerationControls(unlocked,busy,recoveryPermit!=null,backupSelection!=null,
        awaitingCredential,recoveryAwaiting,passwordMode,generationInventory,generationTarget,
        emergencyPlan,recoveryDeviceConfirmed,onList=::listGenerations,onEmergency=::beginEmergencyRecovery,
        onClose=::closeGenerationInventory,onTarget={generationTarget=it},
        onRecover=::recoverSavedGeneration,onSwitch=::switchGeneration)
}
