// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A bounded mono playback sample, never a new archive entry. The caller owns
 * the output and must erase it even when a decoder or authorization check fails. */
class SpeechExcerpt(private val startMs: Int, private val output: ShortArray,
                    private val guard: () -> Unit) : AutoCloseable {
    companion object {
        const val RATE = 16_000
        const val DURATION_MS = 4_000
        const val SAMPLES = RATE * DURATION_MS / 1000
    }

    init { require(startMs >= 0 && output.size == SAMPLES) }

    private var converter: SpeechPcmResampler? = null
    private var rate = 0
    private var channels = 0
    private var next = 0L
    private var limit = 0L
    private var count = 0
    private var closed = false
    private val emit: (Short) -> Unit = { sample -> output[count++] = sample }
    val complete get() = rate != 0 && next == limit

    /** Skip decoder preroll. Do not silently jump over missing speech. */
    fun accept(pcm: ByteBuffer, sampleRate: Int, channelCount: Int, ptsUs: Long) {
        guard()
        check(!closed && !complete)
        require(sampleRate in 4000..192000 && channelCount in 1..8)
        val frameBytes = 2 * channelCount
        require(pcm.hasRemaining() && pcm.remaining() % frameBytes == 0)
        if (rate == 0) {
            rate = sampleRate
            channels = channelCount
            next = (startMs.toLong() * rate + 999) / 1000
            limit = next + rate * DURATION_MS / 1000
            converter = SpeechPcmResampler(rate, RATE)
        } else require(sampleRate == rate && channelCount == channels)
        val startUs = startMs * 1000L
        require(ptsUs in maxOf(0L, startUs - 2_000_000)..(startUs + DURATION_MS * 1000L))
        val first = (ptsUs * rate + 500_000) / 1_000_000
        val end = first + pcm.remaining() / frameBytes
        if (end <= next) return
        require(first <= next) { "Gap in audio excerpt" }
        pcm.position(pcm.position() + ((next - first) * frameBytes).toInt())
        pcm.order(ByteOrder.LITTLE_ENDIAN)
        val resampler = checkNotNull(converter)
        while (next < minOf(limit, end)) {
            if (next % 1024 == 0L) guard()
            var sum = 0
            repeat(channels) { sum += pcm.short.toInt() }
            resampler.accept(sum / channels, emit)
            next++
        }
    }

    /** PCM WAV can be read directly at the selected frame, even late in a call. */
    fun readWav(source: SeekableAudio): Int {
        val layout = PcmWav.layout(source, source.size, guard)
        val first = (startMs * layout.rate + 999) / 1000
        var offset = first * layout.align
        val end = minOf(layout.dataSize, offset + layout.rate * DURATION_MS / 1000 * layout.align)
        val scratch = ByteArray(16 * 1024)
        try {
            while (offset < end) {
                val n = minOf(scratch.size.toLong(), end - offset).toInt()
                PcmWav.exact(source, layout.dataAt + offset, scratch, n, guard)
                accept(ByteBuffer.wrap(scratch, 0, n), layout.rate.toInt(), layout.channels,
                    offset / layout.align * 1_000_000 / layout.rate)
                offset += n
            }
            return finish()
        } finally { scratch.fill(0) }
    }

    fun finish(): Int {
        guard()
        check(!closed)
        checkNotNull(converter).finish(emit)
        check(count > 0)
        guard()
        closed = true
        return count
    }

    override fun close() {
        converter?.clear()
        if (!closed) output.fill(0)
        closed = true
    }
}
