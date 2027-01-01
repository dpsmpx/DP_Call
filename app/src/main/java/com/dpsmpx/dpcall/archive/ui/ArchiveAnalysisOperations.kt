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

internal fun ArchiveActivity.clearQuestion(){
    clearContactContext()
    clearContactQuestion()
    clearPrivateContactNotes()
    questionOpen=false;localReply=null;questionReport=null;questionFailed=false
    archiveQuestionOpen=false;archiveQuestionReport=null;archiveQuestionFailed=false
    relatedOpen=false;relatedReport=null;relatedFailed=false
    comparisonOpen=false;comparisonReport=null;comparisonFailed=false
    notesTemplateOpen=false;conversationNotes=null;notesSourceChanged=false
    savedAnalysisTemplates=null;savedAnalysisTemplatesFailed=false
}
internal fun ArchiveActivity.clearContactContext(){
    contactContextOpen=false;contactContextReport=null;contactContextFailed=false
}

internal fun ArchiveActivity.clearContactQuestion(){
    contactQuestionOpen=false;clearContactQuestionResult()
}
internal fun ArchiveActivity.clearContactQuestionResult(){
    contactQuestionReport=null;contactQuestionFailed=false;contactQuestionSourceChanged=false
}
internal fun ArchiveActivity.openContactQuestion(){
    if(busy||!resumed||!showSystemHistory||!unifiedHistory||activeHistoryScope==null||
        archive?.isAuthorized()!=true||!callsPermitArchive())return
    clearContactQuestionResult();contactQuestionOpen=true
}
private suspend fun ArchiveActivity.contactQuestionRecent(scope:HistoryContactScope):List<PeerHistoryEntry>?=
    if(scope.includesPeer)try{recentPeerSnapshot()}
        catch(e:CancellationException){throw e}
        catch(e:SecurityException){throw e}
        catch(_:Exception){null}
    else null
internal fun ArchiveActivity.askContactQuestion(question:String,fileQuery:String){
    val active=archive?:return
    val scope=activeHistoryScope?:return
    if(busy||!resumed||!contactQuestionOpen||!showSystemHistory||!unifiedHistory||
        !active.isAuthorized()||!callsPermitArchive())return
    if(question.isBlank()||question.length>RussianQuestionRetriever.MAX_QUERY||
        fileQuery.length>ArchiveQuestionSearch.MAX_FILE_QUERY)return
    val stamp=generation
    clearContactQuestionResult();busy=true;analysisRunning=true
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val report=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.questionContact(scope,contactQuestionRecent(scope),question,fileQuery){!job.isActive||!callsPermitArchive()}
            }}
            if(stamp==generation&&resumed&&contactQuestionOpen&&activeHistoryScope===scope&&
                active.isAuthorized()&&callsPermitArchive())contactQuestionReport=report
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation&&contactQuestionOpen)contactQuestionFailed=true}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
    }
}
internal fun ArchiveActivity.openContactQuestionSource(hit:ArchiveQuestionMatch){
    val active=archive?:return
    val scope=activeHistoryScope?:return
    val report=contactQuestionReport?:return
    if(busy||!resumed||!contactQuestionOpen||!showSystemHistory||!unifiedHistory||
        !active.isAuthorized()||!callsPermitArchive()||hit !in report.result.matches)return
    val stamp=generation
    busy=true;analysisRunning=true;contactQuestionSourceChanged=false
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        var record:ArchiveRecording?=null
        try{
            record=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.contactQuestionSource(scope,contactQuestionRecent(scope),hit){!job.isActive||!callsPermitArchive()}
            }}
            if(record==null&&stamp==generation&&contactQuestionOpen){
                contactQuestionReport=null;contactQuestionSourceChanged=true
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation&&contactQuestionOpen){
            contactQuestionReport=null;contactQuestionSourceChanged=true
        }}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
        val current=record
        if(current!=null&&stamp==generation&&resumed&&contactQuestionOpen&&activeHistoryScope===scope&&
            active.isAuthorized()&&callsPermitArchive()){
            closeSystemHistory()
            loadTranscript(current)
        }
    }
}

internal fun ArchiveActivity.clearPrivateContactNotes(){
    privateNotesOpen=false;privateNotesRows=null;privateNotesFailed=false
}

internal fun ArchiveActivity.openPrivateContactNotes(){
    val active=archive?:return
    val scope=activeHistoryScope?:return
    if(busy||!resumed||!showSystemHistory||!unifiedHistory||!active.isAuthorized()||!callsPermitArchive())return
    val stamp=generation
    privateNotesOpen=true;privateNotesRows=null;privateNotesFailed=false
    busy=true;analysisRunning=true
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val rows=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.contactNotes(scope){!job.isActive||!callsPermitArchive()}
            }}
            if(stamp==generation&&resumed&&privateNotesOpen&&activeHistoryScope===scope&&active.isAuthorized()&&callsPermitArchive())
                privateNotesRows=rows
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation&&privateNotesOpen)privateNotesFailed=true}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
    }
}

internal fun ArchiveActivity.savePrivateContactNote(key:PrivateContactNoteKey,expected:PrivateContactNote?,text:String?){
    val active=archive?:return
    val scope=activeHistoryScope?:return
    val rows=privateNotesRows?:return
    if(busy||!resumed||!privateNotesOpen||!showSystemHistory||!unifiedHistory||!active.isAuthorized()||
        !callsPermitArchive()||!scope.allowsNote(key)||rows.singleOrNull{it.key==key}!=expected)return
    val stamp=generation
    busy=true;analysisRunning=true;privateNotesFailed=false
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val next=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.updateContactNote(scope,key,expected,text){!job.isActive||!callsPermitArchive()}
            }}
            if(stamp==generation&&resumed&&privateNotesOpen&&activeHistoryScope===scope&&active.isAuthorized()&&callsPermitArchive())
                privateNotesRows=next
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation&&privateNotesOpen){privateNotesFailed=true;privateNotesRows=null}}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
    }
}

internal fun ArchiveActivity.analyzeContactContext(){
    val active=archive?:return
    val scope=activeHistoryScope?:return
    if(busy||!resumed||!showSystemHistory||!unifiedHistory||!active.isAuthorized()||!callsPermitArchive())return
    val stamp=generation
    contactContextOpen=true;contactContextReport=null;contactContextFailed=false
    busy=true;analysisRunning=true
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val report=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                val recent=if(scope.includesPeer)try{recentPeerSnapshot()}
                    catch(e:CancellationException){throw e}
                    catch(e:SecurityException){throw e}
                    catch(_:Exception){null}
                else null
                active.contactContext(scope,recent){!job.isActive||!callsPermitArchive()}
            }}
            if(stamp==generation&&resumed&&contactContextOpen&&activeHistoryScope===scope&&
                active.isAuthorized()&&callsPermitArchive())contactContextReport=report
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation&&contactContextOpen)contactContextFailed=true}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
    }
}

internal fun ArchiveActivity.compareConversations(first:ArchiveRecording,second:ArchiveRecording){
    val active=archive?:return
    if(busy||!resumed||!comparisonOpen||!active.isAuthorized()||!callsPermitArchive()||
        selectedTranscript?.first!=first||first.id==second.id||rows.singleOrNull{it.id==second.id}!=second)return
    val stamp=generation
    busy=true;analysisRunning=true;comparisonReport=null;comparisonFailed=false
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val report=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.compareConversations(first,second){!job.isActive||!callsPermitArchive()}
            }}
            if(stamp==generation&&resumed&&comparisonOpen&&selectedTranscript?.first==first&&
                active.isAuthorized()&&callsPermitArchive())comparisonReport=report
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation&&comparisonOpen)comparisonFailed=true}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
    }
}

internal fun ArchiveActivity.findRelated(record:ArchiveRecording,fileQuery:String){
    val active=archive?:return
    if(busy||!resumed||!relatedOpen||!active.isAuthorized()||!callsPermitArchive()||selectedTranscript?.first?.id!=record.id)return
    val stamp=generation
    busy=true;analysisRunning=true;relatedFailed=false;relatedReport=null
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val report=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.relatedConversations(record.id,fileQuery){!job.isActive||!callsPermitArchive()}
            }}
            if(stamp==generation&&resumed&&relatedOpen&&active.isAuthorized()&&selectedTranscript?.first?.id==record.id)relatedReport=report
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation&&relatedOpen)relatedFailed=true}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
    }
}

internal fun ArchiveActivity.navigateRelated(id:UUID,ms:Long?){
    val record=rows.firstOrNull{it.id==id}
    clearQuestion()
    if(record==null||busy||!resumed||archive?.isAuthorized()!=true||!callsPermitArchive()){
        status=R.string.archive_io_error;return
    }
    if(ms==null)loadTranscript(record)else playAt(record,ms)
}

internal fun ArchiveActivity.askArchive(query:String,fileQuery:String){
    val active=archive?:return
    if(busy||!resumed||!archiveQuestionOpen||!searchMode||!active.isAuthorized()||!callsPermitArchive())return
    val stamp=generation
    busy=true;analysisRunning=true;archiveQuestionFailed=false;archiveQuestionReport=null
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val report=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.questionArchive(query,fileQuery){!job.isActive||!callsPermitArchive()}
            }}
            if(stamp==generation&&resumed&&archiveQuestionOpen&&searchMode&&active.isAuthorized())archiveQuestionReport=report
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation&&archiveQuestionOpen)archiveQuestionFailed=true}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
    }
}

internal fun ArchiveActivity.askConversation(record:ArchiveRecording,query:String){
    val active=archive?:return
    if(busy||!resumed||!questionOpen||!active.isAuthorized()||!callsPermitArchive()||selectedTranscript?.first?.id!=record.id)return
    val stamp=generation
    busy=true;analysisRunning=true;questionFailed=false;questionReport=null;localReply=null
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val report=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.questionConversation(record.id,query){!job.isActive||!callsPermitArchive()}
            }}
            if(stamp==generation&&resumed&&questionOpen&&active.isAuthorized()&&selectedTranscript?.first?.id==record.id)questionReport=report
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation&&questionOpen)questionFailed=true}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
    }
}

internal fun ArchiveActivity.openAnalysisTemplates(record:ArchiveRecording){
    if(busy||!resumed||archive?.isAuthorized()!=true||!callsPermitArchive()||selectedTranscript?.first!=record)return
    clearQuestion()
    notesTemplateOpen=true
    refreshAnalysisTemplates(record)
}

internal fun ArchiveActivity.refreshAnalysisTemplates(record:ArchiveRecording){
    analysisTemplatesWork(record){active,cancelled->active.analysisTemplates(cancelled)}
}

internal fun ArchiveActivity.saveAnalysisTemplate(record:ArchiveRecording,expected:SavedAnalysisTemplate?,draft:AnalysisTemplateDraft?){
    val rows=savedAnalysisTemplates?:return
    if(expected!=null&&expected !in rows)return
    analysisTemplatesWork(record){active,cancelled->active.updateAnalysisTemplate(expected,draft,cancelled)}
}

private fun ArchiveActivity.analysisTemplatesWork(record:ArchiveRecording,
    work:(AuthorizedArchive,()->Boolean)->List<SavedAnalysisTemplate>){
    val active=archive?:return
    if(busy||!resumed||!notesTemplateOpen||!active.isAuthorized()||!callsPermitArchive()||
        selectedTranscript?.first!=record)return
    val stamp=generation
    busy=true;analysisRunning=true;savedAnalysisTemplatesFailed=false
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val rows=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                work(active){!job.isActive||!callsPermitArchive()}
            }}
            if(stamp==generation&&resumed&&notesTemplateOpen&&active.isAuthorized()&&callsPermitArchive()&&
                selectedTranscript?.first==record)savedAnalysisTemplates=rows
        }catch(e:CancellationException){
            if(stamp==generation&&notesTemplateOpen)savedAnalysisTemplates=null
            throw e
        }catch(_:Exception){
            if(stamp==generation&&notesTemplateOpen){savedAnalysisTemplates=null;savedAnalysisTemplatesFailed=true}
        }finally{if(stamp==generation){busy=false;analysisRunning=false}}
    }
}

internal fun ArchiveActivity.analyzeConversation(record:ArchiveRecording,template:ConversationAnalysisTemplate){
    val active=archive?:return
    if(busy||!resumed||!notesTemplateOpen||!active.isAuthorized()||!callsPermitArchive()||selectedTranscript?.first!=record)return
    val stamp=generation
    busy=true;analysisRunning=true;status=null;conversationNotes=null;notesSourceChanged=false
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val report=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.analyzeTemplate(record.id,template){!job.isActive||!callsPermitArchive()}
            }}
            if(stamp==generation&&resumed&&notesTemplateOpen&&active.isAuthorized()&&callsPermitArchive()&&
                selectedTranscript?.first==record)conversationNotes=report
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation&&notesTemplateOpen)status=R.string.archive_io_error}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
    }
}

internal fun ArchiveActivity.openConversationNote(record:ArchiveRecording,note:ConversationNote,asQuestion:Boolean=false){
    val active=archive?:return
    val report=conversationNotes?:return
    if(busy||!resumed||!notesTemplateOpen||!active.isAuthorized()||!callsPermitArchive()||
        selectedTranscript?.first!=record||report.recordingId!=record.id||note !in report.notes)return
    val stamp=generation
    busy=true;analysisRunning=true;notesSourceChanged=false
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        val draft=try{
            withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                val cancelled={!job.isActive||!callsPermitArchive()}
                if(asQuestion)active.proposeOpenQuestion(record,note,cancelled)
                else {
                    require(active.currentNoteSource(record,note,cancelled))
                    null
                }
            }}
        }catch(e:CancellationException){throw e}
        catch(_:IllegalArgumentException){
            if(stamp==generation&&notesTemplateOpen){conversationNotes=null;localReply=null;notesSourceChanged=true}
            return@launch
        }catch(_:Exception){
            if(stamp==generation&&notesTemplateOpen){clearQuestion();status=R.string.archive_io_error}
            return@launch
        }finally{if(stamp==generation){busy=false;analysisRunning=false}}
        if(stamp==generation&&resumed&&notesTemplateOpen&&active.isAuthorized()&&callsPermitArchive()&&
            selectedTranscript?.first==record&&conversationNotes===report){
            clearQuestion()
            when{
                !asQuestion -> playAt(record,note.evidence.startMs)
                draft==null -> status=R.string.archive_question_already_saved
                else -> taskProposal=draft
            }
        }
    }
}
