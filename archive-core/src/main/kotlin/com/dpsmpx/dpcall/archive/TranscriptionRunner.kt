// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import java.util.concurrent.CancellationException

/** Explicit foreground queue: no hidden jobs, no network, no automatic model launch.
 * Results become visible only after a complete transcript has been authenticated and committed.
 * A failed/canceled re-run preserves the prior transcript. */
class TranscriptionRunner(private val archive: AuthorizedArchive) {
    /** Manual recognition is read-only until selectTranscript publishes the reviewed result. */
    fun preview(record: ArchiveRecording, expected: LocalTranscript?, engine: LocalAsrEngine,
                cancelled: () -> Boolean = { false }, onSegment: (TranscriptSegment) -> Unit = {}): TranscriptReview {
        fun stopped() = cancelled() || !archive.isAuthorized()
        fun ensureActive() { if (stopped()) throw CancellationException("Recognition stopped") }
        ensureActive()
        // Share the screen's immutable active text instead of retaining a second decoded copy.
        val versions = archive.transcriptVersions(record.id).let { saved ->
            check(saved?.active == expected) { "Transcript changed" }
            expected?.let { TranscriptVersions(it, saved?.previous) }
        }
        val result = archive.withRecordingAudio(record, ::stopped) { audio, guard ->
            engine.transcribe(audio, ::stopped) { segment -> guard(); onSegment(segment) }
        }
        ensureActive()
        require(result.model == engine.model)
        return TranscriptReview(archive, record, versions, result, restoring = false).also { ensureActive() }
    }

    data class Progress(val completed: Int, val total: Int, val recordingId: UUID?)
    fun run(ids: List<UUID>, engine: LocalAsrEngine, cancelled: () -> Boolean = { false },
            progress: (Progress) -> Unit = {}, onSegment: (UUID,TranscriptSegment) -> Unit = { _,_ -> }) {
        val unique = ids.distinct()
        fun stopped() = cancelled() || !archive.isAuthorized()
        fun check() { if (stopped()) throw CancellationException("Transcription stopped") }
        check()
        progress(Progress(0,unique.size,null))
        for ((i,id) in unique.withIndex()) {
            check()
            progress(Progress(i,unique.size,id))
            val transcript = archive.openAudio(id).use { audio ->
                engine.transcribe(audio,::stopped) { segment ->
                    check()
                    onSegment(id,segment)
                }
            }
            check()
            require(transcript.model == engine.model)
            archive.saveTranscript(id,transcript)
            progress(Progress(i+1,unique.size,id))
        }
    }
}
