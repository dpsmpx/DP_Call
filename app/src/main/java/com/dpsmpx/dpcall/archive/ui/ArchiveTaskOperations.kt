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
internal enum class TaskSourceAction { REVIEW, OPEN, PLAY }

internal fun ArchiveActivity.accessTaskSource(expected: CallTask, action: TaskSourceAction) {
    val active = archive ?: return
    if (busy || !resumed || !taskMode || !active.isAuthorized() || !callsPermitArchive()) return
    if (expected !in taskLedger.tasks) return
    val evidence = expected.evidence ?: return
    // Older tasks only support explicit playback at a saved time, without a verified quote.
    if (action == TaskSourceAction.PLAY && expected.sourceFingerprint == null) {
        rows.singleOrNull { it.id == evidence.recordingId }?.let { playAt(it, evidence.startMs) }
        return
    }
    val stamp = generation
    fun current() = stamp == generation && resumed && taskMode && active.isAuthorized() && callsPermitArchive()
    busy = true
    archiveNavigationRunning = true
    evidenceReview = null
    status = null
    operation = lifecycleScope.launch {
        val job = currentCoroutineContext().job
        val cancelled = { !job.isActive || !callsPermitArchive() }
        val lookup = try {
            withContext(Dispatchers.IO) {
                ArchiveActivity.WRITER.withLock {
                    val result = active.resolveTaskSource(expected, cancelled)
                    val speaker = result is TaskSourceResult.Found && action == TaskSourceAction.OPEN &&
                        VoskModelRepository(this@accessTaskSource).speakerVerified { cancelled() || !active.isAuthorized() }
                    result to speaker
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (current()) status = R.string.archive_io_error
            return@launch
        } finally {
            if (stamp == generation) {
                busy = false
                archiveNavigationRunning = false
            }
        }
        if (!current() || !job.isActive || expected !in taskLedger.tasks) return@launch
        when (val result = lookup.first) {
            is TaskSourceResult.Rejected -> evidenceReview = TaskEvidenceReview(result.status)
            is TaskSourceResult.Found -> when (action) {
                TaskSourceAction.REVIEW -> evidenceReview = TaskEvidenceReview(TaskEvidenceStatus.CURRENT,
                    result.transcript.segments[result.index].text)
                TaskSourceAction.PLAY -> playAt(result.recording, evidence.startMs)
                TaskSourceAction.OPEN -> {
                    clearQuestion()
                    conversationNotes = null
                    signalQuality = null
                    asrPerformance = null
                    suggestionBatch = null
                    suggestionRecord = null
                    taskProposal = null
                    taskReturn = true
                    transcriptAnchor = result.index
                    taskMode = false
                    previousTranscriptFor = result.recording.id.takeIf { result.hasPrevious }
                    selectedTranscript = result.recording to result.transcript
                    speakerAvailable = lookup.second
                }
            }
        }
    }
}

internal fun ArchiveActivity.showTasks() {
    if (busy || !resumed || archive?.isAuthorized() != true || !callsPermitArchive()) return
    clearQuestion()
    conversationNotes=null
    val returning = taskReturn
    searchMode=false
    selectedTranscript=null
    clearTranscriptNavigation()
    taskMode=true
    suggestionBatch=null
    suggestionRecord=null
    taskWork(updatePlan=!returning) { it.tasks() }
}
