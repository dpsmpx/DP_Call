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
    private val analysis=ArchiveConversationAnalysis(store,::guard)
    private val search=ArchiveTranscriptSearch(store,::guard,::isAuthorized,::list,::transcript)
    fun revoke() {
        session.revoke()
        // Do not block the UI while an IO search unwinds; no cache remains reachable here.
        search.revoke()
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
        val check=archiveCancellationCheck(::guard,cancelled,"Import cancelled")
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
        val check=archiveCancellationCheck(::guard,cancelled,"Diagnostic cancelled")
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
        val check=archiveCancellationCheck(::guard,cancelled,"PCM import cancelled")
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
        val check=archiveCancellationCheck(::guard,cancelled,"PCM import cancelled")
        val (info,source)=store.pendingRecordings().source(id,direction,check)
        check()
        return info to importGuarded(source,check,origin=P2pRecordingOrigin(id,direction))
    }

    /** Both directions, independently atomic; cancellation never rolls back a
     * previously completed track. Retain the encrypted original for retry. */
    fun importPendingBoth(id:UUID,cancelled:()->Boolean={false}):List<ImportResult> =
        PcmDirection.values().map{direction->importPendingRecording(id,direction,cancelled).second}

    fun recordingLabel(record:ArchiveRecording,cancelled:()->Boolean={false}):RecordingLabel?{
        val check=archiveCancellationCheck(::guard,cancelled,"Recording labels cancelled")
        require(store.inspectCatalog(check).records.singleOrNull{it.id==record.id}==record)
        return RecordingLabels.forRecord(store.readRecordingLabels(check),record,check)
    }
    fun updateRecordingLabel(record:ArchiveRecording,expected:RecordingLabel?,draft:RecordingLabelDraft?,
        cancelled:()->Boolean={false}):RecordingLabel?{
        val check=archiveCancellationCheck(::guard,cancelled,"Recording labels cancelled")
        return store.updateRecordingLabel(record,expected,draft,check).also{check()}
    }
    fun currentRecordingLabelSource(record:ArchiveRecording,source:NoteEvidence,cancelled:()->Boolean={false}):Boolean{
        val check=archiveCancellationCheck(::guard,cancelled,"Recording label source cancelled")
        check()
        if(store.inspectCatalog(check).records.singleOrNull{it.id==record.id}!=record)return false
        val current=store.readTranscript(record.id,check)?:return false
        return QuestionEvidence.matches(current,source).also{check()}
    }
    fun suggestRecordingLabel(record:ArchiveRecording,cancelled:()->Boolean={false}):RecordingLabelSuggestionReport?{
        val check=archiveCancellationCheck(::guard,cancelled,"Recording label suggestion cancelled")
        require(store.inspectCatalog(check).records.singleOrNull{it.id==record.id}==record)
        val current=store.readTranscript(record.id,check)?:return null
        return RecordingLabelSuggestions.withEvidence(current,check).also{check()}
    }
    fun recordingLabels(cancelled:()->Boolean={false}):List<RecordingLabel>{
        val check=archiveCancellationCheck(::guard,cancelled,"Recording labels cancelled")
        return RecordingLabels.current(store.readRecordingLabels(check),store.inspectCatalog(check).records,check)
    }

    fun audioBookmarks(record:ArchiveRecording,cancelled:()->Boolean={false}):List<AudioBookmark>{
        val check=archiveCancellationCheck(::guard,cancelled,"Bookmarks cancelled")
        require(store.inspectCatalog(check).records.singleOrNull{it.id==record.id}==record)
        return AudioBookmarks.forRecord(store.readAudioBookmarks(check),record,check)
    }
    fun updateAudioBookmark(record:ArchiveRecording,expected:AudioBookmark?,draft:AudioBookmarkDraft?,
        cancelled:()->Boolean={false}):List<AudioBookmark>{
        val check=archiveCancellationCheck(::guard,cancelled,"Bookmarks cancelled")
        return AudioBookmarks.forRecord(store.updateAudioBookmark(record,expected,draft,check),record,check)
    }
    fun <T> withRecordingAudio(record:ArchiveRecording,cancelled:()->Boolean={false},
        read:(SeekableAudio,()->Unit)->T):T{
        val check=archiveCancellationCheck(::guard,cancelled,"Audio access cancelled")
        require(store.inspectCatalog(check).records.singleOrNull{it.id==record.id}==record)
        return store.openAudio(record.id,check).use{source->read(source,check).also{check()}}
    }

    fun savedSearches(cancelled: () -> Boolean = { false }): List<SavedSearch> {
        val check = archiveCancellationCheck(::guard, cancelled, "Saved search read cancelled")
        return store.readSavedSearches(check).also { check() }
    }

    fun saveSearch(input: ArchiveSearchInput, cancelled: () -> Boolean = { false }): List<SavedSearch> {
        val check = archiveCancellationCheck(::guard, cancelled, "Save search cancelled")
        return store.updateSavedSearches(input, null, check).also { check() }
    }

    fun deleteSearch(expected: SavedSearch, cancelled: () -> Boolean = { false }): List<SavedSearch> {
        val check = archiveCancellationCheck(::guard, cancelled, "Delete search cancelled")
        return store.updateSavedSearches(null, expected, check).also { check() }
    }

    fun analysisTemplates(cancelled:()->Boolean={false}):List<SavedAnalysisTemplate>{
        val check=archiveCancellationCheck(::guard,cancelled,"Analysis templates cancelled")
        return store.readAnalysisTemplates(check).also{check()}
    }
    fun updateAnalysisTemplate(expected:SavedAnalysisTemplate?,draft:AnalysisTemplateDraft?,
        cancelled:()->Boolean={false}):List<SavedAnalysisTemplate>{
        val check=archiveCancellationCheck(::guard,cancelled,"Analysis template update cancelled")
        return store.updateAnalysisTemplate(expected,draft,check).also{check()}
    }

    fun contactNotes(scope:HistoryContactScope,cancelled:()->Boolean={false}):List<PrivateContactNote>{
        val check=archiveCancellationCheck(::guard,cancelled,"Contact notes cancelled")
        return store.readContactNotes(check).filter{check();scope.allowsNote(it.key)}.also{check()}
    }
    fun updateContactNote(scope:HistoryContactScope,key:PrivateContactNoteKey,expected:PrivateContactNote?,text:String?,
        cancelled:()->Boolean={false}):List<PrivateContactNote>{
        val check=archiveCancellationCheck(::guard,cancelled,"Contact notes cancelled")
        check();require(scope.allowsNote(key))
        return store.updateContactNote(key,expected,text,check).filter{check();scope.allowsNote(it.key)}.also{check()}
    }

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
            search.invalidate()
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
        val invalidate={search.invalidate();Unit}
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
        synchronized(search.lock) {
            try { store.saveTranscript(id,transcript,::guard) }
            finally { search.invalidate() }
        }
    }

    fun transcriptVersions(id: UUID): TranscriptVersions? = store.readVersions(id, ::guard)

    fun reviewPrevious(record: ArchiveRecording, expected: LocalTranscript): TranscriptReview {
        guard()
        require(store.inspectCatalog(::guard).records.singleOrNull { it.id == record.id } == record)
        val versions = requireNotNull(transcriptVersions(record.id))
        check(versions.active == expected)
        val prior = requireNotNull(versions.previous)
        return TranscriptReview(this, record, TranscriptVersions(expected, prior), prior, restoring = true).also { guard() }
    }

    /** Reject a stale review, even if an intervening change affected only the rollback slot. */
    fun selectTranscript(review: TranscriptReview, cancelled: () -> Boolean = { false }): LocalTranscript {
        val checkAccess = archiveCancellationCheck(::guard, cancelled, "Transcript selection cancelled")
        checkAccess()
        require(review.owner === this && review.selectable)
        val record = review.record
        synchronized(search.lock) {
            synchronized(store) {
                check(store.inspectCatalog(checkAccess).records.singleOrNull { it.id == record.id } == record)
                check(store.readVersions(record.id, checkAccess) == review.baseline) { "Transcript changed" }
                checkAccess()
                try {
                    store.saveVersions(record.id, TranscriptVersions(review.candidate, review.current), checkAccess)
                } finally { search.invalidate() }
            }
        }
        guard()
        return review.candidate
    }

    private fun editActive(id: UUID, edit: (LocalTranscript) -> LocalTranscript): LocalTranscript =
        synchronized(search.lock) {
            synchronized(store) {
                val versions = requireNotNull(store.readVersions(id, ::guard))
                val edited = edit(versions.active)
                if (edited !== versions.active) {
                    try { store.saveVersions(id, versions.copy(active = edited), ::guard) }
                    finally { search.invalidate() }
                }
                guard()
                edited
            }
        }

    fun labelSpeaker(id:UUID,index:Int,fingerprint:String,number:Int?):LocalTranscript =
        editActive(id) { SpeakerLabels.relabel(it,index,fingerprint,number) }

    fun correctTranscript(id:UUID,index:Int,fingerprint:String,replacement:String?):LocalTranscript =
        editActive(id) { TranscriptCorrections.edit(it,index,fingerprint,replacement) }

    fun transcript(id: UUID): LocalTranscript? {
        guard()
        return store.readTranscript(id,::guard)
    }

    fun prepareRangeExport(record:ArchiveRecording,range:AudioExportRange,format:TranscriptExportFormat,
        cancelled:()->Boolean={false}):RangeExportPlan{
        val check=archiveCancellationCheck(::guard,cancelled,"Range export cancelled")
        require(store.inspectCatalog(check).records.singleOrNull{it.id==record.id}==record)
        val digest=if(format.isAudio)store.openAudio(record.id,check).use{
            WaveRangeExport.plan(it,range,check);record.sha256
        }else RangeTranscriptExport.digest(record.id,requireNotNull(store.readTranscript(record.id,check)),range,format,check)
        check()
        return RangeExportPlan(record.id,record.sha256,range,format,digest)
    }

    /** Handoff contains no PCM. Decoder support and exact coverage are checked
     * only in the authenticated export operation, before destination creation. */
    fun prepareDecodedRangeExport(record:ArchiveRecording,range:AudioExportRange,
        cancelled:()->Boolean={false}):RangeExportPlan{
        val check=archiveCancellationCheck(::guard,cancelled,"Range export cancelled")
        require(range.endMs<=DecodedAudioLimits.MAX_DURATION_MS)
        require(store.inspectCatalog(check).records.singleOrNull{it.id==record.id}==record)
        check()
        return RangeExportPlan(record.id,record.sha256,range,TranscriptExportFormat.WAV,record.sha256,true)
    }

    fun <T> withDecodedRangeSource(plan:RangeExportPlan,cancelled:()->Boolean={false},
        read:(SeekableAudio,()->Unit)->T):T{
        val check=archiveCancellationCheck(::guard,cancelled,"Range export cancelled")
        require(plan.decodedAudio&&plan.format.isAudio&&plan.digest==plan.audioHash)
        val record=requireNotNull(store.inspectCatalog(check).records.singleOrNull{it.id==plan.recordingId})
        require(record.sha256==plan.audioHash)
        return store.openAudio(record.id,check).use{source->read(source,check).also{check()}}
    }

    /** Validate and resolve before the caller opens the destination. */
    fun writeRangeExport(plan:RangeExportPlan,open:()->OutputStream,cancelled:()->Boolean={false}){
        val check=archiveCancellationCheck(::guard,cancelled,"Range export cancelled")
        require(!plan.decodedAudio)
        val record=requireNotNull(store.inspectCatalog(check).records.singleOrNull{it.id==plan.recordingId})
        require(record.sha256==plan.audioHash)
        if(plan.format.isAudio){
            require(plan.digest==record.sha256)
            store.openAudio(record.id,check).use{source->
                val cut=WaveRangeExport.plan(source,plan.range,check)
                check();open().use{WaveRangeExport.write(source,cut,it,check)}
            }
        }else{
            val current=requireNotNull(store.readTranscript(record.id,check))
            require(RangeTranscriptExport.digest(record.id,current,plan.range,plan.format,check)==plan.digest){"Transcript changed"}
            check();open().use{RangeTranscriptExport.write(record.id,current,plan.range,plan.format,it,check)}
        }
        check()
    }

    fun exportTranscript(id:UUID,format:TranscriptExportFormat,output:OutputStream,cancelled:()->Boolean={false}){
        val check=archiveCancellationCheck(::guard,cancelled,"Export cancelled")
        check()
        val current=store.readTranscript(id,check)?:throw IllegalArgumentException("Missing transcript")
        TranscriptExport.write(id,current,format,output,check)
    }

    fun resolveTaskSource(expected: CallTask, cancelled: () -> Boolean = { false }): TaskSourceResult =
        analysis.resolveTaskSource(expected, cancelled)

    fun reviewTaskEvidence(taskId:String,cancelled:()->Boolean={false}):TaskEvidenceReview=
        analysis.reviewTaskEvidence(taskId,cancelled)

    fun analyzeConversation(id:UUID,cancelled:()->Boolean={false}):ConversationNotes=
        analysis.analyzeConversation(id,cancelled)

    fun analyzeTemplate(id:UUID,template:ConversationAnalysisTemplate,cancelled:()->Boolean={false}):ConversationNotes=
        analysis.analyzeTemplate(id,template,cancelled)

    fun prepareAnalysisExport(record:ArchiveRecording,template:ConversationAnalysisTemplate,report:ConversationNotes,
        format:TranscriptExportFormat,cancelled:()->Boolean={false}):AnalysisExportPlan=
        analysis.prepareAnalysisExport(record,template,report,format,cancelled)

    fun resolveAnalysisExport(plan:AnalysisExportPlan,cancelled:()->Boolean={false}):ByteArray=
        analysis.resolveAnalysisExport(plan,cancelled)

    fun currentNoteSource(record:ArchiveRecording,note:ConversationNote,cancelled:()->Boolean={false}):Boolean=
        analysis.currentNoteSource(record,note,cancelled)

    fun communicationTopics(window: CommunicationWindow, recent: List<PeerHistoryEntry>?,
                            cancelled: () -> Boolean = { false }): CommunicationTopicReport =
        analysis.communicationTopics(window, recent, cancelled)

    fun contactContext(scope:HistoryContactScope,recent:List<PeerHistoryEntry>?,cancelled:()->Boolean={false}):ContactContextReport=
        analysis.contactContext(scope,recent,cancelled)

    fun questionContact(scope:HistoryContactScope,recent:List<PeerHistoryEntry>?,question:String,fileQuery:String="",
        cancelled:()->Boolean={false}):ContactQuestionReport=
        analysis.questionContact(scope,recent,question,fileQuery,cancelled)

    fun contactQuestionSource(scope:HistoryContactScope,recent:List<PeerHistoryEntry>?,hit:ArchiveQuestionMatch,
        cancelled:()->Boolean={false}):ArchiveRecording?=
        analysis.contactQuestionSource(scope,recent,hit,cancelled)

    fun questionConversation(id:UUID,question:String,cancelled:()->Boolean={false}):QuestionReport=
        analysis.questionConversation(id,question,cancelled)

    fun questionArchive(question:String,fileQuery:String="",cancelled:()->Boolean={false}):ArchiveQuestionReport=
        analysis.questionArchive(question,fileQuery,cancelled)

    fun relatedConversations(id:UUID,fileQuery:String="",cancelled:()->Boolean={false}):RelatedConversationReport=
        analysis.relatedConversations(id,fileQuery,cancelled)

    fun compareConversations(first:ArchiveRecording,second:ArchiveRecording,cancelled:()->Boolean={false}):ConversationComparison=
        analysis.compareConversations(first,second,cancelled)

    /** Prepare only from current authenticated sources. No model invocation, storage or transport. */
    fun prepareEvidenceSelection(question:String,candidates:List<EvidenceCandidate>,
        cancelled:()->Boolean={false}):EvidenceSelectionRequest=
        analysis.prepareEvidenceSelection(question,candidates,cancelled)

    /** Validate all supplied sources, including omitted ones, before ranking. */
    fun preparePrioritizedEvidenceSelection(question:String,candidates:List<EvidenceCandidate>,
        cancelled:()->Boolean={false}):EvidenceSelectionRequest=
        analysis.preparePrioritizedEvidenceSelection(question,candidates,cancelled)

    /** No unverified generated prose crosses this result boundary. */
    fun resolveEvidenceSelection(request:EvidenceSelectionRequest,answer:String,complete:Boolean,
        cancelled:()->Boolean={false}):EvidenceSelectionResult=
        analysis.resolveEvidenceSelection(request,answer,complete,cancelled)

    /** Independent lexical veto; no model prose or inferred factual values. */
    fun resolveGuardedEvidenceSelection(request:EvidenceSelectionRequest,answer:String,complete:Boolean,
        cancelled:()->Boolean={false}):GuardedEvidenceSelection=
        analysis.resolveGuardedEvidenceSelection(request,answer,complete,cancelled)

    fun tasks(): PrivateTaskLedger { guard(); return store.readTasks(::guard) }
    /** Read-only handoff. A null result means the interval is already in the task list. */
    fun proposeOpenQuestion(record: ArchiveRecording, note: ConversationNote,
                            cancelled: () -> Boolean = { false }): TaskProposal? {
        val check=archiveCancellationCheck(::guard,cancelled,"Question review cancelled")
        check()
        val source=note.evidence
        require(note.kind==NoteKind.OPEN_QUESTION && RussianTaskSuggestions.isOpenQuestion(source.quote))
        require(currentNoteSource(record,note,cancelled)) { "Source changed" }
        val evidence=TaskEvidence(record.id,source.startMs,source.endMs)
        val existing=store.readTasks(check).tasks.any{it.evidence==evidence}
        check()
        if(existing)return null
        return RussianTaskSuggestions.proposal(CallTaskKind.OPEN_QUESTION,evidence,source.fingerprint,source.quote)
    }

    fun confirmTask(proposal: TaskProposal, edited: Task, nowMs: Long): PrivateTaskLedger {
        guard()
        return store.updateTasks(::guard) { ledger ->
            val evidence=proposal.evidence
            val transcript=store.readTranscript(evidence.recordingId,::guard)
                ?: throw IllegalArgumentException("Missing evidence transcript")
            val row=CallTaskRules.confirm(proposal,edited,nowMs)
            if(row.kind==CallTaskKind.OPEN_QUESTION) {
                require(row.sourceFingerprint!=null && ledger.tasks.none{it.evidence==evidence})
            }
            if(row.sourceFingerprint!=null) {
                require(TaskEvidenceChecks.review(row,transcript,::guard).status==TaskEvidenceStatus.CURRENT)
            } else {
                require(transcript.segments.any { it.startMs==evidence.startMs && it.endMs==evidence.endMs })
            }
            ledger.add(row)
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
                          limit: Int = 50, cancelled: () -> Boolean = { false }): List<TranscriptHit> =
        search.searchTranscripts(query,filter,limit,cancelled)

    fun searchAvailableTranscripts(input: ArchiveSearchInput, limit: Int = 50,
                                   cancelled: () -> Boolean = { false }): TranscriptSearchReport =
        search.searchAvailableTranscripts(input, limit, cancelled)

    /** Partial results have explicit coverage; never cache a partial index. */
    fun searchAvailableTranscripts(query:String,filter:TranscriptSearchFilter=TranscriptSearchFilter(),
                                   limit:Int=50,cancelled:()->Boolean={false}):TranscriptSearchReport=
        search.searchAvailableTranscripts(query,filter,limit,cancelled)

    fun buildTranscriptIndex(cancelled: () -> Boolean = { false }): TranscriptIndex =
        search.buildTranscriptIndex(cancelled)

    /** Password is independent of device credentials. Caller owns password and output
     * and must discard incomplete output. No live archive restore in this API. */
    fun exportBackup(output:OutputStream,password:CharArray,cancelled:()->Boolean={false},
                     progress:(Long)->Unit={}):ArchiveBackupReport{
        val check=archiveCancellationCheck(::guard,cancelled,"Backup cancelled")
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
