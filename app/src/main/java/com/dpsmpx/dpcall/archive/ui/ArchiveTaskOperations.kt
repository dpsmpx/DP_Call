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

internal fun ArchiveActivity.findTaskSuggestions(record:ArchiveRecording) {
    val active=archive ?: return
    if(busy || !resumed || !callsPermitArchive() || !active.isAuthorized() || selectedTranscript?.first!=record) return
    val stamp=generation
    busy=true
    status=null
    suggestionBatch=null
    suggestionRecord=null
    operation=lifecycleScope.launch {
        val worker=currentCoroutineContext().job
        try {
            val result=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock {
                active.suggestTasks(record.id,{!worker.isActive || !callsPermitArchive()})
            }}
            if(stamp==generation && resumed && callsPermitArchive() && active.isAuthorized() && selectedTranscript?.first==record) {
                suggestionRecord=record.id
                suggestionBatch=result
            }
        } catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation) status=R.string.archive_io_error}
        finally{if(stamp==generation) busy=false}
    }
}

internal fun ArchiveActivity.taskWork(updatePlan:Boolean=true,action: (AuthorizedArchive)->PrivateTaskLedger) {
    val active=archive ?: return
    if (busy || !resumed || !callsPermitArchive() || !active.isAuthorized()) return
    val stamp=generation
    busy=true
    status=null
    operation=lifecycleScope.launch {
        try {
            val ledger=withContext(Dispatchers.IO) { ArchiveActivity.WRITER.withLock {
                currentCoroutineContext().ensureActive()
                if(!callsPermitArchive() || !active.isAuthorized())throw CancellationException()
                val refresh=updatePlan && reminders.enabled()
                if(refresh) reminders.invalidate()
                // A stale proposal can fail after invalidation. Rebuild only from the
                // authenticated ledger so unrelated reminders are not lost on rejection.
                var updated:PrivateTaskLedger?=null
                try {
                    action(active).also { updated=it }
                } finally {
                    if(refresh && active.isAuthorized()){
                        val current=updated ?: active.tasks()
                        reminders.replace(PrivateReminderPlan.from(current,java.time.ZoneId.systemDefault(),java.time.Instant.now()))
                    }
                }
            } }
            if (stamp==generation && active.isAuthorized()) {
                taskLedger=ledger;remindersEnabled=reminders.enabled()
                val confirmed=ledger.tasks.mapNotNull{it.evidence}.toSet()
                suggestionBatch=suggestionBatch?.let{batch->batch.copy(items=batch.items.filterNot{it.proposal.evidence in confirmed})}
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { if (stamp==generation) status=R.string.archive_io_error }
        finally { if (stamp==generation) busy=false }
    }
}

internal fun ArchiveActivity.toggleReminders(enable:Boolean) {
    if(archive?.isAuthorized()!=true || busy) return
    if(enable && !reminders.permitted()) {
        if(android.os.Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(this,android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),7413)
        status=R.string.archive_reminder_permission
        return
    }
    taskWork(updatePlan=false) { active ->
        val ledger=active.tasks()
        check(active.isAuthorized())
        reminders.setEnabled(enable)
        if(enable && active.isAuthorized()) reminders.replace(PrivateReminderPlan.from(ledger,java.time.ZoneId.systemDefault(),java.time.Instant.now()))
        ledger
    }
}
internal fun ArchiveActivity.checkTaskEvidence(id:String){
    val active=archive?:return
    if(busy||!resumed||!active.isAuthorized()||!callsPermitArchive())return
    val stamp=generation
    busy=true;evidenceReview=null
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val result=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{active.reviewTaskEvidence(id){!job.isActive||!callsPermitArchive()}}}
            if(stamp==generation&&active.isAuthorized()&&taskMode)evidenceReview=result
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
        finally{if(stamp==generation)busy=false}
    }
}
internal fun ArchiveActivity.showTasks() {
    clearQuestion()
    conversationNotes=null
    searchMode=false
    selectedTranscript=null
    clearSearchNavigation()
    taskMode=true
    suggestionBatch=null
    suggestionRecord=null
    taskWork { it.tasks() }
}
