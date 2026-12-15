// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.lifecycle.lifecycleScope
import com.dpsmpx.dpcall.archive.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock

internal fun ArchiveActivity.closeRecordingLabel(){
    recordingLabelTarget=null;recordingLabelValue=null;recordingLabelLoaded=false;recordingLabelFailed=false
    clearRecordingLabelSuggestion()
}
internal fun ArchiveActivity.clearRecordingLabelState(){
    closeRecordingLabel();recordingLabelIndex=null;recordingLabelIndexFailed=false
}
internal fun ArchiveActivity.openRecordingLabel(record:ArchiveRecording){
    if(busy||!resumed||archive?.isAuthorized()!=true||!callsPermitArchive()||rows.singleOrNull{it.id==record.id}!=record)return
    closeRecordingLabel();recordingLabelTarget=record;readRecordingLabel(record)
}
internal fun ArchiveActivity.readRecordingLabel(record:ArchiveRecording){
    recordingLabelWork(record){active,cancelled->active.recordingLabel(record,cancelled)}
}
internal fun ArchiveActivity.saveRecordingLabel(record:ArchiveRecording,expected:RecordingLabel?,draft:RecordingLabelDraft?){
    if(!recordingLabelLoaded||recordingLabelValue!=expected)return
    recordingLabelWork(record,mutation=true){active,cancelled->active.updateRecordingLabel(record,expected,draft,cancelled)}
}
private fun ArchiveActivity.recordingLabelWork(record:ArchiveRecording,mutation:Boolean=false,
    work:(AuthorizedArchive,()->Boolean)->RecordingLabel?){
    val active=archive?:return
    if(busy||!resumed||recordingLabelTarget!=record||!active.isAuthorized()||!callsPermitArchive()||
        rows.singleOrNull{it.id==record.id}!=record)return
    val stamp=generation
    clearRecordingLabelSuggestion()
    busy=true;analysisRunning=true;recordingLabelLoaded=false;recordingLabelFailed=false;recordingLabelValue=null
    if(mutation)recordingLabelIndex=null
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        fun current()=stamp==generation&&resumed&&active.isAuthorized()&&callsPermitArchive()&&recordingLabelTarget==record
        try{
            val result=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                work(active){!job.isActive||!callsPermitArchive()}
            }}
            if(current()){
                recordingLabelValue=result;recordingLabelLoaded=true
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(current())recordingLabelFailed=true}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
    }
}
internal fun ArchiveActivity.loadRecordingLabels(){
    val active=archive?:return
    if(busy||!resumed||!active.isAuthorized()||!callsPermitArchive())return
    val stamp=generation
    busy=true;analysisRunning=true;recordingLabelIndex=null;recordingLabelIndexFailed=false
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        try{
            val result=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.recordingLabels{!job.isActive||!callsPermitArchive()}
            }}
            if(stamp==generation&&resumed&&active.isAuthorized()&&callsPermitArchive())recordingLabelIndex=result
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==generation&&resumed)recordingLabelIndexFailed=true}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
    }
}

private fun ArchiveActivity.clearRecordingLabelSuggestion(){
    recordingLabelSuggestion=null;recordingLabelSuggestionFinished=false;recordingLabelSuggestionFailed=false
}
internal fun ArchiveActivity.suggestRecordingLabel(record:ArchiveRecording){
    val active=archive?:return
    if(busy||!resumed||!recordingLabelLoaded||recordingLabelTarget!=record||!active.isAuthorized()||
        !callsPermitArchive()||rows.singleOrNull{it.id==record.id}!=record)return
    val stamp=generation
    clearRecordingLabelSuggestion()
    busy=true;analysisRunning=true
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        fun current()=stamp==generation&&resumed&&active.isAuthorized()&&callsPermitArchive()&&recordingLabelTarget==record
        try{
            val result=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.suggestRecordingLabel(record){!job.isActive||!callsPermitArchive()}
            }}
            if(current()){
                recordingLabelSuggestion=result;recordingLabelSuggestionFinished=true
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(current())recordingLabelSuggestionFailed=true}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
    }
}

internal fun ArchiveActivity.openRecordingLabelSource(record:ArchiveRecording,source:NoteEvidence){
    val active=archive?:return
    val report=recordingLabelSuggestion?:return
    if(busy||!resumed||recordingLabelTarget!=record||!recordingLabelLoaded||!report.contains(source)||
        !active.isAuthorized()||!callsPermitArchive()||rows.singleOrNull{it.id==record.id}!=record)return
    val stamp=generation
    busy=true;analysisRunning=true
    operation=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        fun current()=stamp==generation&&resumed&&active.isAuthorized()&&callsPermitArchive()&&
            recordingLabelTarget==record&&recordingLabelSuggestion===report
        var valid=false
        try{
            valid=withContext(Dispatchers.IO){ArchiveActivity.WRITER.withLock{
                active.currentRecordingLabelSource(record,source){!job.isActive||!callsPermitArchive()}
            }}
            if(!valid&&current()){clearRecordingLabelSuggestion();recordingLabelSuggestionFailed=true}
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(current()){clearRecordingLabelSuggestion();recordingLabelSuggestionFailed=true}}
        finally{if(stamp==generation){busy=false;analysisRunning=false}}
        if(valid&&current()){
            closeRecordingLabel()
            playAt(record,source.startMs)
        }
    }
}
