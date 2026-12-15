// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.lifecycle.lifecycleScope
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.platform.AndroidWaveformDecoder
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock

internal fun ArchiveActivity.clearAudioNavigation(){
    audioNavigationEpoch++;audioNavigationJob?.cancel();audioNavigationJob=null
    audioNavigationOpen=false;audioNavigationRunning=false;audioBookmarks=null;audioWaveform=null
    audioNavigationFailed=false;audioWaveformFailed=false
}
internal fun ArchiveActivity.openAudioNavigation(record:ArchiveRecording){
    if(busy||!ready||!resumed||archive?.isAuthorized()!=true||!callsPermitArchive()||playingRecord!=record)return
    clearAudioNavigation();audioNavigationOpen=true;reloadAudioBookmarks(record)
}
internal fun ArchiveActivity.reloadAudioBookmarks(record:ArchiveRecording){
    audioNavigationWork(record,false){active,cancelled->active.audioBookmarks(record,cancelled)}
}
internal fun ArchiveActivity.saveAudioBookmark(record:ArchiveRecording,expected:AudioBookmark?,draft:AudioBookmarkDraft?){
    val current=audioBookmarks?:return
    if(expected!=null&&expected !in current)return
    if(draft!=null&&draft.positionMs !in 0L..durationMs.toLong())return
    audioNavigationWork(record,false){active,cancelled->active.updateAudioBookmark(record,expected,draft,cancelled)}
}
internal fun ArchiveActivity.loadAudioWaveform(record:ArchiveRecording){
    val expectedDuration=durationMs.toLong()
    if(expectedDuration<=0)return
    audioNavigationWork(record,true){active,cancelled->
        AndroidWaveformDecoder.read(active,record,expectedDuration,cancelled)
    }
}
private fun ArchiveActivity.audioNavigationWork(record:ArchiveRecording,wave:Boolean,
    work:(AuthorizedArchive,()->Boolean)->Any){
    val active=archive?:return
    if(busy||audioNavigationRunning||!audioNavigationOpen||!ready||!resumed||
        !active.isAuthorized()||!callsPermitArchive()||playingRecord!=record)return
    val epoch=audioNavigationEpoch;val stamp=generation
    audioNavigationRunning=true
    if(wave){audioWaveform=null;audioWaveformFailed=false}else{audioBookmarks=null;audioNavigationFailed=false}
    audioNavigationJob=lifecycleScope.launch{
        val job=currentCoroutineContext().job
        fun current()=stamp==generation&&epoch==audioNavigationEpoch&&audioNavigationOpen&&resumed&&
            active.isAuthorized()&&callsPermitArchive()&&playingRecord==record
        try{
            val result=withContext(Dispatchers.IO){
                val cancelled={!job.isActive||!active.isAuthorized()||!callsPermitArchive()}
                if(wave)work(active,cancelled)else ArchiveActivity.WRITER.withLock{work(active,cancelled)}
            }
            if(current()){
                if(wave)audioWaveform=result as AudioWaveform
                else{
                    @Suppress("UNCHECKED_CAST")
                    val rows=result as List<AudioBookmark>
                    audioBookmarks=rows
                }
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(current()){if(wave)audioWaveformFailed=true else audioNavigationFailed=true}}
        finally{if(stamp==generation&&epoch==audioNavigationEpoch)audioNavigationRunning=false}
    }
}
