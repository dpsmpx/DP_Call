// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import com.dpsmpx.dpcall.webrtc.*
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

internal class ArchiveFilterFailure : IOException()

/** One continuous mono 16 kHz history per playback or manual transcription.
 * The sink borrows the output until it returns, including during the final flush. */
internal class ArchiveSpeechFilter(
    channel: SoundChannel, private val neural: NeuralSession?,
    private val guard: () -> Unit, private val consume: (ShortArray, Int) -> Unit,
    outputSamples: Int = 1600
) : AutoCloseable {
    private val processor = CallSoundProcessor(false).apply {
        configure(channel, neural?.incoming)
        initialize(RATE, 1)
    }
    private val frame = ByteBuffer.allocateDirect(FRAME * 4).order(ByteOrder.nativeOrder())
    private val output = ShortArray(outputSamples.also { require(it in 1..3200) })
    private var filled = 0
    private var buffered = 0
    private var pending = 0
    private var skip = if (channel.neural) RN_DELAY else 0
    private var closed = false

    fun accept(pcm: ShortArray, count: Int) {
        check(!closed)
        require(count in 0..pcm.size)
        guard()
        for (i in 0 until count) {
            frame.putFloat(filled++ * 4, pcm[i].toFloat())
            pending++
            if (filled == FRAME) process()
        }
    }

    private fun process() {
        guard()
        while (filled < FRAME) frame.putFloat(filled++ * 4, 0f)
        try {
            processor.process(1, FRAME, frame)
        } catch (_: LinkageError) {
            throw ArchiveFilterFailure()
        }
        if (neural?.incoming?.budget?.failure != null) throw ArchiveFilterFailure()
        val offset = minOf(FRAME, skip)
        skip -= offset
        val count = minOf(pending, FRAME - offset)
        for (i in 0 until count) {
            output[buffered++] = frame.getFloat((offset + i) * 4).roundToInt().coerceIn(-32768, 32767).toShort()
            if (buffered == output.size) flush()
        }
        pending -= count
        filled = 0
    }

    private fun flush() {
        guard()
        if (buffered > 0) consume(output, buffered)
        buffered = 0
    }

    fun finish() {
        check(!closed)
        while (pending > 0) process()
        flush()
        close()
    }

    override fun close() {
        if (closed) return
        closed = true
        neural?.retire()
        output.fill(0)
        for (i in 0 until FRAME) frame.putFloat(i * 4, 0f)
    }

    companion object {
        const val RATE = 16_000
        private const val FRAME = RATE / 100
        // At 16 kHz the pinned streaming model delays audio by 20 ms plus
        // 60 samples at 48 kHz from its two FIRs. Drain that tail at EOF.
        private const val RN_DELAY = 2 * FRAME + 20

        fun open(channel: SoundChannel, weights: RnnoiseWeights, realtime: Boolean, guard: () -> Unit,
                 consume: (ShortArray, Int) -> Unit): ArchiveSpeechFilter {
            guard()
            val session = if (!channel.neural) null else try {
                check(RnnoisePreview.supported)
                NeuralSession.open(weights, CallSound(incoming = channel), realtime)
            } catch (_: Exception) {
                throw ArchiveFilterFailure()
            } catch (_: LinkageError) {
                throw ArchiveFilterFailure()
            }
            // Preserve the decoder's original 200 ms adaptive gain windows for Vosk.
            return ArchiveSpeechFilter(channel, session, guard, consume, if (realtime) 1600 else 3200)
        }
    }
}
