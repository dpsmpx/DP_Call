// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock

private const val AGREEMENT_QUESTION =
    "О чём прямо договорились или что пообещали сделать? Исключи вопросы, просьбы, отрицания и предположения."

// A bare "Договорились" does not identify any terms. The small models also
// accept bare confirmations, so exclude them before constructing the prompt.
private val word = Regex("""[\p{L}\p{N}]+""")
private val uncertain = Regex("""\b(не|нет|ли|передумали|отменили|отменяется)\b""", RegexOption.IGNORE_CASE)

// Limit inference to the categories the reader chose. A decision and a promise
// in the same segment occupy one slot. Give later revisions priority.
internal fun ConversationNotes.agreementSources(): List<ConversationNote> = notes
    .filter { it.kind == NoteKind.DECISION || it.kind == NoteKind.PROMISE }
    .distinctBy { it.evidence.index }
    .filter {
        val text = it.evidence.quote
        word.findAll(text).take(2).count() == 2 && !uncertain.containsMatchIn(text)
    }
    .sortedByDescending { it.evidence.index }

internal suspend fun selectAgreements(
    active: AuthorizedArchive, report: ConversationNotes, template: ConversationAnalysisTemplate,
    model: LocalLanguageModel, permitted: () -> Boolean,
    infer: suspend (EvidenceSelectionRequest) -> String
): LocalReply {
    val job = currentCoroutineContext().job
    fun cancelled() = !job.isActive || !permitted() || !active.isAuthorized()
    val id = report.recordingId
    fun fresh() = active.analyzeTemplate(id, template, ::cancelled) == report
    val candidates = report.agreementSources()
    val request = withContext(Dispatchers.IO) {
        ArchiveActivity.WRITER.withLock {
            if (!fresh()) return@withLock null
            active.preparePrioritizedEvidenceSelection(AGREEMENT_QUESTION,
                candidates.take(RussianQuestionRetriever.MAX_RESULTS).map { EvidenceCandidate(id, it.evidence) },
                ::cancelled)
        }
    } ?: return LocalReply(model, R.string.llm_stale)
    if (request.sources.isEmpty()) return LocalReply(model, R.string.agreements_empty, omitted = candidates.size)
    if (cancelled()) throw CancellationException()
    val answer = infer(request)
    if (cancelled()) throw CancellationException()
    val result = withContext(Dispatchers.IO) {
        ArchiveActivity.WRITER.withLock {
            // A later amendment can change the report without touching a supplied quote.
            if (!fresh()) return@withLock null
            active.resolveGuardedEvidenceSelection(request, answer, true, ::cancelled)
        }
    } ?: return LocalReply(model, R.string.llm_stale)
    if (cancelled()) throw CancellationException()
    return LocalReply(model, result.message(),
        result.sources.map { it.candidate.evidence }.sortedBy { it.index },
        request.sources.size, candidates.size - request.sources.size)
}

internal fun ArchiveActivity.reviewAgreements(
    record: ArchiveRecording, template: ConversationAnalysisTemplate, model: LocalLanguageModel
) {
    val report = conversationNotes ?: return
    if (report.recordingId != record.id || report.agreementSources().isEmpty()) return
    runLocalAnalysis(record, model, { notesTemplateOpen && conversationNotes === report }) { active, infer ->
        selectAgreements(active, report, template, model, ::callsPermitArchive, infer)
    }
}
