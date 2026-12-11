// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.Closeable
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Internal process capability: no general archive access, no persistence, no raw key.
 * Caller must serialize queue execution with archive writers. Parent guard is
 * either foreground authorization or explicit platform background conditions. */
class AsrQueueAccess internal constructor(
    private val store:EncryptedArchiveStore,
    expected:PendingAsrQueue,
    private val elapsedMs:()->Long,
    durationMs:Long,
    private val parentGuard:()->Unit,
    private val transcriptChanged:()->Unit
):Closeable{
    private val issued=elapsedMs()
    private val duration=durationMs.also{require(it in 1..MAX_DURATION_MS)}
    private val closed=AtomicBoolean(false)
    private val begun=AtomicBoolean(false)
    private var current=expected.copy(ids=expected.ids.toList())
    fun isAuthorized():Boolean{
        if(closed.get())return false
        val now=elapsedMs()
        if(now<issued||now-issued<0||now-issued>=duration){close();return false}
        try{parentGuard()}catch(_:SecurityException){close();return false}
        return !closed.get()
    }
    private fun guard(){if(!isAuthorized()||!begun.get())throw SecurityException("ASR access revoked")}
    private fun checkpoint(){
        guard()
        check(store.pendingAsrQueue(::guard)==current){"ASR checkpoint changed"}
    }
    @Synchronized fun begin(modelHash:String){
        if(!isAuthorized())throw SecurityException("ASR access revoked")
        require(modelHash==current.modelHash)
        check(begun.compareAndSet(false,true)){"ASR access already consumed"}
        checkpoint()
    }
    @Synchronized fun queue():PendingAsrQueue{checkpoint();return current.copy(ids=current.ids.toList())}
    @Synchronized fun hasTranscript(id:UUID):Boolean{
        guard()
        // At most the next 32 items are inspected to batch existing checkpoints.
        require(current.ids.subList(current.completed,minOf(current.ids.size,current.completed+32)).contains(id))
        return store.readTranscript(id,::guard)!=null
    }
    @Synchronized fun openCurrentAudio():SeekableAudio{
        checkpoint()
        return store.openAudio(requireNotNull(current.currentId),::guard)
    }
    @Synchronized fun saveCurrentTranscript(transcript:LocalTranscript){
        checkpoint()
        require(transcript.model.sha256==current.modelHash)
        val id=requireNotNull(current.currentId)
        check(store.readTranscript(id,::guard)==null){"Transcript already exists"}
        store.saveTranscript(id,transcript,::guard)
        transcriptChanged()
    }
    @Synchronized fun advance(next:PendingAsrQueue){
        checkpoint()
        val count=next.completed-current.completed
        require(count in 1..minOf(32,current.remaining))
        val recognized=count==1&&next==current.advanceRecognized()
        val existing=next==current.advanceExisting(count)
        require(recognized||existing)
        for(i in current.completed until next.completed){
            check(store.readTranscript(current.ids[i],::guard)!=null){"Transcript not committed"}
        }
        store.saveAsrQueue(next,::guard)
        current=next.copy(ids=next.ids.toList())
    }
    @Synchronized fun finish(){
        checkpoint()
        check(current.remaining==0)
        store.clearAsrQueue(::guard)
        close()
    }
    override fun close(){closed.set(true)}
    companion object{const val MAX_DURATION_MS=30*60*1000L}
}
