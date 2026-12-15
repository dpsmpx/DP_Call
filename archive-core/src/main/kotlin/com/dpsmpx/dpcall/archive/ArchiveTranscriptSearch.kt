// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/** Owns the session-only search index. Transcript edits and search share [lock].
 * Revocation remains nonblocking, while active operations recheck the session. */
internal class ArchiveTranscriptSearch(
    private val store:EncryptedArchiveStore,
    private val guard:()->Unit,
    private val isAuthorized:()->Boolean,
    private val list:()->List<ArchiveRecording>,
    private val transcript:(UUID)->LocalTranscript?
){
    val lock=Any()
    private val indexCache=AtomicReference<TranscriptIndex?>()
    fun revoke(){indexCache.set(null)}
    fun invalidate(){indexCache.getAndSet(null)?.close()}

    fun searchTranscripts(query: String, filter: TranscriptSearchFilter = TranscriptSearchFilter(),
                          limit: Int = 50, cancelled: () -> Boolean = { false }): List<TranscriptHit> = synchronized(lock) {
        guard()
        val index = indexCache.get() ?: buildTranscriptIndex(cancelled).also {
            guard()
            indexCache.set(it)
            if (!isAuthorized()) { indexCache.compareAndSet(it,null); it.close(); guard() }
        }
        try { index.search(query,limit,filter,cancelled).also { guard() } }
        finally { if (!isAuthorized()) { indexCache.compareAndSet(index,null); index.close() } }
    }

    /** Partial results have explicit coverage; never cache a partial index. */
    fun searchAvailableTranscripts(query:String,filter:TranscriptSearchFilter=TranscriptSearchFilter(),
                                   limit:Int=50,cancelled:()->Boolean={false}):TranscriptSearchReport=synchronized(lock){
        guard()
        val cached=indexCache.get()
        if(cached!=null){
            try{return@synchronized TranscriptSearchReport(cached.search(query,limit,filter,cancelled),0,0).also{guard()}}
            finally{if(!isAuthorized()){indexCache.compareAndSet(cached,null);cached.close()}}
        }
        val check=archiveCancellationCheck(guard,cancelled,"Index cancelled")
        val catalog=store.inspectCatalog(check)
        val index=TranscriptIndex(guard)
        var failures=0
        var retained=false
        try{
            for(record in catalog.records){
                check()
                val text=try{transcript(record.id)}
                catch(e:java.util.concurrent.CancellationException){throw e}
                catch(e:SecurityException){throw e}
                catch(_:Exception){check();failures++;null}
                text?.let{index.add(record.id,it,cancelled)}
            }
            val hits=index.search(query,limit,filter,cancelled)
            check()
            if(failures==0&&catalog.metadataFailures==0){
                indexCache.set(index)
                if(!isAuthorized()){indexCache.compareAndSet(index,null);guard()}
                retained=true
            }
            TranscriptSearchReport(hits,catalog.metadataFailures,failures)
        }finally{if(!retained)index.close()}
    }

    fun buildTranscriptIndex(cancelled: () -> Boolean = { false }): TranscriptIndex {
        guard()
        val index = TranscriptIndex(guard)
        try {
            for (record in list()) {
                if (cancelled()) throw java.util.concurrent.CancellationException("Index cancelled")
                transcript(record.id)?.let { index.add(record.id,it,cancelled) }
            }
            guard()
            return index
        } catch (e: Throwable) { index.close(); throw e }
    }
}
