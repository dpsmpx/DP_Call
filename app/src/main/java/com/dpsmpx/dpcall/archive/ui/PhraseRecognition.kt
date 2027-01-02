// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.archive.ArchiveRecording
import com.dpsmpx.dpcall.archive.TranscriptSegment
import com.dpsmpx.dpcall.archive.platform.PhraseWindow
import com.dpsmpx.dpcall.archive.platform.VoskModelRepository
import com.dpsmpx.dpcall.webrtc.NoiseLevel
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock

/** This path may propose text, never write it. The editor owns and cancels the job. */
internal suspend fun ArchiveActivity.retryPhrase(
    record: ArchiveRecording, index: Int, segment: TranscriptSegment, noise: NoiseLevel, normalize: Boolean
): String? {
    val active = archive ?: throw CancellationException()
    val stamp = generation
    fun current() = resumed && !busy && stamp == generation && archive === active &&
        active.isAuthorized() && callsPermitArchive() && selectedTranscript?.first == record &&
        selectedTranscript?.second?.segments?.getOrNull(index) == segment && textEdit == (index to segment)
    if (!current()) throw CancellationException()
    require(PhraseWindow.supported(segment))
    cancelPlaybackRepeat(pause = true)
    disablePlaybackSilence()
    val result = withContext(Dispatchers.IO) {
        val worker = coroutineContext.job
        fun cancelled() = !worker.isActive || !active.isAuthorized() || !callsPermitArchive()
        ArchiveActivity.WRITER.withLock {
            if (cancelled()) throw CancellationException()
            check(active.transcript(record.id)?.segments?.getOrNull(index) == segment)
            val repo = VoskModelRepository(applicationContext)
            repo.withEngine(::cancelled, normalize = normalize, noise = noise) { engine ->
                active.withRecordingAudio(record, ::cancelled) { source, guard ->
                    engine.phrase(source, segment) { guard(); false }
                }
            }
        }
    }
    if (!current()) throw CancellationException()
    return result
}
