// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.content.Intent
import androidx.lifecycle.lifecycleScope
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.platform.ArchiveFilterFailure
import com.dpsmpx.dpcall.archive.platform.VoskModelRepository
import com.dpsmpx.dpcall.webrtc.NoiseLevel
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import com.dpsmpx.dpcall.archive.ui.ArchiveActivity.AsrRunReport

internal fun ArchiveActivity.models() {
    if (!busy) startActivity(Intent(this,AsrModelsActivity::class.java))
}


internal fun ArchiveActivity.transcribe(record: ArchiveRecording,diarize:Boolean=false,normalize:Boolean=false, noise: NoiseLevel = NoiseLevel.OFF) {
    val selected = selectedTranscript ?: return
    if (selected.first != record || !resumed || !callsPermitArchive() || busy || transcriptReview != null) return
    clearQuestion()
    conversationNotes=null
    suggestionBatch=null
    suggestionRecord=null
    val active = archive ?: return
    if (busy || !active.isAuthorized()) return
    signalQuality=null
    asrPerformance=null
    closePlayer()
    val stamp = generation
    busy = true
    transcribing = true
    asrSegments = 0
    status = null
    operation = lifecycleScope.launch {
        val worker = currentCoroutineContext().job
        try {
            val result = withContext(Dispatchers.IO) {
                ArchiveActivity.WRITER.withLock {
                    val repo = VoskModelRepository(this@transcribe)
                    val cancelled = { !worker.isActive || !active.isAuthorized() || !callsPermitArchive() }
                    var segments = 0
                    var quality:PcmSignalQuality?=null
                    var performance:AsrPerformance?=null
                    var setupNanos=0L
                    val review = repo.withEngine(cancelled,diarize,normalize,onQuality={quality=it},
                        onPerformance={performance=it},onModelReady={setupNanos=it},noise=noise) { engine ->
                        TranscriptionRunner(active).preview(record, selected.second, engine, cancelled,
                            onSegment = {
                                val count = ++segments
                                runOnUiThread { if (stamp == generation && transcribing) asrSegments = count }
                            })
                    }
                    val speakers = repo.speakerVerified(cancelled)
                    // Only the first run can publish without a review.
                    if (review.current == null) active.selectTranscript(review, cancelled)
                    Triple(review, speakers, quality to performance?.let { AsrRunReport(record.id,it,setupNanos,diarize,noise) })
                }
            }
            if (stamp == generation && active.isAuthorized() && callsPermitArchive() && selectedTranscript === selected) {
                val review = result.first
                if (review.current == null) showSelectedVersion(review)
                else transcriptReview = review
                speakerAvailable=result.second
                signalQuality=result.third.first?.let{record.id to it}
                asrPerformance=result.third.second
            }
        } catch (e: CancellationException) {
            if (stamp == generation) status = R.string.archive_asr_cancelled
            throw e
        } catch (_: ArchiveFilterFailure) {
            if (stamp == generation) status = R.string.archive_filter_asr_error
        } catch (_: Exception) { if (stamp == generation) status = R.string.archive_asr_error }
        catch (_: LinkageError) { if (stamp == generation) status = R.string.archive_asr_error }
        finally { if (stamp == generation) { busy = false; transcribing = false } }
    }
}

private fun ArchiveActivity.showSelectedVersion(review: TranscriptReview) {
    closePlayer()
    clearQuestion()
    conversationNotes = null
    suggestionBatch = null
    suggestionRecord = null
    searchMode = false
    invalidateSearchResults()
    transcriptAnchor = null
    if (review.restoring) {
        signalQuality = null
        asrPerformance = null
    }
    previousTranscriptFor = review.record.id.takeIf { review.current != null }
    selectedTranscript = review.record to review.candidate
    transcriptReview = null
}

internal fun ArchiveActivity.reviewPreviousTranscript() {
    val active = archive ?: return
    val selected = selectedTranscript ?: return
    val current = selected.second ?: return
    if (busy || !resumed || !active.isAuthorized() || !callsPermitArchive() || transcriptReview != null) return
    closePlayer()
    val stamp = generation
    busy = true
    status = null
    operation = lifecycleScope.launch {
        try {
            val review = withContext(Dispatchers.IO) {
                ArchiveActivity.WRITER.withLock { active.reviewPrevious(selected.first, current) }
            }
            if (stamp == generation && active.isAuthorized() && callsPermitArchive() && selectedTranscript === selected) {
                transcriptReview = review
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { if (stamp == generation) status = R.string.archive_version_error }
        finally { if (stamp == generation) busy = false }
    }
}

internal fun ArchiveActivity.acceptTranscriptVersion(review: TranscriptReview) {
    val active = archive ?: return
    if (busy || !resumed || !active.isAuthorized() || !callsPermitArchive() || !review.selectable ||
        transcriptReview !== review || selectedTranscript?.first != review.record) return
    val stamp = generation
    busy = true
    status = null
    operation = lifecycleScope.launch {
        val worker = currentCoroutineContext().job
        try {
            withContext(Dispatchers.IO) {
                ArchiveActivity.WRITER.withLock {
                    active.selectTranscript(review) { !worker.isActive || !callsPermitArchive() }
                }
            }
            if (stamp == generation && active.isAuthorized() && callsPermitArchive()) showSelectedVersion(review)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            if (stamp == generation) {
                transcriptReview = null
                status = R.string.archive_version_error
            }
        } finally { if (stamp == generation) busy = false }
    }
}
