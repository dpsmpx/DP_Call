// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.IOException
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicReference

class SearchLabelsUnavailableException internal constructor(cause: Exception) :
    IOException("Recording titles and tags unavailable", cause)

class SearchLinksUnavailableException internal constructor(cause: Exception) :
    IOException("System call links unavailable", cause)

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

    /** Resolve metadata on every execution, independently of the cached transcript index.
     * Blank and filename-only filters must not access the optional label ledger. */
    fun searchAvailableTranscripts(input: ArchiveSearchInput, limit: Int, cancelled: () -> Boolean): TranscriptSearchReport {
        val check = archiveCancellationCheck(guard, cancelled, "Search cancelled")
        check()
        val filterNames = input.fileQuery.isNotBlank()
        if (!filterNames && input.source == TranscriptSource.ALL) {
            return searchAvailableTranscripts(input.query, input.filter(null), limit, cancelled)
        }
        val catalog = store.inspectCatalog(check)
        // Associations can change while the transcript index remains valid. Never infer
        // "unlinked" from an unreadable ledger or require it for P2P and unrestricted queries.
        val systemIds = when (input.source) {
            TranscriptSource.SYSTEM, TranscriptSource.UNLINKED -> linkedRecordingIds(check)
            TranscriptSource.ALL, TranscriptSource.P2P -> emptySet()
        }
        val filterLabels = filterNames && input.includeLabels
        val labels = if (filterLabels) currentLabels(catalog.records, check) else emptyMap()
        val byName = if (filterNames) ArchiveCatalog.nameMatcher(input.fileQuery) else null
        val byLabel = if (filterLabels) RecordingLabels.matcher(input.fileQuery) else null
        val ids = HashSet<UUID>()
        for (record in catalog.records) {
            check()
            if (!input.source.accepts(record, systemIds)) continue
            if (byName == null || byName(record) || byLabel?.invoke(record, labels[record.id]?.draft) == true) {
                ids.add(record.id)
            }
        }
        check()
        val report = searchAvailableTranscripts(input.query, input.filter(ids), limit, cancelled)
        val visible = mutableMapOf<UUID, RecordingLabel>()
        if (labels.isNotEmpty()) for (hit in report.hits) {
            labels[hit.recordingId]?.let { visible[hit.recordingId] = it }
        }
        check()
        return report.copy(metadataFailures = maxOf(catalog.metadataFailures, report.metadataFailures), labels = visible)
    }

    private fun linkedRecordingIds(check: () -> Unit): Set<UUID> {
        try {
            return store.systemCallLinks(check).mapTo(HashSet()) {
                check()
                it.recordingId
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            throw e
        } catch (e: Exception) {
            check()
            throw SearchLinksUnavailableException(e)
        }
    }

    private fun currentLabels(records: List<ArchiveRecording>, check: () -> Unit): Map<UUID, RecordingLabel> {
        try {
            val labels = store.readRecordingLabels(check)
            if (labels.isEmpty()) return emptyMap()
            return RecordingLabels.current(labels, records, check).associateBy { it.recordingId }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            throw e
        } catch (e: Exception) {
            check()
            throw SearchLabelsUnavailableException(e)
        }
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
                text?.let{index.add(record,it,cancelled)}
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
                transcript(record.id)?.let { index.add(record,it,cancelled) }
            }
            guard()
            return index
        } catch (e: Throwable) { index.close(); throw e }
    }
}
