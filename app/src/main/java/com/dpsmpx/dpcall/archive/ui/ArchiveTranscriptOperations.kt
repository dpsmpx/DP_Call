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

internal fun ArchiveActivity.loadTranscript(record: ArchiveRecording) {
    clearTranscriptNavigation()
    clearQuestion()
    conversationNotes=null
    signalQuality=null
    asrPerformance=null
    suggestionBatch=null
    suggestionRecord=null
    val active = archive ?: return
    if (busy || !active.isAuthorized()) return
    val stamp = generation
    busy = true
    status = null
    operation = lifecycleScope.launch {
        try {
            val result = withContext(Dispatchers.IO) { active.transcript(record.id) to VoskModelRepository(this@loadTranscript).speakerVerified{!active.isAuthorized()} }
            val text=result.first
            if (stamp == generation && active.isAuthorized()) {
                searchMode = false
                hits = emptyList()
                searched = false
                selectedTranscript = record to text
                speakerAvailable=result.second
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { if (stamp == generation) status = R.string.archive_io_error }
        finally { if (stamp == generation) busy = false }
    }
}


internal fun ArchiveActivity.correctTranscript(record:ArchiveRecording,index:Int,segment:TranscriptSegment,replacement:String?){
    val active=archive?:return
    if(busy||!resumed||!active.isAuthorized()||!callsPermitArchive()||selectedTranscript?.first?.id!=record.id)return
    val stamp=generation
    busy=true;status=null
    operation=lifecycleScope.launch{
        try{
            val updated=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.correctTranscript(record.id,index,TaskSourceFingerprint.of(segment),replacement)
            }}
            if(stamp==generation&&active.isAuthorized()&&selectedTranscript?.first?.id==record.id){
                selectedTranscript=record to updated
                clearQuestion()
                conversationNotes=null
                suggestionBatch=null;suggestionRecord=null;taskProposal=null
                hits=emptyList();searched=false
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
        finally{if(stamp==generation)busy=false}
    }
}

internal fun ArchiveActivity.changeSpeaker(record:ArchiveRecording,index:Int,segment:TranscriptSegment,number:Int?) {
    val active=archive ?: return
    if(busy || !active.isAuthorized())return
    val stamp=generation
    busy=true
    status=null
    operation=lifecycleScope.launch {
        try {
            val updated=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.labelSpeaker(record.id,index,TaskSourceFingerprint.of(segment),number)
            }}
            if(stamp==generation && active.isAuthorized() && selectedTranscript?.first?.id==record.id) {
                selectedTranscript=record to updated
                clearQuestion()
                conversationNotes=null
                suggestionBatch=null
                suggestionRecord=null
            }
        } catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
        finally{if(stamp==generation)busy=false}
    }
}


internal fun ArchiveActivity.clearTranscriptNavigation(){
    searchInput=ArchiveSearchInput();searchPosition=ArchiveSearchPosition()
    taskReturn=false;searchReturn=false;transcriptAnchor=null
    invalidateSearchResults()
}
internal fun ArchiveActivity.invalidateSearchResults(){
    hits=emptyList();searched=false;searchPosition=ArchiveSearchPosition()
    searchMetadataFailures=0;searchTranscriptFailures=0
}
internal fun ArchiveActivity.updateSearchInput(input:ArchiveSearchInput){
    if(busy||input==searchInput)return
    searchInput=input
    invalidateSearchResults()
}
internal fun ArchiveActivity.returnToSearch(){
    if(busy||!resumed||!searchReturn||archive?.isAuthorized()!=true||!callsPermitArchive())return
    clearQuestion()
    conversationNotes=null;suggestionBatch=null;suggestionRecord=null
    selectedTranscript=null;transcriptAnchor=null;searchReturn=false
    searchMode=true
    // Do not display a potentially stale result list after returning from an editor.
    val input=searchInput
    val position=searchPosition
    searchTranscripts(input.query,input.phraseOnly,input.fileQuery,input.speaker,position)
}
internal fun ArchiveActivity.openSearchHit(hit:TranscriptHit,position:ArchiveSearchPosition){
    val active=archive?:return
    if(busy||!resumed||!searchMode||!searched||hit !in hits||!active.isAuthorized()||!callsPermitArchive())return
    val stamp=generation
    busy=true;archiveNavigationRunning=true;status=null
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val source=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                val record=active.inspectCatalog().records.singleOrNull{it.id==hit.recordingId}
                val transcript=record?.let{active.transcript(it.id)}
                val index=transcript?.let{ArchiveSearchNavigation.exactIndex(hit,it){job.ensureActive()
                    if(!active.isAuthorized()||!callsPermitArchive())throw SecurityException("Archive unavailable")
                }}
                if(record==null||transcript==null||index==null)null
                else Triple(record,transcript,index) to VoskModelRepository(this@openSearchHit).speakerVerified{!job.isActive||!active.isAuthorized()}
            }}
            if(stamp==generation&&resumed&&searchMode&&active.isAuthorized()&&callsPermitArchive()){
                if(source==null){invalidateSearchResults();status=R.string.home_search_source_changed}
                else{
                    clearQuestion();conversationNotes=null;signalQuality=null;asrPerformance=null
                    suggestionBatch=null;suggestionRecord=null;taskProposal=null
                    searchPosition=position
                    searchReturn=true;transcriptAnchor=source.first.third
                    searchMode=false;hits=emptyList();searched=false
                    selectedTranscript=source.first.first to source.first.second
                    speakerAvailable=source.second
                }
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation&&resumed){invalidateSearchResults();status=R.string.home_search_source_changed}}
        finally{if(stamp==generation){busy=false;archiveNavigationRunning=false}}
    }
}

internal fun ArchiveActivity.searchTranscripts(query: String, phraseOnly: Boolean, fileQuery: String,speaker:Int,
    restore:ArchiveSearchPosition=ArchiveSearchPosition()) {
    val active = archive ?: return
    if (busy || !resumed || !searchMode || query.isBlank() || !active.isAuthorized()||!callsPermitArchive()) return
    val input=ArchiveSearchInput(query,phraseOnly,fileQuery,speaker)
    val stamp = generation
    searchInput=input
    busy = true
    archiveNavigationRunning=true
    invalidateSearchResults()
    status = null
    operation = lifecycleScope.launch {
        val worker = currentCoroutineContext().job
        try {
            val result = withContext(Dispatchers.IO) {
                val ids = if (fileQuery.isBlank()) null else ArchiveCatalog.filter(active.inspectCatalog().records,fileQuery).map { it.id }.toSet()
                active.searchAvailableTranscripts(query,TranscriptSearchFilter(ids,phraseOnly,speaker.takeIf{it>0},speaker<0),cancelled = { !worker.isActive||!callsPermitArchive() })
            }
            if (stamp == generation && resumed && searchMode && searchInput==input && active.isAuthorized()&&callsPermitArchive()) {
                hits = result.hits; searchMetadataFailures=result.metadataFailures; searchTranscriptFailures=result.transcriptFailures
                searchPosition=restore.clamped(hits.size);searched = true
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { if (stamp == generation&&resumed) status = R.string.archive_io_error }
        finally { if (stamp == generation){busy = false;archiveNavigationRunning=false} }
    }
}
