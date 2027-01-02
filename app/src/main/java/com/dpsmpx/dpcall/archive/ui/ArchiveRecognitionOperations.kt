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
import com.dpsmpx.dpcall.webrtc.NoiseLevel
import com.dpsmpx.dpcall.archive.platform.ArchiveFilterFailure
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
import com.dpsmpx.dpcall.archive.ui.ArchiveActivity.AsrRunReport

internal fun ArchiveActivity.models() {
    if (!busy) startActivity(Intent(this,AsrModelsActivity::class.java))
}


internal fun ArchiveActivity.transcribe(record: ArchiveRecording,diarize:Boolean=false,normalize:Boolean=false, noise: NoiseLevel = NoiseLevel.OFF) {
    clearQuestion()
    conversationNotes=null
    suggestionBatch=null
    suggestionRecord=null
    val active = archive ?: return
    if (busy || !active.isAuthorized()) return
    signalQuality=null
    asrPerformance=null
    closePlayer()
    val stamp = generation
    busy = true
    transcribing = true
    asrSegments = 0
    status = null
    operation = lifecycleScope.launch {
        val worker = currentCoroutineContext().job
        try {
            val result = withContext(Dispatchers.IO) {
                ArchiveActivity.WRITER.withLock {
                    val repo = VoskModelRepository(this@transcribe)
                    val cancelled = { !worker.isActive || !active.isAuthorized() || !callsPermitArchive() }
                    var segments = 0
                    var quality:PcmSignalQuality?=null
                    var performance:AsrPerformance?=null
                    var setupNanos=0L
                    repo.withEngine(cancelled,diarize,normalize,onQuality={quality=it},
                        onPerformance={performance=it},onModelReady={setupNanos=it},noise=noise) { engine ->
                        TranscriptionRunner(active).run(listOf(record.id),engine,cancelled,
                            onSegment = { _,_ ->
                                val count = ++segments
                                runOnUiThread { if (stamp == generation && transcribing) asrSegments = count }
                            })
                    }
                    Triple(active.transcript(record.id),repo.speakerVerified(cancelled),quality to performance?.let{AsrRunReport(record.id,it,setupNanos,diarize,noise)})
                }
            }
            if (stamp == generation && active.isAuthorized()) {
                searchMode = false
                searchReport = null
                selectedTranscript = record to result.first
                speakerAvailable=result.second
                signalQuality=result.third.first?.let{record.id to it}
                asrPerformance=result.third.second
            }
        } catch (e: CancellationException) {
            if (stamp == generation) status = R.string.archive_asr_cancelled
            throw e
        } catch (_: ArchiveFilterFailure) {
            if (stamp == generation) status = R.string.archive_filter_asr_error
        } catch (_: Exception) { if (stamp == generation) status = R.string.archive_asr_error }
        catch (_: LinkageError) { if (stamp == generation) status = R.string.archive_asr_error }
        finally { if (stamp == generation) { busy = false; transcribing = false } }
    }
}
