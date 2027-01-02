// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import com.dpsmpx.dpcall.archive.TranscriptSegment
import java.nio.ByteBuffer

/** One bounded, half-open range on the source timeline. Trim before resampling
 * so neither filter history nor neighboring speech enters the selected phrase. */
internal class PhraseWindow(val startMs: Long, private val endMs: Long) {
    companion object {
        const val MAX_SECONDS = 120
        fun supported(segment: TranscriptSegment): Boolean = valid(segment.startMs, segment.endMs)
        private fun valid(start: Long, end: Long) = start >= 0 && end > start && end <= Int.MAX_VALUE &&
            end - start in 1..MAX_SECONDS * 1000L
    }

    init { require(valid(startMs, endMs)) }
    private var rate = 0
    private var channels = 0
    private var previousEnd = -1L
    private var next = 0L
    private var end = 0L
    val complete get() = rate > 0 && next == end

    fun trim(pcm: ByteBuffer, sampleRate: Int, channelCount: Int, ptsUs: Long) {
        check(!complete)
        require(sampleRate in 4000..192000 && channelCount in 1..8)
        val stride = channelCount * 2
        require(pcm.hasRemaining() && pcm.remaining() % stride == 0)
        require(ptsUs in maxOf(0L, startMs * 1000 - 2_000_000)..endMs * 1000)
        if (rate == 0) {
            rate = sampleRate
            channels = channelCount
            next = (startMs * rate + 999) / 1000
            end = (endMs * rate + 999) / 1000
        }
        require(rate == sampleRate && channels == channelCount)
        val first = (ptsUs * rate + 500_000) / 1_000_000
        val after = first + pcm.remaining() / stride
        require(first <= next && after > previousEnd) { "Discontinuous selected speech" }
        previousEnd = after
        if (after <= next) {
            pcm.position(pcm.limit())
            return
        }
        pcm.position(pcm.position() + ((next - first) * stride).toInt())
        val limit = minOf(end, after)
        pcm.limit(pcm.position() + ((limit - next) * stride).toInt())
        next = limit
    }
}
