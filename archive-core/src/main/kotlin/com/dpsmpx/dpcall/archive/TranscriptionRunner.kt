// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import java.util.concurrent.CancellationException

/** Explicit foreground queue: no hidden jobs, no network, no automatic model launch.
 * Results become visible only after a complete transcript has been authenticated and committed.
 * A failed/canceled re-run preserves the prior transcript. */
class TranscriptionRunner(private val archive: AuthorizedArchive) {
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
