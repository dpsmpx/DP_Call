// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.SpeechExcerpt
import com.dpsmpx.dpcall.archive.ArchiveRecording
import com.dpsmpx.dpcall.archive.LocalTranscript
import com.dpsmpx.dpcall.archive.TranscriptWord
import com.dpsmpx.dpcall.archive.platform.ArchiveExcerptDecoder
import com.dpsmpx.dpcall.ui.call.VoicePreviewSession
import com.dpsmpx.dpcall.webrtc.*
import kotlinx.coroutines.*

/** The highlighted word must fit entirely inside the decoded interval. */
internal class WordExcerpt private constructor(val startMs: Int, val minSamples: Int) {
    companion object {
        fun forReview(word: TranscriptWord): WordExcerpt? {
            val spare = SpeechExcerpt.DURATION_MS - (word.endMs - word.startMs)
            if (!word.needsReview || spare < 0) return null
            val start = (word.startMs - spare / 2).coerceAtLeast(0)
            return WordExcerpt(start.toInt(), ((word.endMs - start) * SpeechExcerpt.RATE / 1000).toInt())
        }
    }
}

internal class ArchiveSoundComparison(
    val startMs: Int, private val scope: CoroutineScope, audio: PreviewAudio,
    private val model: RnnoiseWeights?, private val permitted: () -> Boolean
) {
    val session = VoicePreviewSession(scope, audio, model)
    var loading by mutableStateOf(true)
        private set
    var neural by mutableStateOf(false)
        private set
    private var load: Job? = null
    private var closed = false

    var wordPreview by mutableStateOf(false)
        private set

    fun prepare(word: WordExcerpt? = null, read: (ShortArray, () -> Boolean) -> Int) {
        require(word == null || startMs == word.startMs)
        check(load == null && !closed)
        wordPreview = word != null
        load = scope.launch {
            val buffer = ShortArray(PREVIEW_SAMPLES)
            try {
                val count = withContext(Dispatchers.IO) {
                    val job = coroutineContext.job
                    read(buffer) { !job.isActive || !permitted() }
                }
                ensureActive()
                if (!closed && permitted() && count >= (word?.minSamples ?: 1)) {
                    session.loadExcerpt(buffer, count)
                    if (word != null) play(NoiseLevel.OFF)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Leave the normal player available even if the decoder cannot seek.
            } finally {
                buffer.fill(0)
                loading = false
            }
            if (session.ready && model != null) {
                neural = withContext(Dispatchers.IO) {
                    runCatching { model.present() && RnnoisePreview.supported }.getOrDefault(false)
                }
            }
        }
    }

    fun play(noise: NoiseLevel, levelVoice: Boolean = false) {
        if (closed || !permitted() || !session.ready || (noise == NoiseLevel.RNNOISE && !neural)) return
        if (noise == NoiseLevel.OFF) session.start(PreviewAction.ORIGINAL, CallSound.ORIGINAL)
        else session.start(PreviewAction.INCOMING, CallSound(incoming = SoundChannel(noise, levelVoice)))
    }

    fun close() {
        closed = true
        load?.cancel()
        session.clear()
    }
}

internal fun ArchiveActivity.closeSoundComparison() {
    soundComparison?.close()
    soundComparison = null
}

internal fun ArchiveActivity.compareRecordingSound(record: ArchiveRecording) {
    if (!ready || durationMs <= 0 || playingRecord != record || player == null) return
    startComparison(record)
}

internal fun ArchiveActivity.listenToWord(record: ArchiveRecording, transcript: LocalTranscript, index: Int, ordinal: Int) {
    val word = transcript.wordsAt(index).getOrNull(ordinal) ?: return
    val clip = WordExcerpt.forReview(word) ?: return
    startComparison(record, clip) { selectedTranscript?.first == record && selectedTranscript?.second === transcript }
}

private fun ArchiveActivity.startComparison(
    record: ArchiveRecording, word: WordExcerpt? = null, currentSource: () -> Boolean = { playingRecord == record }
) {
    val active = archive ?: return
    fun permitted() = active.isAuthorized() && currentSource() && callsPermitArchive()
    if (!resumed || busy || playbackSeeking || soundComparison != null || !permitted()) return
    val current = player
    if (current != null) {
        if (!ready) return
        try {
            stopFilteredPlayback()
            if (current.isPlaying) current.pause()
            playing = false
            if (!hasPlaybackFilter) positionMs = current.currentPosition.coerceIn(0, durationMs)
        } catch (_: Exception) {
            status = R.string.archive_playback_error
            return
        }
        cancelPlaybackRepeat()
        disablePlaybackSilence()
        focus?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        focus = null
    }
    val start = word?.startMs ?: if (positionMs == durationMs)
        (positionMs - SpeechExcerpt.DURATION_MS).coerceAtLeast(0) else positionMs
    val comparison = ArchiveSoundComparison(start, lifecycleScope, AndroidPreviewAudio(applicationContext, ::permitted),
        RnnoiseWeights(noBackupFilesDir), ::permitted)
    soundComparison = comparison
    comparison.prepare(word) { buffer, cancelled ->
        ArchiveExcerptDecoder.read(active, record, start, buffer, cancelled)
    }
}
