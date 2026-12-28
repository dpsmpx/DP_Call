// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.call

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dpsmpx.dpcall.webrtc.CallSound
import com.dpsmpx.dpcall.webrtc.PREVIEW_SAMPLES
import com.dpsmpx.dpcall.webrtc.PreviewAction
import com.dpsmpx.dpcall.webrtc.PreviewAudio
import kotlinx.coroutines.*

/** Owned by one settings dialog on the main thread. The sample never enters saved state. */
internal class VoicePreviewSession(private val scope: CoroutineScope, private val audio: PreviewAudio) {
    private var sample by mutableStateOf<ShortArray?>(null)
    val ready get() = sample != null
    var active by mutableStateOf<PreviewAction?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun start(action: PreviewAction, sound: CallSound) {
        if (job != null || !scope.isActive) return
        if (action == PreviewAction.RECORD) clear()
        else if (!ready || (action != PreviewAction.ORIGINAL && !action.hasEffect(sound))) return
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
                    withContext(Dispatchers.Default) { action.process(buffer, sound) }
                    ensureActive()
                    audio.play(buffer)
                }
            } catch (e: CancellationException) {
                if (isActive) failed = true // Device timeout or audio focus lost.
                else throw e
            } catch (_: Exception) {
                if (isActive) failed = true
            } finally {
                if (buffer !== sample) buffer.fill(0)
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
        failed = false
    }
}
