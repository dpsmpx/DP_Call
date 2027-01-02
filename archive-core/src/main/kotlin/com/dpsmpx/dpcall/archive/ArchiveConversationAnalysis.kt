// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import com.dpsmpx.dpcall.archive.tasks.*

/** Session-guarded read-only analysis. No worker grant, model invocation or cache.
 * Keep source validation and current-transcript reads at their original boundaries. */
internal class ArchiveConversationAnalysis(
    private val store:EncryptedArchiveStore,
    private val guard:()->Unit
){
    fun reviewTaskEvidence(taskId:String,cancelled:()->Boolean={false}):TaskEvidenceReview{
        val check=archiveCancellationCheck(guard,cancelled,"Review cancelled")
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

    fun resolveTaskSource(expected: CallTask, cancelled: () -> Boolean): TaskSourceResult {
        val check = archiveCancellationCheck(guard, cancelled, "Source lookup cancelled")
        check()
        val task = store.readTasks(check).tasks.singleOrNull { it.task.id == expected.task.id }
        check()
        if (task == null) return TaskSourceResult.Rejected(TaskEvidenceStatus.MISSING)
        if (task != expected) return TaskSourceResult.Rejected(TaskEvidenceStatus.CHANGED)
        val evidence = task.evidence ?: return TaskSourceResult.Rejected(TaskEvidenceStatus.MISSING)
        if (task.sourceFingerprint == null) return TaskSourceResult.Rejected(TaskEvidenceStatus.LEGACY)
        return try {
            val record = store.inspectCatalog(check).records.singleOrNull { it.id == evidence.recordingId }
            val versions = record?.let { store.readVersions(it.id, check) }
            val transcript = versions?.active
            val location = TaskEvidenceChecks.locate(task, transcript, check)
            check()
            if (record == null || transcript == null || location.index == null)
                TaskSourceResult.Rejected(location.status)
            else TaskSourceResult.Found(record, transcript, location.index, versions.previous != null)
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (e: SecurityException) {
            throw e
        } catch (_: Exception) {
            check()
            TaskSourceResult.Rejected(TaskEvidenceStatus.UNAVAILABLE)
        }
    }

    fun analyzeConversation(id:UUID,cancelled:()->Boolean={false}):ConversationNotes{
        val check=archiveCancellationCheck(guard,cancelled,"Analysis cancelled")
        check()
        val current=store.readTranscript(id,check)?:throw IllegalArgumentException("Missing transcript")
        return RussianConversationNotes.analyze(id,current,check)
    }

    fun analyzeTemplate(id:UUID,template:ConversationAnalysisTemplate,cancelled:()->Boolean={false}):ConversationNotes{
        val check=archiveCancellationCheck(guard,cancelled,"Template analysis cancelled")
        val current=store.readTranscript(id,check)?:throw IllegalArgumentException("Missing transcript")
        return template.select(RussianConversationNotes.analyze(id,current,check),current,check).also{check()}
    }

    fun prepareAnalysisExport(record:ArchiveRecording,template:ConversationAnalysisTemplate,report:ConversationNotes,
        format:TranscriptExportFormat,cancelled:()->Boolean={false}):AnalysisExportPlan{
        val check=archiveCancellationCheck(guard,cancelled,"Analysis export cancelled")
        check()
        require(store.inspectCatalog(check).records.singleOrNull{it.id==record.id}==record)
        val current=analyzeTemplate(record.id,template,cancelled)
        require(current==report){"Analysis changed"}
        return AnalysisExport.prepare(current,template,format,check).also{check()}
    }

    fun resolveAnalysisExport(plan:AnalysisExportPlan,cancelled:()->Boolean={false}):ByteArray{
        val check=archiveCancellationCheck(guard,cancelled,"Analysis export cancelled")
        check()
        require(store.inspectCatalog(check).records.count{it.id==plan.recordingId}==1)
        val current=analyzeTemplate(plan.recordingId,plan.template,cancelled)
        return AnalysisExport.resolve(plan,current,check).also{check()}
    }

    fun currentNoteSource(record:ArchiveRecording,note:ConversationNote,cancelled:()->Boolean={false}):Boolean{
        val check=archiveCancellationCheck(guard,cancelled,"Note source cancelled")
        check()
        if(store.inspectCatalog(check).records.singleOrNull{it.id==record.id}!=record)return false
        val current=store.readTranscript(record.id,check)?:return false
        return QuestionEvidence.matches(current,note.evidence).also{check()}
    }

    private data class HistorySources(val catalog:CatalogInspection,val system:List<SystemCallEntry>,
        val links:List<CallRecordingAssociation>,val peers:List<PeerHistoryEntry>?)

    private fun historySources(includePeer:Boolean,recent:List<PeerHistoryEntry>?,check:()->Unit):HistorySources{
        check()
        val catalog=store.inspectCatalog(check)
        val system=store.readSystemHistory(check)
        val links=store.systemCallLinks(check)
        val peers=if(!includePeer||recent==null)null else try{
            ArchivedPeerHistory.view(store.readPeerHistory(check),recent,check)
        }catch(e:java.util.concurrent.CancellationException){throw e}
        catch(e:SecurityException){throw e}
        catch(_:Exception){check();null}
        check()
        return HistorySources(catalog,system,links,peers)
    }

    fun communicationTopics(window: CommunicationWindow, recent: List<PeerHistoryEntry>?,
                            cancelled: () -> Boolean): CommunicationTopicReport {
        val check = archiveCancellationCheck(guard, cancelled, "Communication topics cancelled")
        val sources = historySources(window.rows.any { it is UnifiedHistoryRow.Peer }, recent, check)
        return CommunicationTopics.analyze(window, sources.system, sources.peers, sources.links, sources.catalog,
            read = { id -> store.readTranscript(id, check) }, guard = check).also { check() }
    }

    fun contactContext(scope:HistoryContactScope,recent:List<PeerHistoryEntry>?,cancelled:()->Boolean={false}):ContactContextReport{
        val check=archiveCancellationCheck(guard,cancelled,"Contact context cancelled")
        val sources=historySources(scope.includesPeer,recent,check)
        return ContactContextSearch.search(scope,sources.system,sources.peers,sources.links,sources.catalog.records,
            sources.catalog.metadataFailures,read={id->store.readTranscript(id,check)},guard=check).also{check()}
    }

    fun questionContact(scope:HistoryContactScope,recent:List<PeerHistoryEntry>?,question:String,fileQuery:String="",
        cancelled:()->Boolean={false}):ContactQuestionReport{
        val check=archiveCancellationCheck(guard,cancelled,"Contact question cancelled")
        val s=historySources(scope.includesPeer,recent,check)
        return ContactQuestionSearch.search(scope,s.system,s.peers,s.links,s.catalog.records,
            s.catalog.metadataFailures,question,fileQuery,read={id->store.readTranscript(id,check)},guard=check).also{check()}
    }

    fun contactQuestionSource(scope:HistoryContactScope,recent:List<PeerHistoryEntry>?,hit:ArchiveQuestionMatch,
        cancelled:()->Boolean={false}):ArchiveRecording?{
        val check=archiveCancellationCheck(guard,cancelled,"Contact source cancelled")
        val s=historySources(scope.includesPeer,recent,check)
        return ContactQuestionSearch.currentSource(scope,s.system,s.peers,s.links,s.catalog.records,
            hit,read={id->store.readTranscript(id,check)},guard=check).also{check()}
    }

    fun questionConversation(id:UUID,question:String,cancelled:()->Boolean={false}):QuestionReport{
        val check=archiveCancellationCheck(guard,cancelled,"Question cancelled")
        check()
        val current=store.readTranscript(id,check)?:throw IllegalArgumentException("Missing transcript")
        val report=RussianQuestionRetriever.retrieve(id,current,question,check)
        require(report.recordingId==id&&report.matches.all{check();QuestionEvidence.matches(current,it.evidence)})
        check()
        return report
    }

    fun questionArchive(question:String,fileQuery:String="",cancelled:()->Boolean={false}):ArchiveQuestionReport{
        val check=archiveCancellationCheck(guard,cancelled,"Archive question cancelled")
        check()
        val catalog=store.inspectCatalog(check)
        return ArchiveQuestionSearch.search(catalog.records,catalog.metadataFailures,question,fileQuery,
            read={id->store.readTranscript(id,check)},guard=check).also{check()}
    }

    fun relatedConversations(id:UUID,fileQuery:String="",cancelled:()->Boolean={false}):RelatedConversationReport{
        val check=archiveCancellationCheck(guard,cancelled,"Related search cancelled")
        check()
        val source=store.readTranscript(id,check)?:throw IllegalArgumentException("Missing transcript")
        val catalog=store.inspectCatalog(check)
        return RelatedConversationSearch.search(id,source,catalog.records,catalog.metadataFailures,fileQuery,
            read={other->store.readTranscript(other,check)},guard=check).also{check()}
    }

    fun compareConversations(first:ArchiveRecording,second:ArchiveRecording,cancelled:()->Boolean={false}):ConversationComparison{
        val check=archiveCancellationCheck(guard,cancelled,"Comparison cancelled")
        check()
        require(first.id!=second.id)
        val catalog=store.inspectCatalog(check)
        require(catalog.records.singleOrNull{it.id==first.id}==first&&
            catalog.records.singleOrNull{it.id==second.id}==second){"Recording changed"}
        val a=store.readTranscript(first.id,check)?:throw IllegalArgumentException("Missing first transcript")
        val b=store.readTranscript(second.id,check)?:throw IllegalArgumentException("Missing second transcript")
        return RelatedConversationSearch.compare(first,second,a,b,check).also{check()}
    }

    /** Prepare only from current authenticated sources. No model invocation, storage or transport. */
    fun prepareEvidenceSelection(question:String,candidates:List<EvidenceCandidate>,
        cancelled:()->Boolean={false}):EvidenceSelectionRequest{
        val check=archiveCancellationCheck(guard,cancelled,"Selection cancelled")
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
        val check=archiveCancellationCheck(guard,cancelled,"Selection cancelled")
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
        val check=archiveCancellationCheck(guard,cancelled,"Selection cancelled")
        return LocalEvidenceSelection.resolve(request,answer,complete,
            current={id->store.readTranscript(id,check)},guard=check).also{check()}
    }

    /** Independent lexical veto; no model prose or inferred factual values. */
    fun resolveGuardedEvidenceSelection(request:EvidenceSelectionRequest,answer:String,complete:Boolean,
        cancelled:()->Boolean={false}):GuardedEvidenceSelection{
        val check=archiveCancellationCheck(guard,cancelled,"Selection cancelled")
        return ExplicitFactEvidence.apply(request,answer,complete,
            current={id->store.readTranscript(id,check)},guard=check).also{check()}
    }
}
