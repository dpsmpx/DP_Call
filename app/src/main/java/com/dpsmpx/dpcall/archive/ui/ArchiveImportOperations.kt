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

internal fun ArchiveActivity.chooseFolder() {
    if (!unlocked || busy) return
    picker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
    })
}

internal fun ArchiveActivity.scan(automatic:Boolean=false) {
    val active = archive ?: return
    val uri = settings.folder ?: return
    if (busy || catalogFailures>0 || !active.isAuthorized() || !callsPermitArchive() || BackgroundAsrCoordinator.active.value) return
    val stamp = generation
    busy = true
    scanning=true
    status = null
    preview = null
    progress = null
    operation = lifecycleScope.launch {
        val job=currentCoroutineContext().job
        try {
            val result = withContext(Dispatchers.IO) { XiaomiCallSource(contentResolver).scan(uri){
                !job.isActive||!active.isAuthorized()||!callsPermitArchive()
            } }
            if (stamp == generation && active.isAuthorized()) preview = result
        } catch (e: CancellationException) {
            if(stamp==generation){autoAttempted=true;status=R.string.archive_import_stopped}
            throw e
        }
        catch (_: Exception) { if (stamp == generation) {autoAttempted=true;status = R.string.archive_io_error} }
        finally { if (stamp == generation) {busy = false;scanning=false} }
        if(automatic&&stamp==generation&&resumed&&active.isAuthorized()&&callsPermitArchive()&&preview?.isNotEmpty()==true)importBatch()
        else if(stamp==generation&&preview?.isEmpty()==true)preview=null
    }
}

internal fun ArchiveActivity.importBatch() {
    val active = archive ?: return
    val sources = preview ?: return
    if (busy || catalogFailures>0 || !active.isAuthorized() || !callsPermitArchive() || BackgroundAsrCoordinator.active.value) return
    val policy=autoAsr
    val stamp = generation
    busy = true
    importing = true
    status = null
    operation = lifecycleScope.launch {
        val workerJob = currentCoroutineContext().job
        try {
            val result = withContext(Dispatchers.IO) {
                ArchiveActivity.WRITER.withLock {
                    val hash=VoskModelRepository.SMALL_RU.sha256
                    val intent=hash.takeIf{policy.mode!=AutoAsrPolicy.Mode.MANUAL}
                    val cancelled={ !workerJob.isActive || !active.isAuthorized() || !callsPermitArchive() }
                    var failed:Throwable?=null
                    var decision:AsrRecoveryState=AsrRecoveryState.Unavailable
                    val result=try{
                        BatchImport.run(sources,{source->active.importWithAsrIntent(source,intent,cancelled)},
                            cancelled=cancelled,
                            progress={update->
                                runOnUiThread{if(stamp==generation&&importing)progress=update}
                            })
                    }catch(e:Throwable){failed=e;throw e}
                    finally{
                        if(active.isAuthorized()&&callsPermitArchive()){
                            try{
                                decision=active.inspectImportAsr(policy,hash)
                                val recovered=decision
                                runOnUiThread{if(stamp==generation&&active.isAuthorized())applyAsrRecovery(recovered)}
                            }catch(e:Exception){
                                val original=failed
                                if(original!=null)original.addSuppressed(e) else throw e
                            }
                        }
                    }
                    result to decision
                }
            }
            if(stamp==generation&&active.isAuthorized()){
                progress=result.first;applyAsrRecovery(result.second)
            }
        } catch (e: CancellationException) {
            if (stamp == generation) {autoAttempted=true;status = R.string.archive_import_stopped}
            throw e
        } catch (_: Exception) { if (stamp == generation) {autoAttempted=true;status = R.string.archive_io_error} }
        finally {
            if (stamp == generation) {
                // After cancellation wait for the worker and refresh committed items.
                withContext(NonCancellable) {
                    try {
                        val latest = withContext(Dispatchers.IO) { ArchiveActivity.WRITER.withLock { active.list() } }
                        if (stamp == generation && active.isAuthorized()) rows=latest
                    } catch (_: Exception) { if (stamp == generation) status = R.string.archive_io_error }
                }
                if (stamp == generation) { importing = false; busy = false; if(progress?.processed==sources.size)preview=null }
            }
        }
        if(stamp==generation&&active.isAuthorized())maybeAutoAsr()
    }
}
