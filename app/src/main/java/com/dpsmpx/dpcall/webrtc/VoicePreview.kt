// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.webrtc

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val PREVIEW_RATE = 16_000
internal const val PREVIEW_SAMPLES = PREVIEW_RATE * 4

internal interface PreviewAudio {
    suspend fun record(samples: ShortArray)
    suspend fun play(samples: ShortArray)
}

internal enum class PreviewAction {
    RECORD, ORIGINAL, MICROPHONE, INCOMING, RNNOISE;

    // WebRTC NS is part of the live capture path, not the standalone DSP.
    fun hasEffect(sound: CallSound): Boolean = when (this) {
        MICROPHONE -> sound.microphone.neural || sound.microphone.levelVoice || sound.microphone.noise == NoiseLevel.STRONG
        INCOMING -> sound.incoming.levelVoice || sound.incoming.noise != NoiseLevel.OFF
        else -> false
    }

    /** Process a disposable copy using a fresh envelope and the same 10 ms frames as a call. */
    suspend fun process(samples: ShortArray, sound: CallSound) {
        if (!hasEffect(sound)) return
        val capture = this == MICROPHONE
        val processor = CallSoundProcessor(capture)
        val channel = if (capture) sound.microphone else sound.incoming
        // The session has already applied RNNoise to the disposable copy.
        processor.configure(if (channel.neural) channel.copy(noise = NoiseLevel.OFF) else channel)
        processor.initialize(PREVIEW_RATE, 1)
        val frameSize = PREVIEW_RATE / 100
        val frame = ByteBuffer.allocate(frameSize * 4).order(ByteOrder.nativeOrder())
        try {
            for (offset in samples.indices step frameSize) {
                currentCoroutineContext().ensureActive()
                val count = minOf(frameSize, samples.size - offset)
                for (i in 0 until count) frame.putFloat(i * 4, samples[offset + i].toFloat())
                processor.process(1, count, frame)
                for (i in 0 until count) {
                    samples[offset + i] = frame.getFloat(i * 4).roundToInt().coerceIn(-32768, 32767).toShort()
                }
            }
        } finally {
            frame.array().fill(0)
        }
    }
}
