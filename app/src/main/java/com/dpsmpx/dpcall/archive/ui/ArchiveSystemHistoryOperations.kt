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
import com.dpsmpx.dpcall.ui.MainActivity
import com.dpsmpx.dpcall.telephony.DialEntryActivity
import com.dpsmpx.dpcall.util.CodeValidator
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Called only by the visible statistics dialog. Its effect owns this read and cancels it on exit. */
private suspend fun ArchiveActivity.readCommunicationTopics(window: CommunicationWindow): CommunicationTopicReport {
    val active = archive ?: throw SecurityException("Archive locked")
    val stamp = generation
    val scope = activeHistoryScope
    fun current() = generation == stamp && resumed && unlocked && archive === active && active.isAuthorized() &&
        callsPermitArchive() && showSystemHistory && unifiedHistory && activeHistoryScope === scope
    check(!busy && current())
    val job = currentCoroutineContext().job
    operation = job
    busy = true
    analysisRunning = true
    try {
        val report = withContext(Dispatchers.IO) {
            ArchiveActivity.WRITER.withLock {
                job.ensureActive()
                val recent = if (window.rows.none { it is UnifiedHistoryRow.Peer }) null else try {
                    recentPeerSnapshot()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SecurityException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                active.communicationTopics(window, recent) { !job.isActive || !callsPermitArchive() }
            }
        }
        job.ensureActive()
        check(current())
        return report
    } finally {
        if (stamp == generation && operation === job) {
            busy = false
            analysisRunning = false
            operation = null
        }
    }
}

internal fun ArchiveActivity.openSystemHistory(){
    openSystemHistory(HistorySource.ALL)
}

internal fun ArchiveActivity.openSystemHistory(initialSource:HistorySource){
    val active=archive?:return
    if(busy||!resumed||!active.isAuthorized()||!callsPermitArchive())return
    val stamp=generation
    val requested=requestedHistoryScope
    val autoSave=autoArchivePeers&&resumed
    busy=true;historyPreview=null;historyAdded=null
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val saved=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                Triple(active.systemHistory{!job.isActive},active.systemCallLinks{!job.isActive},active.peerHistory{!job.isActive})
            }}
            val directory=withContext(Dispatchers.IO){
                job.ensureActive()
                try{SystemHistoryDirectory(PhoneContactsRepository(applicationContext).list())}
                catch(e:CancellationException){throw e}
                catch(_:Exception){null}
            }
            val recent=withContext(Dispatchers.IO){
                job.ensureActive()
                if(!active.isAuthorized())throw SecurityException("Archive locked")
                try{recentPeerSnapshot()}
                catch(e:CancellationException){throw e}
                catch(_:Exception){null}
            }
            val archived=if(autoSave&&recent!=null)withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                try{active.savePeerHistory(recent){!job.isActive||!callsPermitArchive()}}
                catch(e:CancellationException){throw e}
                catch(_:Exception){null}
            }}else saved.third
            val protected=archived?:saved.third
            val peers=if(recent==null)null else withContext(Dispatchers.IO){
                try{ArchivedPeerHistory.view(protected,recent){job.ensureActive();if(!active.isAuthorized())throw SecurityException("Archive locked")}}
                catch(e:CancellationException){throw e}
                catch(_:Exception){null}
            }
            if(stamp==generation&&active.isAuthorized()){
                activeHistoryScope=requested
                activeHistorySource=initialSource
                requestedHistoryScope=null
                protectedPeerRows=protected
                recentPeerRows=recent
                peerHistory=peers?:protected
                peerArchivedCount=protected.size
                peerSaveFailed=autoSave&&(archived==null||recent==null)
                peerHistoryUnavailable=peers==null
                unifiedHistory=true
                systemHistory=saved.first
                historyLinkCounts=SystemHistoryDirectory.linkCounts(saved.second)
                historyDirectory=directory?:SystemHistoryDirectory()
                historyContactsUnavailable=directory==null
                showSystemHistory=true
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
        finally{if(stamp==generation)busy=false}
    }
}

private fun ArchiveActivity.scanSystemHistory(){
    val active=archive?:return
    if(busy||!resumed||!active.isAuthorized()||!callsPermitArchive()||!ExperimentalDialer.isHeld(this))return
    if(!SystemCallLogSource.allowed(this)){
        lock()
        historyPermission.launch(Manifest.permission.READ_CALL_LOG)
        return
    }
    val stamp=generation
    busy=true;historySourceOperation=true;historyPreview=null;historyAdded=null
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val result=withContext(Dispatchers.IO){
                SystemCallLogSource.scan(applicationContext){
                    job.ensureActive()
                    if(!active.isAuthorized()||!callsPermitArchive())throw SecurityException("Archive locked")
                }
            }
            if(stamp==generation&&resumed&&active.isAuthorized()&&callsPermitArchive()&&SystemCallLogSource.allowed(this@scanSystemHistory))historyPreview=result
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.system_history_denied}
        finally{if(stamp==generation){busy=false;historySourceOperation=false}}
    }
}

private fun ArchiveActivity.importSystemHistory(plan:SystemHistoryImportPlan){
    val active=archive?:return
    val preview=historyPreview?:return
    if(busy||!resumed||!active.isAuthorized()||!callsPermitArchive()||!SystemCallLogSource.allowed(this))return
    if(!plan.matchesPreview(preview.entries)||plan.expected!=systemHistory){
        historyPreview=null;status=R.string.home_system_import_changed;return
    }
    val stamp=generation
    busy=true;historySourceOperation=true;historyPreview=null
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        fun allowed()=job.isActive&&active.isAuthorized()&&callsPermitArchive()&&SystemCallLogSource.allowed(applicationContext)
        fun checkAccess(){if(!allowed())throw SecurityException("History access lost")}
        try{
            val result=withContext(Dispatchers.IO){
                // Re-read the provider explicitly; never silently replace a confirmed row with a new payload.
                val fresh=SystemCallLogSource.scan(applicationContext,::checkAccess)
                plan.validateSource(fresh.entries)
                ArchiveActivity.WRITER.withLock{
                    checkAccess()
                    val current=active.systemHistory{!allowed()}
                    plan.validateArchive(current)
                    active.importSystemHistory(plan.selected){!allowed()}
                }
            }
            if(stamp==generation&&resumed&&active.isAuthorized()&&callsPermitArchive()){
                systemHistory=result.entries;historyAdded=result.added
            }
        }catch(e:CancellationException){throw e}
        catch(_:IllegalArgumentException){if(stamp==generation)status=R.string.home_system_import_changed}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
        finally{if(stamp==generation){busy=false;historySourceOperation=false}}
    }
}

private fun ArchiveActivity.openSystemCallLinks(entry:SystemCallEntry){
    val active=archive?:return
    if(busy||!active.isAuthorized()||historyPreview!=null)return
    val stamp=generation
    busy=true
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val result=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                val links=active.systemCallLinks{!job.isActive}
                val records=active.list()
                links to records
            }}
            if(stamp==generation&&active.isAuthorized()){
                historyLinks=result.first
                historyLinkCounts=SystemHistoryDirectory.linkCounts(result.first)
                rows=result.second
                val used=result.first.mapTo(HashSet()){it.recordingId}
                historyLinkCandidates=result.second.filter{it.id !in used&&it.p2pOrigin==null}
                historyLinkTarget=entry
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
        finally{if(stamp==generation)busy=false}
    }
}
private fun ArchiveActivity.linkSystemCallRecording(entry:SystemCallEntry,recordingId:UUID){
    val active=archive?:return
    if(busy||!active.isAuthorized()||historyPreview!=null)return
    val stamp=generation
    busy=true
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val next=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.linkSystemCallRecording(SystemCallHistory.key(entry),recordingId){!job.isActive}
            }}
            if(stamp==generation&&active.isAuthorized()){
                historyLinks=next
                historyLinkCounts=SystemHistoryDirectory.linkCounts(next)
                val used=next.mapTo(HashSet()){it.recordingId}
                historyLinkCandidates=rows.filter{it.id !in used&&it.p2pOrigin==null}
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
        finally{if(stamp==generation)busy=false}
    }
}
private fun ArchiveActivity.unlinkSystemCallRecording(entry:SystemCallEntry,recordingId:UUID){
    val active=archive?:return
    if(busy||!active.isAuthorized())return
    val stamp=generation
    busy=true
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val next=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.unlinkSystemCallRecording(SystemCallHistory.key(entry),recordingId){!job.isActive}
            }}
            if(stamp==generation&&active.isAuthorized()){
                historyLinks=next
                historyLinkCounts=SystemHistoryDirectory.linkCounts(next)
                val used=next.mapTo(HashSet()){it.recordingId}
                historyLinkCandidates=rows.filter{it.id !in used&&it.p2pOrigin==null}
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation)status=R.string.archive_io_error}
        finally{if(stamp==generation)busy=false}
    }
}

@Composable private fun ArchiveActivity.SystemCallRecordingLinkDialog(){
    val entry=historyLinkTarget?:return
    ArchiveSystemCallLinkDialog(entry,historyLinks,rows,historyLinkCandidates,historyDirectory,busy,
        onPlayback={record->closeSystemHistory();openPlayback(record)},
        onLink={linkSystemCallRecording(entry,it)},onUnlink={unlinkSystemCallRecording(entry,it)},
        onDismiss=::closeSystemCallLinks,onCancel={operation?.cancel()})
}

/** Handoff only to existing inert dial/peer confirmation UI. Never dispatch a call here. */
private fun ArchiveActivity.redialSystemHistory(entry:SystemCallEntry){
    if(!historyRedialAllowed())return
    val target=HistoryRedial.systemTarget(entry,systemHistory)
    if(target==null){status=R.string.home_history_redial_unavailable;return}
    openHistoryRedial(Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",target,null))
        .setClass(this,DialEntryActivity::class.java))
}

private fun ArchiveActivity.redialPeerHistory(entry:PeerHistoryEntry){
    if(!historyRedialAllowed())return
    val target=HistoryRedial.peerTarget(entry,peerHistory,CodeValidator::isValid)
    if(target==null){status=R.string.home_history_redial_unavailable;return}
    openHistoryRedial(Intent(this,MainActivity::class.java).setAction(MainActivity.ACTION_ADD_CONTACT)
        .putExtra(MainActivity.EXTRA_CODE,target))
}

private fun ArchiveActivity.historyRedialAllowed():Boolean=
    HistoryRedial.canOpen(showSystemHistory,historyPreview==null,resumed,busy,archive?.isAuthorized()==true,callsPermitArchive())

private fun ArchiveActivity.openHistoryRedial(intent:Intent){
    if(!historyRedialAllowed())return
    // Revoke the archive before leaving; no sensitive history screen survives the handoff.
    lock()
    try{startActivity(intent);finish()}
    catch(_:RuntimeException){status=R.string.home_history_redial_unavailable}
}

internal fun ArchiveActivity.closeSystemHistory(){
    clearContactContext()
    clearContactQuestion()
    clearPrivateContactNotes()
    activeHistoryScope=null
    activeHistorySource=HistorySource.ALL
    requestedHistoryScope=null
    showSystemHistory=false
    unifiedHistory=false
    peerHistory=emptyList()
    peerHistoryUnavailable=false
    protectedPeerRows=emptyList()
    recentPeerRows=null
    peerArchivedCount=0
    peerSaveFailed=false
    systemHistory=emptyList()
    historyPreview=null
    historyAdded=null
    historyDirectory=SystemHistoryDirectory()
    historyLinkCounts=emptyMap()
    historyContactsUnavailable=false
    closeSystemCallLinks()
}

private fun ArchiveActivity.closeSystemCallLinks(){
    historyLinkTarget=null
    historyLinks=emptyList()
    historyLinkCandidates=emptyList()
}

@Composable internal fun ArchiveActivity.SystemHistoryDialog(){
    if(contactQuestionOpen){
        ContactQuestionDialog(contactQuestionReport,contactQuestionFailed,contactQuestionSourceChanged,busy,
            onQuery=::askContactQuestion,onClear=::clearContactQuestionResult,onSource=::openContactQuestionSource,
            onDismiss={if(!busy)clearContactQuestion()},onCancel={operation?.cancel();clearContactQuestionResult()})
        return
    }
    if(privateNotesOpen){
        val scope=activeHistoryScope
        if(scope!=null)PrivateContactNotesDialog(scope,privateNotesRows,privateNotesFailed,busy,
            onSave=::savePrivateContactNote,onDismiss={if(!busy)clearPrivateContactNotes()},
            onCancel={operation?.cancel();clearPrivateContactNotes()})
        return
    }
    if(contactContextOpen){
        ContactContextDialog(contactContextReport,contactContextFailed,busy,
            onSource={id->
                if(!busy&&resumed&&archive?.isAuthorized()==true&&callsPermitArchive()){
                    closeSystemHistory()
                    navigateRelated(id,null)
                }
            },onDismiss={if(!busy)clearContactContext()},onCancel={operation?.cancel();clearContactContext()})
        return
    }
    ArchiveSystemHistoryDialog(historyPreview,systemHistory,historyDirectory,historyLinkCounts,
        unifiedHistory,historyContactsUnavailable,historyAdded,busy,
        canScan={ExperimentalDialer.isHeld(this@SystemHistoryDialog)},onScan=::scanSystemHistory,
        onImport=::importSystemHistory,onDiscardPreview={historyPreview=null},
        onUnified={unifiedHistory=true},onLinks=::openSystemCallLinks,onRedial=::redialSystemHistory,
        onDismiss=::closeSystemHistory,onCancel={operation?.cancel()},
        linksContent={if(historyLinkTarget!=null)SystemCallRecordingLinkDialog()},
        unifiedContent={
        UnifiedHistoryDialog(systemHistory,peerHistory,historyDirectory,historyLinkCounts,
            peerHistoryUnavailable,historyContactsUnavailable,busy,activeHistoryScope,rows,
            onTopics=::readCommunicationTopics,
            peerArchivedCount=peerArchivedCount,peerSaveFailed=peerSaveFailed,onSavePeers=::saveRecentPeerHistory,
            protectedRows=protectedPeerRows,recentRows=recentPeerRows,autoArchive=autoArchivePeers,onAutoArchive=::configurePeerAutoArchive,onRemoveProtected=::removeProtectedPeerHistory,onRemoveRecent=::removeRecentPeerHistory,
            onPeerPlayback={record->closeSystemHistory();openPlayback(record)},
            onPeerTranscript={record->closeSystemHistory();loadTranscript(record)},
            onClearScope={activeHistoryScope=null},onContactContext=::analyzeContactContext,onPrivateNotes=::openPrivateContactNotes,onContactQuestion=::openContactQuestion,
            onManage={activeHistoryScope=null;unifiedHistory=false},
            onLinks={entry->openSystemCallLinks(entry)},
            onSystemRedial=::redialSystemHistory,onPeerRedial=::redialPeerHistory,
            onDismiss={if(!busy)closeSystemHistory()},initialSource=activeHistorySource)
        })
}
