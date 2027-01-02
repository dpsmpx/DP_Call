// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.SpeechExcerpt
import com.dpsmpx.dpcall.archive.ArchiveRecording
import com.dpsmpx.dpcall.archive.platform.ArchiveExcerptDecoder
import com.dpsmpx.dpcall.ui.call.VoicePreviewSession
import com.dpsmpx.dpcall.webrtc.*
import kotlinx.coroutines.*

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

    fun prepare(read: (ShortArray, () -> Boolean) -> Int) {
        check(load == null && !closed)
        load = scope.launch {
            val buffer = ShortArray(PREVIEW_SAMPLES)
            try {
                val count = withContext(Dispatchers.IO) {
                    val job = coroutineContext.job
                    read(buffer) { !job.isActive || !permitted() }
                }
                ensureActive()
                if (!closed && permitted()) session.loadExcerpt(buffer, count)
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
    val active = archive ?: return
    val current = player ?: return
    fun permitted() = active.isAuthorized() && callsPermitArchive()
    if (!resumed || busy || !ready || playbackSeeking || durationMs <= 0 || playingRecord != record ||
        soundComparison != null || !permitted()) return
    val at = try {
        stopFilteredPlayback()
        if (current.isPlaying) current.pause()
        playing = false
        if (hasPlaybackFilter) positionMs else current.currentPosition.coerceIn(0, durationMs)
    } catch (_: Exception) {
        status = R.string.archive_playback_error
        return
    }
    cancelPlaybackRepeat()
    disablePlaybackSilence()
    focus?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
    focus = null
    positionMs = at
    val start = if (at == durationMs) (at - SpeechExcerpt.DURATION_MS).coerceAtLeast(0) else at
    val comparison = ArchiveSoundComparison(start, lifecycleScope, AndroidPreviewAudio(applicationContext, ::permitted),
        RnnoiseWeights(noBackupFilesDir), ::permitted)
    soundComparison = comparison
    comparison.prepare { buffer, cancelled ->
        ArchiveExcerptDecoder.read(active, record, start, buffer, cancelled)
    }
}
