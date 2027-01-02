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
            val result = withContext(Dispatchers.IO) { active.transcriptVersions(record.id) to VoskModelRepository(this@loadTranscript).speakerVerified{!active.isAuthorized()} }
            val text=result.first?.active
            if (stamp == generation && active.isAuthorized()) {
                searchMode = false
                searchReport = null
                previousTranscriptFor = record.id.takeIf { result.first?.previous != null }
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
                searchReport = null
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
    searchReport = null;searchPosition=ArchiveSearchPosition()
    if (status == R.string.archive_search_labels_error || status == R.string.archive_search_links_error) status = null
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
    searchTranscripts(searchInput, searchPosition)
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
                val versions = record?.let { active.transcriptVersions(it.id) }
                val transcript = versions?.active
                val index=transcript?.let{ArchiveSearchNavigation.exactIndex(hit,it){job.ensureActive()
                    if(!active.isAuthorized()||!callsPermitArchive())throw SecurityException("Archive unavailable")
                }}
                if(record==null||transcript==null||index==null)null
                else Triple(record,versions,index) to VoskModelRepository(this@openSearchHit).speakerVerified{!job.isActive||!active.isAuthorized()}
            }}
            if(stamp==generation&&resumed&&searchMode&&active.isAuthorized()&&callsPermitArchive()){
                if(source==null){invalidateSearchResults();status=R.string.home_search_source_changed}
                else{
                    clearQuestion();conversationNotes=null;signalQuality=null;asrPerformance=null
                    suggestionBatch=null;suggestionRecord=null;taskProposal=null
                    searchPosition=position
                    searchReturn=true;transcriptAnchor=source.first.third
                    searchMode=false;searchReport = null
                    previousTranscriptFor = source.first.first.id.takeIf { source.first.second.previous != null }
                    selectedTranscript = source.first.first to source.first.second.active
                    speakerAvailable=source.second
                }
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation&&resumed){invalidateSearchResults();status=R.string.home_search_source_changed}}
        finally{if(stamp==generation){busy=false;archiveNavigationRunning=false}}
    }
}

internal fun ArchiveActivity.searchTranscripts(input: ArchiveSearchInput,
    restore: ArchiveSearchPosition = ArchiveSearchPosition()) {
    val active = archive ?: return
    if (busy || !resumed || !searchMode || input.query.isBlank() || !active.isAuthorized() || !callsPermitArchive()) return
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
                active.searchAvailableTranscripts(input) { !worker.isActive || !callsPermitArchive() }
            }
            if (stamp == generation && resumed && searchMode && searchInput==input && active.isAuthorized()&&callsPermitArchive()) {
                searchReport = result
                searchPosition = restore.clamped(result.hits.size)
            }
        } catch (e: CancellationException) { throw e }
        catch (_: SearchLinksUnavailableException) {
            if (stamp == generation && resumed) status = R.string.archive_search_links_error
        }
        catch (_: SearchLabelsUnavailableException) {
            if (stamp == generation && resumed) status = R.string.archive_search_labels_error
        }
        catch (_: Exception) { if (stamp == generation&&resumed) status = R.string.archive_io_error }
        finally { if (stamp == generation){busy = false;archiveNavigationRunning=false} }
    }
}
