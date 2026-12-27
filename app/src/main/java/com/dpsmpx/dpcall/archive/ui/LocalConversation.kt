// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.lifecycle.lifecycleScope
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.platform.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock

internal class LocalReply(val model: LocalLanguageModel, val message: Int,
    val quotes: List<NoteEvidence> = emptyList(), val supplied: Int = 0, val omitted: Int = 0)

internal suspend fun selectConversationEvidence(active: AuthorizedArchive, id: UUID, query: String,
    model: LocalLanguageModel, permitted: () -> Boolean,
    infer: suspend (EvidenceSelectionRequest) -> String): LocalReply {
    val job = currentCoroutineContext().job
    fun cancelled() = !job.isActive || !permitted() || !active.isAuthorized()
    val request = withContext(Dispatchers.IO) {
        ArchiveActivity.WRITER.withLock {
            val report = active.questionConversation(id, query, ::cancelled)
            val candidates = report.matches.map { EvidenceCandidate(id, it.evidence) }
            active.preparePrioritizedEvidenceSelection(query, candidates, ::cancelled)
        }
    }
    if (request.sources.isEmpty()) return LocalReply(model, R.string.llm_no_candidates)
    if (cancelled()) throw CancellationException()
    // Never hold the archive writer mutex while loading weights or running inference.
    val ids = infer(request)
    if (cancelled()) throw CancellationException()
    val result = withContext(Dispatchers.IO) {
        ArchiveActivity.WRITER.withLock {
            active.resolveGuardedEvidenceSelection(request, ids, true, ::cancelled)
        }
    }
    val message = when {
        result.status == EvidenceSelectionStatus.STALE -> R.string.llm_stale
        result.status == EvidenceSelectionStatus.UNKNOWN -> R.string.llm_no_selection
        result.status != EvidenceSelectionStatus.SELECTED -> R.string.llm_failed
        result.sources.isEmpty() -> R.string.llm_no_selection
        else -> R.string.llm_selected
    }
    return LocalReply(model, message, result.sources.map { it.candidate.evidence },
        request.sources.size, request.omitted)
}

internal fun ArchiveActivity.askLocalModel(record: ArchiveRecording, query: String, model: LocalLanguageModel) {
    val active = archive ?: return
    val stamp = generation
    fun current() = generation == stamp && resumed && questionOpen && active === archive &&
        selectedTranscript?.first?.id == record.id && active.isAuthorized() && callsPermitArchive()
    if (busy || !current() || query.isBlank() || !LocalInference.supported()) return
    busy = true
    analysisRunning = true
    questionFailed = false
    questionReport = null
    localReply = null
    operation = lifecycleScope.launch {
        try {
            val answer = selectConversationEvidence(active, record.id, query, model, ::callsPermitArchive) { request ->
                LocalInference.select(this@askLocalModel, model, request) { active.isAuthorized() && callsPermitArchive() }
            }
            if (current()) localReply = answer
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (current()) localReply = LocalReply(model, when ((e as? InferenceFailure)?.problem) {
                InferenceProblem.UNSUPPORTED -> R.string.llm_unsupported
                InferenceProblem.MEMORY -> R.string.llm_memory
                InferenceProblem.MODEL -> R.string.archive_llm_damaged
                InferenceProblem.TIMEOUT -> R.string.llm_timeout
                else -> R.string.llm_failed
            })
        } finally {
            if (stamp == generation) { busy = false; analysisRunning = false }
        }
    }
}
