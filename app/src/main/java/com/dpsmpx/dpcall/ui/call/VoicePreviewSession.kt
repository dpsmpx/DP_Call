// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.call

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dpsmpx.dpcall.webrtc.CallSound
import com.dpsmpx.dpcall.webrtc.PREVIEW_SAMPLES
import com.dpsmpx.dpcall.webrtc.PreviewAction
import com.dpsmpx.dpcall.webrtc.PreviewAudio
import com.dpsmpx.dpcall.webrtc.RnnoiseWeights
import com.dpsmpx.dpcall.webrtc.RnnoisePreview
import kotlinx.coroutines.*

/** Owned by one comparison dialog on the main thread. The sample never enters saved state. */
internal class VoicePreviewSession(private val scope: CoroutineScope, private val audio: PreviewAudio,
                                    private val model: RnnoiseWeights? = null) {
    private var sample by mutableStateOf<ShortArray?>(null)
    val ready get() = sample != null
    var active by mutableStateOf<PreviewAction?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    var filterFailed by mutableStateOf(false)
        private set
    var previewMillis by mutableStateOf<Long?>(null)
        private set
    var processing by mutableStateOf(false)
        private set
    private var job: Job? = null

    /** Copy only valid samples. The decoder owns and wipes its staging buffer. */
    fun loadExcerpt(samples: ShortArray, count: Int) {
        check(job == null && scope.isActive)
        require(count in 1..PREVIEW_SAMPLES && count <= samples.size)
        clear()
        sample = samples.copyOf(count)
    }

    fun start(action: PreviewAction, sound: CallSound) {
        if (job != null || !scope.isActive) return
        if (action == PreviewAction.RECORD) clear()
        else if (!ready) return
        else if (action == PreviewAction.RNNOISE && model == null) return
        else if (action != PreviewAction.ORIGINAL && action != PreviewAction.RNNOISE && !action.hasEffect(sound)) return
        filterFailed = false
        failed = false
        active = action
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            job = coroutineContext.job
            val buffer = sample?.copyOf() ?: ShortArray(PREVIEW_SAMPLES)
            try {
                if (action == PreviewAction.RECORD) {
                    audio.record(buffer)
                    ensureActive()
                    check(buffer.any { it.toInt() != 0 })
                    sample = buffer
                } else {
                    if (action == PreviewAction.RNNOISE ||
                        (action == PreviewAction.MICROPHONE && sound.microphone.neural) ||
                        (action == PreviewAction.INCOMING && sound.incoming.neural)) {
                        processing = true
                        previewMillis = withContext(Dispatchers.IO) {
                            val start = System.nanoTime()
                            // JNI takes exactly four seconds. Keep any padding out of playback.
                            val input = if (buffer.size == PREVIEW_SAMPLES) buffer else buffer.copyOf(PREVIEW_SAMPLES)
                            try {
                                RnnoisePreview.apply(checkNotNull(model), input)
                                if (input !== buffer) input.copyInto(buffer, endIndex = buffer.size)
                            } finally {
                                if (input !== buffer) input.fill(0)
                            }
                            if (action != PreviewAction.RNNOISE) action.process(buffer, sound)
                            (System.nanoTime() - start) / 1_000_000L
                        }
                        processing = false
                    } else {
                        withContext(Dispatchers.Default) { action.process(buffer, sound) }
                    }
                    ensureActive()
                    audio.play(buffer)
                }
            } catch (e: CancellationException) {
                if (isActive) failed = true // Device timeout or audio focus lost.
                else throw e
            } catch (_: Exception) {
                if (isActive) {
                    if (processing) filterFailed = true else failed = true
                }
            } catch (_: UnsatisfiedLinkError) {
                if (isActive) filterFailed = true
            } finally {
                if (buffer !== sample) buffer.fill(0)
                processing = false
                active = null
                job = null
            }
        }
    }

    fun stop() { job?.cancel() }

    fun clear() {
        stop()
        sample?.fill(0)
        sample = null
        previewMillis = null
        filterFailed = false
        failed = false
    }
}
