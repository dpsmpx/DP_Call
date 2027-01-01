// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import com.dpsmpx.dpcall.audio.WaveformStop
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class PlaybackWaveformTest {
    private class Fake(private val frames: Int) : WaveformSource {
        var buffer: ByteArray? = null
        var reads = 0
        var closes = 0
        override fun read(samples: ByteArray): Boolean {
            assertEquals(256, samples.size)
            buffer?.let { assertSame(it, samples) }
            buffer = samples
            samples.fill(128.toByte())
            samples[samples.lastIndex] = (128 - ++reads).toByte()
            return reads <= frames
        }
        override fun close() { closes++ }
        fun checkReleased() {
            assertEquals(1, closes)
            assertTrue(buffer!!.all { it == 0.toByte() })
        }
    }

    @Test fun unsignedSilenceAndBothExtremes() {
        assertEquals(0, unsignedPeak(ByteArray(256) { 128.toByte() }))
        assertEquals(127, unsignedPeak(byteArrayOf(-128, -1)))
        assertEquals(128, unsignedPeak(byteArrayOf(0, -1)))
        assertEquals(15, unsignedPeak(byteArrayOf(113, 130.toByte())))
    }

    @Test fun neverOpensGlobalOrInvalidSession() = runBlocking {
        for (session in listOf(0, -1)) {
            val result = streamWaveform(session, { throw AssertionError() }) { fail() }
            assertEquals(WaveformStop.UNAVAILABLE, result)
        }
    }

    @Test fun missingEffectOrPermissionIsOptional() = runBlocking {
        for (failure in listOf(SecurityException(), UnsatisfiedLinkError(), UnsupportedOperationException())) {
            val result = streamWaveform(11, { throw failure }) { fail() }
            assertEquals(WaveformStop.UNAVAILABLE, result)
        }
    }

    @Test fun reusesOneBufferAndStopsAtFirstError() = runBlocking {
        val source = Fake(2)
        val peaks = mutableListOf<Int>()
        val result = streamWaveform(17, { assertEquals(17, it); source }) { peaks.add(it) }
        assertEquals(WaveformStop.UNAVAILABLE, result)
        assertEquals(listOf(1, 2), peaks)
        assertEquals(3, source.reads)
        source.checkReleased()
    }

    @Test fun slowReadsTripButAnIsolatedSpikeDoesNot() = runBlocking {
        val source = Fake(6)
        var time = 0L
        var tick = 0
        val result = streamWaveform(3, { source }, {
            if (++tick % 2 == 0 && source.reads != 2) time += 9_000_000L
            time
        }) {}
        assertEquals(WaveformStop.SLOW, result)
        assertEquals(5, source.reads)
        source.checkReleased()
    }

    @Test fun cancellationDuringDisplayDoesNotQueueMoreReads() = runBlocking {
        val source = Fake(20)
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            streamWaveform(5, { source }) { awaitCancellation() }
        }
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertEquals(1, source.reads)
        source.checkReleased()
    }

    @Test fun cancellationDuringReadDiscardsPeak() = runBlocking {
        val source = Fake(1)
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            streamWaveform(5, { source }, { cancel(); 0L }) { fail() }
        }
        job.join()
        assertTrue(job.isCancelled)
        source.checkReleased()
    }
}
