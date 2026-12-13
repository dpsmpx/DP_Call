// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.FilterInputStream
import java.io.OutputStream
import java.util.UUID
import com.dpsmpx.dpcall.archive.tasks.*
import java.time.LocalDate

/** Explicit foreground access boundary. A separate restricted worker API is required
 * for opted-in locked-screen processing; do not extend foreground sessions to workers. */
class AuthorizedArchive(
    private val store: EncryptedArchiveStore,
    private val session: ArchiveSessionPolicy
) {
    private val searchLock = Any()
    private val indexCache = java.util.concurrent.atomic.AtomicReference<TranscriptIndex?>()
    fun revoke() {
        session.revoke()
        // Do not block the UI while an IO search unwinds; no cache remains reachable here.
        indexCache.set(null)
    }
    fun isAuthorized(): Boolean = session.isAuthorized()
    private fun guard() { if (!session.isAuthorized()) throw SecurityException("Archive locked") }

    fun list(): List<ArchiveRecording> {
        guard()
        return store.listGuarded(::guard).also { guard() }
    }

    fun inspectCatalog():CatalogInspection=store.inspectCatalog(::guard).also{guard()}

    fun import(source: AudioSource): ImportResult = importGuarded(source,::guard)

    fun importWithAsrIntent(source:AudioSource,modelHash:String?,cancelled:()->Boolean={false}):ImportResult{
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("Import cancelled")}
        return importGuarded(source,check,modelHash)
    }
    fun recoverImportAsr(policy:AutoAsrPolicy,modelHash:String):AutoAsrPolicy.Decision=
        store.recoverImportAsr(policy,modelHash,::guard)

    /** ASR failure is not an authentication failure. Never overwrite unknown queue state. */
    fun inspectImportAsr(policy:AutoAsrPolicy,modelHash:String):AsrRecoveryState{
        guard()
        return try{
            val decision=recoverImportAsr(policy,modelHash)
            guard()
            AsrRecoveryState.Ready(decision.queue,decision.deferred)
        }catch(e:java.util.concurrent.CancellationException){throw e}
        catch(e:SecurityException){throw e}
        catch(_:Exception){guard();AsrRecoveryState.Unavailable}
    }

    fun inspectPendingAsr():AsrRecoveryState{
        guard()
        return try{AsrRecoveryState.Ready(pendingAsrQueue(),false)}
        catch(e:java.util.concurrent.CancellationException){throw e}
        catch(e:SecurityException){throw e}
        catch(_:Exception){guard();AsrRecoveryState.Unavailable}
    }

    fun diagnoseAsr(fullAudio:Boolean,cancelled:()->Boolean={false},progress:(Int,Int)->Unit={_,_->}):ArchiveAsrDiagnostic{
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("Diagnostic cancelled")}
        return store.diagnoseAsr(fullAudio,check,progress).also{check()}
    }
    fun quarantineUnavailableQueue():Boolean=store.quarantineUnavailableQueue(::guard)

    private fun importGuarded(source:AudioSource,check:()->Unit,modelHash:String?=null,origin:P2pRecordingOrigin?=null):ImportResult {
        check()
        val guarded = source.copy(open = {
            check()
            object : FilterInputStream(source.open()) {
                override fun read(): Int { check(); return super.read() }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    check()
                    return super.read(b, off, len)
                }
            }
        })
        return store.importCheckedWithAsr(guarded,modelHash,check,origin).also { check() }
    }

    /** Trusted platform adapter only: journalRoot is private app storage, never an IPC/user path.
     * Original is retained. Each direction is imported separately through the existing guarded
     * atomic archive path. WAV is generated in memory in bounded chunks, never on disk in clear. */
    fun importPcmJournal(journalRoot:java.nio.file.Path,id:UUID,journalKey:javax.crypto.SecretKey,
                         direction:PcmDirection,cancelled:()->Boolean={false}):Pair<PcmJournalInfo,ImportResult> {
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("PCM import cancelled")}
        val (info,source)=PcmJournalWav.source(journalRoot,id,journalKey,direction,check)
        check()
        return info to importGuarded(source,check)
    }

    /** Issue only from an explicitly authenticated foreground action, with live consent.
     * The worker gets no archive read authority. Capture consent callback must be thread-safe. */
    fun prepareRecording(consent:()->Boolean,elapsedMs:()->Long,
                         durationMs:Long=15*60*1000L):RecordingWriteSession {
        guard()
        return store.pendingRecordings().prepare(::guard,consent,elapsedMs,durationMs)
    }

    fun pendingRecordingIds():List<UUID> = store.pendingRecordings().ids(::guard)
    fun interruptedRecordingCount():Int = store.pendingRecordings().interruptedCount(::guard)
    fun pendingStorage():PendingStorage = store.pendingRecordings().storage(::guard)
    fun storageUsage(cancelled:()->Boolean={false}):ArchiveStorageUsage = store.storageUsage {
        guard();if(cancelled())throw java.util.concurrent.CancellationException("Storage scan cancelled")
    }
    fun recoverPendingRecordings(cancelled:()->Boolean={false}):PendingRecovery =
        store.pendingRecordings().recover{guard();if(cancelled())throw java.util.concurrent.CancellationException("Recovery cancelled")}

    /** Explicit foreground conversion; source is preserved, including on duplicate/failure. */
    fun importPendingRecording(id:UUID,direction:PcmDirection,
                               cancelled:()->Boolean={false}):Pair<PcmJournalInfo,ImportResult> {
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("PCM import cancelled")}
        val (info,source)=store.pendingRecordings().source(id,direction,check)
        check()
        return info to importGuarded(source,check,origin=P2pRecordingOrigin(id,direction))
    }

    /** Both directions, independently atomic; cancellation never rolls back a
     * previously completed track. Retain the encrypted original for retry. */
    fun importPendingBoth(id:UUID,cancelled:()->Boolean={false}):List<ImportResult> =
        PcmDirection.values().map{direction->importPendingRecording(id,direction,cancelled).second}

    fun peerHistory(cancelled:()->Boolean={false}):List<PeerHistoryEntry> =
        store.readPeerHistory{guard();if(cancelled())throw java.util.concurrent.CancellationException("Peer history cancelled")}
    fun savePeerHistory(recent:List<PeerHistoryEntry>,cancelled:()->Boolean={false}):List<PeerHistoryEntry> =
        store.savePeerHistory(recent){guard();if(cancelled())throw java.util.concurrent.CancellationException("Peer history cancelled")}
    fun removePeerHistory(expected:List<PeerHistoryEntry>,indices:Set<Int>,cancelled:()->Boolean={false}):List<PeerHistoryEntry> =
        store.removePeerHistory(expected,indices){guard();if(cancelled())throw java.util.concurrent.CancellationException("Peer history cancelled")}
    fun systemHistory(cancelled:()->Boolean={false}):List<SystemCallEntry> =
        store.readSystemHistory{guard();if(cancelled())throw java.util.concurrent.CancellationException("History cancelled")}
    fun importSystemHistory(rows:List<SystemCallEntry>,cancelled:()->Boolean={false}):SystemCallHistoryMerge =
        store.importSystemHistory(rows){guard();if(cancelled())throw java.util.concurrent.CancellationException("History cancelled")}
    fun systemCallLinks(cancelled:()->Boolean={false}):List<CallRecordingAssociation> =
        store.systemCallLinks{guard();if(cancelled())throw java.util.concurrent.CancellationException("Call links cancelled")}
    fun linkSystemCallRecording(callKey:SystemCallKey,recordingId:UUID,linkedAtMs:Long=System.currentTimeMillis(),
                                 cancelled:()->Boolean={false}):List<CallRecordingAssociation> =
        store.linkSystemCallRecording(callKey,recordingId,linkedAtMs){guard();if(cancelled())throw java.util.concurrent.CancellationException("Call link cancelled")}
    fun unlinkSystemCallRecording(callKey:SystemCallKey,recordingId:UUID,
                                   cancelled:()->Boolean={false}):List<CallRecordingAssociation> =
        store.unlinkSystemCallRecording(callKey,recordingId){guard();if(cancelled())throw java.util.concurrent.CancellationException("Call unlink cancelled")}

    /** Issue a restricted one-use capability from an authenticated session.
     * This stage deliberately retains foreground session revocation as a hard gate. */
    fun authorizeAsrQueue(expected:PendingAsrQueue,elapsedMs:()->Long,durationMs:Long):AsrQueueAccess{
        guard()
        require(expected.remaining>0)
        check(store.pendingAsrQueue(::guard)==expected){"Queue changed"}
        return AsrQueueAccess(store,expected,elapsedMs,durationMs,::guard){
            // Invalidate foreground search cache on a successful restricted write.
            indexCache.getAndSet(null)?.close()
        }
    }

    /** Separate explicitly consented, process-only worker grant. The platform must
     * enforce device lock, screen, calls, power and notification conditions. No
     * password, key or generic archive API is exposed to the worker. */
    fun authorizeBackgroundAsrQueue(expected:PendingAsrQueue,elapsedMs:()->Long,durationMs:Long,
                                    consentAndConditions:()->Boolean):AsrQueueAccess{
        guard()
        require(expected.remaining>0)
        check(consentAndConditions()){"Background ASR not allowed"}
        check(store.pendingAsrQueue(::guard)==expected){"Queue changed"}
        guard()
        val invalidate={indexCache.getAndSet(null)?.close();Unit}
        return AsrQueueAccess(store,expected,elapsedMs,durationMs,{
            if(!consentAndConditions())throw SecurityException("Background ASR revoked")
        },invalidate)
    }

    fun openAudio(id: UUID): SeekableAudio {
        guard()
        return store.openAudio(id, ::guard)
    }

    fun saveTranscript(id: UUID, transcript: LocalTranscript) {
        guard()
        synchronized(searchLock) {
            try { store.saveTranscript(id,transcript,::guard) }
            finally { indexCache.getAndSet(null)?.close() }
        }
    }

    fun labelSpeaker(id:UUID,index:Int,fingerprint:String,number:Int?):LocalTranscript = synchronized(searchLock) {
        guard()
        val current=store.readTranscript(id,::guard) ?: throw IllegalArgumentException("Missing transcript")
        val edited=SpeakerLabels.relabel(current,index,fingerprint,number)
        if(edited!==current) {
            try {store.saveTranscript(id,edited,::guard)}
            finally {indexCache.getAndSet(null)?.close()}
        }
        guard()
        edited
    }

    fun correctTranscript(id:UUID,index:Int,fingerprint:String,replacement:String?):LocalTranscript = synchronized(searchLock){
        guard()
        val current=store.readTranscript(id,::guard)?:throw IllegalArgumentException("Missing transcript")
        val edited=TranscriptCorrections.edit(current,index,fingerprint,replacement)
        if(edited!==current){
            try{store.saveTranscript(id,edited,::guard)}
            finally{indexCache.getAndSet(null)?.close()}
        }
        guard()
        edited
    }

    fun transcript(id: UUID): LocalTranscript? {
        guard()
        return store.readTranscript(id,::guard)
    }

    fun exportTranscript(id:UUID,format:TranscriptExportFormat,output:OutputStream,cancelled:()->Boolean={false}){
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("Export cancelled")}
        check()
        val current=store.readTranscript(id,check)?:throw IllegalArgumentException("Missing transcript")
        TranscriptExport.write(id,current,format,output,check)
    }

    fun reviewTaskEvidence(taskId:String,cancelled:()->Boolean={false}):TaskEvidenceReview{
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("Review cancelled")}
        check()
        val task=store.readTasks(check).tasks.single{it.task.id==taskId}
        if(task.sourceFingerprint==null)return TaskEvidenceChecks.review(task,null,check)
        val evidence=requireNotNull(task.evidence)
        val current=try{store.readTranscript(evidence.recordingId,check)}
        catch(e:java.util.concurrent.CancellationException){throw e}
        catch(e:SecurityException){throw e}
        catch(_:Exception){check();return TaskEvidenceReview(TaskEvidenceStatus.UNAVAILABLE)}
        return TaskEvidenceChecks.review(task,current,check)
    }

    fun analyzeConversation(id:UUID,cancelled:()->Boolean={false}):ConversationNotes{
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("Analysis cancelled")}
        check()
        val current=store.readTranscript(id,check)?:throw IllegalArgumentException("Missing transcript")
        return RussianConversationNotes.analyze(id,current,check)
    }

    fun questionConversation(id:UUID,question:String,cancelled:()->Boolean={false}):QuestionReport{
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("Question cancelled")}
        check()
        val current=store.readTranscript(id,check)?:throw IllegalArgumentException("Missing transcript")
        val report=RussianQuestionRetriever.retrieve(id,current,question,check)
        require(report.recordingId==id&&report.matches.all{check();QuestionEvidence.matches(current,it.evidence)})
        check()
        return report
    }

    fun questionArchive(question:String,fileQuery:String="",cancelled:()->Boolean={false}):ArchiveQuestionReport{
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("Archive question cancelled")}
        check()
        val catalog=store.inspectCatalog(check)
        return ArchiveQuestionSearch.search(catalog.records,catalog.metadataFailures,question,fileQuery,
            read={id->store.readTranscript(id,check)},guard=check).also{check()}
    }

    fun relatedConversations(id:UUID,fileQuery:String="",cancelled:()->Boolean={false}):RelatedConversationReport{
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("Related search cancelled")}
        check()
        val source=store.readTranscript(id,check)?:throw IllegalArgumentException("Missing transcript")
        val catalog=store.inspectCatalog(check)
        return RelatedConversationSearch.search(id,source,catalog.records,catalog.metadataFailures,fileQuery,
            read={other->store.readTranscript(other,check)},guard=check).also{check()}
    }

    /** Prepare only from current authenticated sources. No model invocation, storage or transport. */
    fun prepareEvidenceSelection(question:String,candidates:List<EvidenceCandidate>,
        cancelled:()->Boolean={false}):EvidenceSelectionRequest{
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("Selection cancelled")}
        check()
        val request=LocalEvidenceSelection.prepare(question,candidates,check)
        for((id,items) in request.sources.groupBy{it.candidate.recordingId}){
            check()
            val current=store.readTranscript(id,check)?:throw IllegalArgumentException("Missing source")
            require(items.all{check();QuestionEvidence.matches(current,it.candidate.evidence)}){"Source changed"}
        }
        check()
        return request
    }

    /** Opt-in candidate ordering for later local inference evaluation. Validate all
     * supplied candidates before they can influence rank, including omitted ones. */
    fun preparePrioritizedEvidenceSelection(question:String,candidates:List<EvidenceCandidate>,
        cancelled:()->Boolean={false}):EvidenceSelectionRequest{
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("Selection cancelled")}
        check()
        require(candidates.size<=RussianQuestionRetriever.MAX_RESULTS)
        for((id,items) in candidates.groupBy{it.recordingId}){
            check()
            val current=store.readTranscript(id,check)?:throw IllegalArgumentException("Missing source")
            require(items.all{check();QuestionEvidence.matches(current,it.evidence)}){"Source changed"}
        }
        check()
        return LocalEvidenceSelection.preparePrioritized(question,candidates,check).also{check()}
    }

    /** No unverified generated prose crosses this result boundary. */
    fun resolveEvidenceSelection(request:EvidenceSelectionRequest,answer:String,complete:Boolean,
        cancelled:()->Boolean={false}):EvidenceSelectionResult{
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("Selection cancelled")}
        return LocalEvidenceSelection.resolve(request,answer,complete,
            current={id->store.readTranscript(id,check)},guard=check).also{check()}
    }

    /** Independent lexical veto; no model prose or inferred factual values. */
    fun resolveGuardedEvidenceSelection(request:EvidenceSelectionRequest,answer:String,complete:Boolean,
        cancelled:()->Boolean={false}):GuardedEvidenceSelection{
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("Selection cancelled")}
        return ExplicitFactEvidence.apply(request,answer,complete,
            current={id->store.readTranscript(id,check)},guard=check).also{check()}
    }

    fun tasks(): PrivateTaskLedger { guard(); return store.readTasks(::guard) }
    fun confirmTask(proposal: TaskProposal, edited: Task, nowMs: Long): PrivateTaskLedger {
        guard()
        return store.updateTasks(::guard) { ledger ->
            val evidence=proposal.evidence
            val transcript=store.readTranscript(evidence.recordingId,::guard)
                ?: throw IllegalArgumentException("Missing evidence transcript")
            require(transcript.segments.any { it.startMs==evidence.startMs && it.endMs==evidence.endMs &&
                (proposal.sourceFingerprint==null || TaskSourceFingerprint.of(it)==proposal.sourceFingerprint) })
            ledger.add(CallTaskRules.confirm(proposal,edited,nowMs))
        }
    }
    /** Read-only scan; no task or reminder created until explicit confirmation. */
    fun suggestTasks(id: UUID,cancelled:()->Boolean={false},limit:Int=RussianTaskSuggestions.MAX_RESULTS):TaskSuggestionBatch {
        guard()
        val text=transcript(id) ?: return TaskSuggestionBatch(emptyList(),false)
        val existing=tasks().tasks.mapNotNull{it.evidence}.filter{it.recordingId==id}.toSet()
        return RussianTaskSuggestions.scan(id,text,existing,{guard();cancelled()},limit).also{guard()}
    }
    fun createTask(draft: TaskDraft, kind: CallTaskKind, nowMs: Long): PrivateTaskLedger =
        store.updateTasks(::guard) { it.add(newPrivateTask(draft,kind,nowMs)) }
    fun editTask(id: String,draft: TaskDraft,kind: CallTaskKind): PrivateTaskLedger =
        store.updateTasks(::guard) { it.edit(id,draft,kind) }
    fun completeTask(id: String,today: LocalDate,nowMs: Long): PrivateTaskLedger =
        store.updateTasks(::guard) { it.complete(id,today,nowMs) }
    fun reopenTask(id: String): PrivateTaskLedger = store.updateTasks(::guard) { it.reopen(id) }
    fun removeTask(id: String): PrivateTaskLedger = store.updateTasks(::guard) { it.remove(id) }

    fun saveAsrQueue(queue: PendingAsrQueue) { guard(); store.saveAsrQueue(queue,::guard) }
    fun pendingAsrQueue(): PendingAsrQueue? { guard(); return store.pendingAsrQueue(::guard) }
    fun clearAsrQueue() { guard(); store.clearAsrQueue(::guard) }

    fun searchTranscripts(query: String, filter: TranscriptSearchFilter = TranscriptSearchFilter(),
                          limit: Int = 50, cancelled: () -> Boolean = { false }): List<TranscriptHit> = synchronized(searchLock) {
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
                                   limit:Int=50,cancelled:()->Boolean={false}):TranscriptSearchReport=synchronized(searchLock){
        guard()
        val cached=indexCache.get()
        if(cached!=null){
            try{return@synchronized TranscriptSearchReport(cached.search(query,limit,filter,cancelled),0,0).also{guard()}}
            finally{if(!isAuthorized()){indexCache.compareAndSet(cached,null);cached.close()}}
        }
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("Index cancelled")}
        val catalog=store.inspectCatalog(check)
        val index=TranscriptIndex(::guard)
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
        val index = TranscriptIndex(::guard)
        try {
            for (record in list()) {
                if (cancelled()) throw java.util.concurrent.CancellationException("Index cancelled")
                transcript(record.id)?.let { index.add(record.id,it,cancelled) }
            }
            guard()
            return index
        } catch (e: Throwable) { index.close(); throw e }
    }

    /** Password is independent of device credentials. Caller owns password and output
     * and must discard incomplete output. No live archive restore in this API. */
    fun exportBackup(output:OutputStream,password:CharArray,cancelled:()->Boolean={false},
                     progress:(Long)->Unit={}):ArchiveBackupReport{
        val check={guard();if(cancelled())throw java.util.concurrent.CancellationException("Backup cancelled")}
        return store.exportBackup(output,password,check,progress).also{check()}
    }

    /** The caller must discard private output if any exception occurs. */
    fun copyVerified(id: UUID, output: OutputStream): ArchiveRecording {
        guard()
        val guarded = object : OutputStream() {
            override fun write(b: Int) { guard(); output.write(b) }
            override fun write(b: ByteArray, off: Int, len: Int) { guard(); output.write(b, off, len) }
        }
        return store.copyVerified(id, guarded).also { guard() }
    }
}
