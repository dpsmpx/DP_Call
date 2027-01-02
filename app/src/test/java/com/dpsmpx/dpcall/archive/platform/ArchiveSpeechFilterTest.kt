// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import com.dpsmpx.dpcall.webrtc.*
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class ArchiveSpeechFilterTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun recognitionRetainsGainWindowsAndNeverSilentlyBypassesMissingModel() {
        val store = RnnoiseWeights(temp.root)
        val counts = mutableListOf<Int>()
        ArchiveSpeechFilter.open(SoundChannel(NoiseLevel.LIGHT), store, false, {}) { _, n ->
            counts.add(n)
        }.use { filter ->
            repeat(17) { filter.accept(ShortArray(400), 400) }
            filter.finish()
        }
        assertEquals(listOf(3200, 3200, 400), counts)
        assertThrows(ArchiveFilterFailure::class.java) {
            ArchiveSpeechFilter.open(SoundChannel(NoiseLevel.RNNOISE), store, false, {}) { _, _ ->
                fail("No unfiltered samples allowed")
            }.close()
        }
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }

    private fun render(mode: SoundChannel, data: ShortArray, step: Int): ShortArray {
        var offset = 0
        var borrowed: ShortArray? = null
        val out = ShortArray(data.size)
        ArchiveSpeechFilter(mode, null, {}, { samples, count ->
            if (borrowed != null) assertSame(borrowed, samples)
            borrowed = samples
            assertTrue(count in 1..1600)
            samples.copyInto(out, offset, 0, count)
            offset += count
        }).use { processor ->
            for (i in data.indices step step) {
                val n = minOf(data.size - i, step)
                processor.accept(data.copyOfRange(i, i + n), n)
            }
            processor.finish()
        }
        assertEquals(data.size, offset)
        assertTrue(borrowed!!.all { it.toInt() == 0 })
        return out
    }

    @Test fun exactDurationWholeRecordingAndIncompleteFrames() {
        for (len in listOf(1, 159, 160, 161, 1599, 1600, 1601, 192043)) {
            val data = ShortArray(len) { (it * 127).toShort() }
            assertArrayEquals(data, render(SoundChannel(NoiseLevel.OFF), data, 317))
        }
    }

    @Test fun continuousGateAndVoiceAcrossDecoderBoundaries() {
        val data = ShortArray(97019) { if (it < 64000) 10 else 1300 }
        val mode = SoundChannel(NoiseLevel.STRONG, true)
        val a = render(mode, data, 3200)
        val b = render(mode, data, 79)
        assertArrayEquals(a, b)
        assertTrue(a[63999] < 10)
        assertTrue(a.last() > 1300)
        assertEquals(1300, data.last().toInt())
    }

    @Test fun cancellationDuringFinalFlushWipesBorrowedAudio() {
        var cancelled = false
        var borrowed: ShortArray? = null
        val filter = ArchiveSpeechFilter(SoundChannel(), null,
            { if (cancelled) throw CancellationException() }, { pcm, _ -> borrowed = pcm })
        assertThrows(CancellationException::class.java) {
            filter.use {
                it.accept(ShortArray(1601) { 800 }, 1601)
                cancelled = true
                it.finish()
            }
        }
        assertTrue(borrowed!!.all { it.toInt() == 0 })
        assertThrows(IllegalStateException::class.java) { filter.accept(ShortArray(1), 1) }
    }

    @Test fun manualRecognitionHasNoRealtimeDeadlineButRetainsFormatChecks() {
        val budget = FrameBudget(realtime = false)
        repeat(30) { budget.complete(50_000_000L) }
        assertNull(budget.failure)
        budget.reject(NeuralStatus.FORMAT)
        assertEquals(NeuralStatus.FORMAT, budget.failure)
    }

    @Test fun seekSkipsWholePacketsAndTrimsStereoPreroll() {
        val pcm = ByteBuffer.allocate(4096)
        AndroidPcmDecoder.skipPreroll(pcm, 44100, 2, 3599900000L, 3600001)
        assertFalse(pcm.hasRemaining())
        pcm.clear()
        pcm.position(12)
        AndroidPcmDecoder.skipPreroll(pcm, 44100, 2, 3600000000L, 3600001)
        assertEquals(12 + 45 * 4, pcm.position())
        for (bad in listOf(0L, 3600010000L)) {
            assertThrows(IllegalArgumentException::class.java) {
                AndroidPcmDecoder.skipPreroll(pcm, 44100, 2, bad, 3600001)
            }
        }
    }

    @Test fun partialWritesStayOrderedAndDrainWaitsForPlayedFrames() {
        val received = mutableListOf<Short>()
        var heard = 0L
        val pump = PlaybackPump({}, { buffer, offset, count ->
            if (received.size - heard >= 4) 0 else {
                val n = minOf(3, count)
                repeat(n) { received.add(buffer[offset + it]) }
                n
            }
        }, { heard }, { 0 }, { heard++ })
        val data = ShortArray(23) { it.toShort() }
        pump.accept(data, data.size)
        assertTrue(heard < data.size)
        pump.drain()
        assertEquals(data.size.toLong(), heard)
        assertEquals(data.toList(), received)
    }

    @Test fun shortRemainderStartsLegacyTracksButDoesNotWaitForPadding() {
        var heard = 0L
        val received = mutableListOf<Short>()
        val sink = PlaybackPump({}, { buffer, offset, n ->
            repeat(n) { received.add(buffer[offset + it]) }
            n
        }, { heard }, { 0 }, { assertEquals(4800, received.size); heard++ })
        sink.accept(shortArrayOf(13, 14), 2)
        sink.drain(4800)
        assertEquals(2L, heard)
        assertEquals(listOf<Short>(13, 14), received.take(2))
        assertTrue(received.drop(2).all { it.toInt() == 0 })
    }

    @Test fun stalledOutputAndLockDuringDrainStopImmediately() {
        var now = 0L
        val stalled = PlaybackPump({}, { _,_,_ -> 0 }, { 0 }, { now }, { now += 1000 })
        assertThrows(IllegalStateException::class.java) { stalled.accept(shortArrayOf(1), 1) }
        assertEquals(5000, now)
        var locked = false
        val sink = PlaybackPump({ if (locked) throw SecurityException() }, { _,_,n -> n }, { 0 },
            { 0 }, { locked = true })
        sink.accept(shortArrayOf(1), 1)
        assertThrows(SecurityException::class.java) { sink.drain() }
        val failed = PlaybackPump({}, { _,_,_ -> -2 }, { 0 }, { 0 })
        assertThrows(IllegalStateException::class.java) { failed.accept(shortArrayOf(1), 1) }
    }
}
