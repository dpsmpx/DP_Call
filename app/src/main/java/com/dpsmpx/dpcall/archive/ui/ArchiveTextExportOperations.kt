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
import com.dpsmpx.dpcall.archive.platform.AndroidRangeDecoder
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
import com.dpsmpx.dpcall.archive.ui.ArchiveActivity.TextExportRequest
import com.dpsmpx.dpcall.archive.ui.ArchiveActivity.TextExportSelection

internal fun ArchiveActivity.acceptTextExport(format:TranscriptExportFormat,uri:Uri?){
    val request=textExportPicker
    textExportPicker=null
    lock()
    if(request!=null&&request.format==format&&uri!=null&&uri.scheme=="content"&&callsPermitArchive()&&
        SystemClock.elapsedRealtime()-request.issued in 0..300_000L){
        textExportSelection=TextExportSelection(request,uri)
    }
}
internal fun ArchiveActivity.chooseTextExport(record:ArchiveRecording,format:TranscriptExportFormat){
    if(format.isAudio||busy||!resumed||archive?.isAuthorized()!=true||!callsPermitArchive()||selectedTranscript?.first?.id!=record.id||
        selectedTranscript?.second==null||textExportPicker!=null||backupPicker!=null)return
    val request=TextExportRequest(record.id,format,vault.archiveRoot.absolutePath,SystemClock.elapsedRealtime())
    lock()
    textExportPicker=request
    try{
        val name="DP_Call_transcript."+format.extension
        launchTextExportPicker(format,name)
    }catch(_:Exception){textExportPicker=null;status=R.string.archive_io_error}
}
private fun ArchiveActivity.launchTextExportPicker(format:TranscriptExportFormat,name:String){
    when(format){
        TranscriptExportFormat.TXT->textPicker.launch(name)
        TranscriptExportFormat.MARKDOWN->markdownPicker.launch(name)
        TranscriptExportFormat.JSON->jsonPicker.launch(name)
        TranscriptExportFormat.SRT->srtPicker.launch(name)
        TranscriptExportFormat.VTT->vttPicker.launch(name)
        TranscriptExportFormat.WAV->wavPicker.launch(name)
    }
}
internal fun ArchiveActivity.chooseAnalysisExport(record:ArchiveRecording,template:ConversationAnalysisTemplate,
    report:ConversationNotes,format:TranscriptExportFormat){
    val active=archive?:return
    if(format !in TranscriptExportFormat.analysisFormats||busy||!resumed||!notesTemplateOpen||!active.isAuthorized()||!callsPermitArchive()||
        selectedTranscript?.first!=record||conversationNotes!=report||textExportPicker!=null||backupPicker!=null)return
    val stamp=generation
    busy=true;analysisRunning=true;status=null
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        var plan:AnalysisExportPlan?=null
        try{
            plan=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.prepareAnalysisExport(record,template,report,format){!job.isActive||!callsPermitArchive()}
            }}
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation&&notesTemplateOpen){conversationNotes=null;notesSourceChanged=true}}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
        val prepared=plan?:return@launch
        if(stamp!=generation||!resumed||!notesTemplateOpen||!active.isAuthorized()||!callsPermitArchive()||
            conversationNotes!=report||selectedTranscript?.first!=record||textExportPicker!=null||backupPicker!=null)return@launch
        val request=TextExportRequest(record.id,format,vault.archiveRoot.absolutePath,SystemClock.elapsedRealtime(),prepared)
        // The handoff contains only a category selection, identifier and digest.
        lock()
        textExportPicker=request
        try{
            val name="DP_Call_analysis."+format.extension
            launchTextExportPicker(format,name)
        }catch(_:Exception){textExportPicker=null;status=R.string.archive_io_error}
    }
}
internal fun ArchiveActivity.chooseRangeExport(record:ArchiveRecording,range:AudioExportRange,format:TranscriptExportFormat){
    val active=archive?:return
    if(busy||audioNavigationRunning||!audioNavigationOpen||!ready||!resumed||playbackSeeking||
        !active.isAuthorized()||!callsPermitArchive()||playingRecord!=record||range.endMs>durationMs||
        textExportPicker!=null||backupPicker!=null)return
    val stamp=generation
    busy=true;analysisRunning=true;status=null
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        var plan:RangeExportPlan?=null
        try{
            plan=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                val cancelled={!job.isActive||!callsPermitArchive()}
                if(format.isAudio&&!record.displayName.endsWith(".wav",ignoreCase=true))
                    active.prepareDecodedRangeExport(record,range,cancelled)
                else active.prepareRangeExport(record,range,format,cancelled)
            }}
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.home_range_export_failed}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
        val prepared=plan?:return@launch
        if(stamp!=generation||!resumed||!audioNavigationOpen||playingRecord!=record||
            !active.isAuthorized()||!callsPermitArchive()||textExportPicker!=null||backupPicker!=null)return@launch
        val request=TextExportRequest(record.id,format,vault.archiveRoot.absolutePath,SystemClock.elapsedRealtime(),range=prepared)
        lock()
        textExportPicker=request
        try{launchTextExportPicker(format,"DP_Call_excerpt."+format.extension)}
        catch(_:Exception){textExportPicker=null;status=R.string.archive_io_error}
    }
}
private fun ArchiveActivity.runTextExport(selection:TextExportSelection){
    val active=archive?:return
    if(busy||!resumed||!active.isAuthorized()||!callsPermitArchive()||textExportSelection!=selection)return
    val request=selection.request
    textExportSelection=null
    if(vault.archiveRoot.absolutePath!=request.root||SystemClock.elapsedRealtime()-request.issued !in 0..300_000L){
        status=R.string.archive_text_export_failed;return
    }
    val stamp=generation
    busy=true;textExportRunning=true;status=null
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                val cancelled={!job.isActive||!callsPermitArchive()||!active.isAuthorized()}
                if(cancelled())throw CancellationException("Export cancelled")
                val plan=request.analysis
                val range=request.range
                if(range!=null){
                    require(range.recordingId==request.id&&range.format==request.format&&plan==null)
                    val open={
                        if(cancelled())throw CancellationException("Export cancelled")
                        (contentResolver.openOutputStream(selection.uri,"wt")?:throw java.io.IOException("Destination unavailable")).buffered(8192)
                    }
                    if(range.decodedAudio)AndroidRangeDecoder.write(active,range,open,cancelled)
                    else active.writeRangeExport(range,open,cancelled)
                }else if(plan!=null){
                    require(plan.recordingId==request.id&&plan.format==request.format)
                    // Resolve before touching destination; no stale report is written.
                    val bytes=active.resolveAnalysisExport(plan,cancelled)
                    try{
                        if(cancelled())throw CancellationException("Export cancelled")
                        (contentResolver.openOutputStream(selection.uri,"wt")?:throw java.io.IOException("Destination unavailable")).use{out->
                            var offset=0
                            while(offset<bytes.size){
                                if(cancelled())throw CancellationException("Export cancelled")
                                val n=minOf(8192,bytes.size-offset);out.write(bytes,offset,n);offset+=n
                            }
                            if(cancelled())throw CancellationException("Export cancelled")
                            out.flush()
                        }
                    }finally{bytes.fill(0)}
                }else{
                    val current=requireNotNull(active.transcript(request.id))
                    if(request.format.isSubtitle)SubtitleExport.validate(current){
                        if(cancelled())throw CancellationException("Export cancelled")
                    }
                    if(cancelled())throw CancellationException("Export cancelled")
                    (contentResolver.openOutputStream(selection.uri,"wt")?:throw java.io.IOException("Destination unavailable")).buffered(8192).use{
                        active.exportTranscript(request.id,request.format,it,cancelled)
                    }
                }
                if(cancelled())throw CancellationException("Export cancelled")
            }}
            if(stamp==generation&&active.isAuthorized())status=R.string.archive_text_export_done
        }catch(e:CancellationException){if(stamp==generation)status=R.string.archive_text_export_failed;throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_text_export_failed}
        finally{if(stamp==generation){busy=false;textExportRunning=false}}
    }
}
@Composable internal fun ArchiveActivity.TextExportControls(){
    val selection=textExportSelection?:return
    ArchiveTextExportControls(selection.request.format.extension,unlocked,busy,awaitingCredential,
        analysis=selection.request.analysis!=null,subtitle=selection.request.format.isSubtitle,
        range=selection.request.range!=null,
        onExport={runTextExport(selection)},onCancel={textExportSelection=null})
}
