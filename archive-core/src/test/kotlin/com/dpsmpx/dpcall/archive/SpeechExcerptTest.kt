// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class SpeechExcerptTest {
    private val output = ShortArray(SpeechExcerpt.SAMPLES)
    private fun pcm(frames: Int, value: (Int) -> Int) = ByteBuffer.allocate(frames * 2)
        .order(ByteOrder.LITTLE_ENDIAN).apply {
            repeat(frames) { putShort(value(it).toShort()) }
            flip()
        }

    @Test fun directWavSkipsEarlierAudioAndStopsExactlyAfterFourSeconds() {
        val bytes = WaveRangeExport.pcm16Header(16000, 1, 320000) +
            pcm(160000) { it / 16000 }.array()
        val source = object : SeekableAudio {
            override val size = bytes.size.toLong()
            var total = 0
            override fun readAt(position: Long, destination: ByteArray, offset: Int, length: Int): Int {
                assertTrue(position < 44 || position in 160044L until 288044L)
                val n = minOf(length, 319)
                bytes.copyInto(destination, offset, position.toInt(), position.toInt() + n)
                total += n
                return n
            }
            override fun close() {}
        }
        SpeechExcerpt(5000, output) {}.use {
            assertEquals(64000, it.readWav(source))
            assertTrue(it.complete)
        }
        assertEquals(128044, source.total)
        assertArrayEquals(ShortArray(64000) { (5 + it / 16000).toShort() }, output)
    }

    @Test fun stereoDecoderPrerollTrimmedAndEndOfRecordingIsNotPadded() {
        SpeechExcerpt(1000, output) {}.use {
            it.accept(pcm(6400) { 3000 }, 16000, 2, 800000)
            it.accept(pcm(6400) { i -> if (i < 3200) 3000 else if (i % 2 == 0) 100 else -40 },
                16000, 2, 900000)
            it.accept(pcm(3200) { 50 }, 16000, 2, 1100000)
            assertFalse(it.complete)
            assertEquals(3200, it.finish())
        }
        assertEquals(30, output[0].toInt())
        assertEquals(30, output[1599].toInt())
        assertEquals(50, output[1600].toInt())
        assertEquals(50, output[3199].toInt())
        assertEquals(0, output[3200].toInt())
    }

    @Test fun sampleRateConversionIsIndependentOfDecoderPacketBoundaries() {
        for (rate in listOf(8000, 44100, 48000)) {
            fun render(chunk: Int): ShortArray {
                val samples = ShortArray(64000)
                val data = pcm(rate * 4 + 128) { (it % 256) * 4 }
                SpeechExcerpt(0, samples) {}.use { clip ->
                    var offset = 0
                    while (!clip.complete) {
                        val count = minOf(chunk, data.capacity() / 2 - offset)
                        clip.accept(ByteBuffer.wrap(data.array(), offset * 2, count * 2), rate, 1,
                            offset * 1_000_000L / rate)
                        offset += count
                    }
                    assertTrue(clip.finish() in 63999..64000)
                }
                return samples
            }
            assertArrayEquals(render(1024), render(337))
        }
    }

    @Test fun rejectsMissingAudioChangesInFormatAndLargePreroll() {
        for ((rate, channels, pts) in listOf(Triple(16000, 1, 1020000L),
            Triple(8000, 1, 1010000L), Triple(16000, 2, 1010000L))) {
            assertThrows(IllegalArgumentException::class.java) {
                SpeechExcerpt(1000, output) {}.use {
                    it.accept(pcm(160) { 32 }, 16000, 1, 1000000)
                    it.accept(pcm(160) { 50 }, rate, channels, pts)
                }
            }
            assertTrue(output.all { it.toInt() == 0 })
        }
        assertThrows(IllegalArgumentException::class.java) {
            SpeechExcerpt(30000, output) {}.use { it.accept(pcm(10) { 1 }, 16000, 1, 0) }
        }
        assertThrows(IllegalStateException::class.java) {
            SpeechExcerpt(1000, output) {}.use { it.finish() }
        }
    }

    @Test fun cancellationDuringConversionErasesPartialOutput() {
        var checks = 0
        assertThrows(CancellationException::class.java) {
            SpeechExcerpt(0, output) { if (++checks > 5) throw CancellationException() }.use {
                it.accept(pcm(64000) { 50 }, 16000, 1, 0)
            }
        }
        assertTrue(output.all { it.toInt() == 0 })
    }
}
