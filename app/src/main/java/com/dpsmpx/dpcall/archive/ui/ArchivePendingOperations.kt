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

internal fun ArchiveActivity.showPending() {
    val active = archive ?: return
    if (busy || !active.isAuthorized()) return
    val stamp = generation
    busy = true
    pendingImportInfo = null
    pendingImportResult = null
    recoveryResult = null
    operation = lifecycleScope.launch {
        try {
            val result = withContext(Dispatchers.IO) {
                ArchiveActivity.WRITER.withLock { Triple(active.pendingRecordingIds(),active.interruptedRecordingCount(),active.pendingStorage()) }
            }
            if (stamp == generation && active.isAuthorized()) {
                pendingRecordingIds = result.first
                interruptedRecordings = result.second
                pendingStorage = result.third
                showPendingRecordings = true
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { if (stamp == generation) status = R.string.archive_io_error }
        finally { if (stamp == generation) busy = false }
    }
}

private fun ArchiveActivity.recoverPending() {
    val active=archive ?: return
    if(busy || !active.isAuthorized())return
    val stamp=generation
    busy=true
    recoveryResult=null
    pendingImportResult=null
    pendingImportInfo=null
    operation=lifecycleScope.launch {
        val job=currentCoroutineContext().job
        try {
            val result=withContext(Dispatchers.IO){
                ArchiveActivity.WRITER.withLock {
                    active.recoverPendingRecordings { !job.isActive || !active.isAuthorized() }
                }
            }
            if(stamp==generation && active.isAuthorized())recoveryResult=result
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)pendingImportResult=R.string.pending_recording_failed}
        finally {
            if(stamp==generation){
                withContext(NonCancellable){
                    try{
                        val current=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                            Triple(active.pendingRecordingIds(),active.interruptedRecordingCount(),active.pendingStorage())
                        }}
                        if(stamp==generation && active.isAuthorized()){
                            pendingRecordingIds=current.first
                            interruptedRecordings=current.second
                            pendingStorage=current.third
                        }
                    }catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
                }
                if(stamp==generation)busy=false
            }
        }
    }
}

private fun ArchiveActivity.importPending(id:UUID,direction:PcmDirection?) {
    val active = archive ?: return
    if (busy || catalogFailures>0 || !active.isAuthorized() || id !in pendingRecordingIds) return
    val stamp = generation
    busy = true
    pendingImportInfo = null
    pendingImportResult = null
    operation = lifecycleScope.launch {
        val workerJob = currentCoroutineContext().job
        try {
            val result = withContext(Dispatchers.IO) {
                ArchiveActivity.WRITER.withLock {
                    val cancelled={ !workerJob.isActive || !active.isAuthorized() }
                    if(direction==null) null to active.importPendingBoth(id,cancelled)
                    else active.importPendingRecording(id,direction,cancelled).let{it.first to listOf(it.second)}
                }
            }
            if (stamp == generation && active.isAuthorized()) {
                pendingImportInfo = result.first
                pendingImportResult = when {
                    result.second.any{it is ImportResult.Rejected}->R.string.pending_recording_failed
                    result.second.all{it is ImportResult.Duplicate}->R.string.pending_recording_duplicate
                    direction==null->R.string.pending_recording_both_done
                    else->R.string.pending_recording_added
                }
            }
        } catch (e: CancellationException) {
            if (stamp == generation) pendingImportResult = R.string.archive_import_stopped
            throw e
        } catch (_: Exception) {
            if (stamp == generation) pendingImportResult = R.string.pending_recording_failed
        } finally {
            if (stamp == generation) {
                withContext(NonCancellable) {
                    try {
                        val latest = withContext(Dispatchers.IO) { ArchiveActivity.WRITER.withLock { active.list() } }
                        if (stamp == generation && active.isAuthorized()) rows = latest
                    } catch (_: Exception) { if (stamp == generation) status = R.string.archive_io_error }
                }
                if (stamp == generation) busy = false
            }
        }
    }
}

@Composable internal fun ArchiveActivity.PendingRecordingsDialog(){
    ArchivePendingRecordingsDialog(busy,pendingStorage,interruptedRecordings,recoveryResult,
        pendingImportResult,pendingImportInfo,pendingRecordingIds,onRecover=::recoverPending,
        onImport=::importPending,onDismiss={showPendingRecordings=false},onCancel={operation?.cancel()})
}
