// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.audio

import com.dpsmpx.dpcall.telephony.SimFrames
import com.dpsmpx.dpcall.webrtc.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class CallWaveTest {
    private val frame = ByteBuffer.allocateDirect(480 * 4).order(ByteOrder.nativeOrder())

    private suspend fun next(wave: CallWave, feed: () -> Unit): Int = coroutineScope {
        val result = CompletableDeferred<Int>()
        val observer = launch(start = CoroutineStart.UNDISPATCHED) { wave.stream { result.complete(it) } }
        try {
            assertTrue(wave.observing)
            feed()
            withTimeout(2000) { result.await() }
        } finally {
            observer.cancelAndJoin()
            assertFalse(wave.observing)
        }
    }

    @Test fun noHistoryBeforeOptInOrAfterCancellation() = runBlocking {
        val wave = CallWave()
        frame.putFloat(0, -32768f)
        wave.offer(frame, 480)
        assertFalse(wave.observing)
        assertEquals(1, next(wave) {
            frame.putFloat(0, 256f)
            wave.offer(frame, 480)
            frame.putFloat(0, 16384f)
            repeat(50) { wave.offer(frame, 480) }
        })
        assertEquals(64, next(wave) { wave.offer(frame, 480) })
        wave.close()
        assertEquals(WaveformStop.UNAVAILABLE, wave.stream { fail() })
    }

    @Test fun incomingAndOutgoingObserveOnlyTheirOwnFilteredPcm() = runBlocking {
        val waves = CallWaves()
        val mic = CallSoundProcessor(true)
        val peer = CallSoundProcessor(false)
        mic.configure(CallSound.ORIGINAL.microphone, wave = waves.microphone)
        peer.configure(CallSound.STRONG.incoming, wave = waves.incoming)
        for (size in listOf(160, 320, 480)) {
            mic.initialize(size * 100, 1)
            peer.initialize(size * 100, 1)
            frame.putFloat(0, -32768f)
            val peak = next(waves.microphone!!) {
                mic.process(size / 160, size, frame)
                assertFalse(waves.incoming!!.observing)
            }
            assertEquals(128, peak)
            assertEquals(-32768f, frame.getFloat(0), 0f)
            val filtered = next(waves.incoming!!) { peer.process(size / 160, size, frame) }
            assertEquals((kotlin.math.abs(frame.getFloat(0)) / 256f + .5f).toInt(), filtered)
        }
    }

    @Test fun invalidFramesDoNotPublishAndByteOrderIsPreserved() = runBlocking {
        val wave = CallWave()
        frame.putFloat(0, Float.NaN)
        val other = if (ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        assertEquals(16, next(wave) {
            wave.offer(frame, 480)
            frame.putFloat(0, 4096f)
            frame.position(1)
            wave.offer(frame, 480)
            frame.position(0)
            wave.offer(frame, Int.MAX_VALUE)
            frame.order(other)
            wave.offer(frame, 480)
        })
        assertEquals(other, frame.order())
        assertEquals(0, frame.position())
        assertEquals(4096f, frame.order(ByteOrder.nativeOrder()).getFloat(0), 0f)
    }

    @Test fun closeAndMuteDiscardPendingResults() = runBlocking {
        for (endCall in listOf(false, true)) {
            val wave = CallWave()
            val observer = async(start = CoroutineStart.UNDISPATCHED) { wave.stream { fail() } }
            wave.offer(frame, 160)
            if (endCall) wave.close() else wave.audible = false
            assertEquals(WaveformStop.UNAVAILABLE, observer.await())
            assertFalse(wave.observing)
        }
    }

    @Test fun simExposesOnlyChannelsActuallyProcessedAndClearsOnRelease() = runBlocking {
        val frames = SimFrames(CallSound(microphone = SoundChannel(NoiseLevel.OFF)), null)
        assertNull(frames.waves.microphone)
        val incoming = frames.waves.incoming!!
        frames.packet[0] = 1
        val samples = ByteBuffer.wrap(frames.packet).order(ByteOrder.LITTLE_ENDIAN)
        samples.putShort(1, 8192)
        assertEquals(32, next(incoming) { assertNull(frames.process()) })
        assertEquals(8192, samples.getShort(1).toInt())
        frames.clear()
        assertEquals(WaveformStop.UNAVAILABLE, incoming.stream { fail() })
    }

    @Test fun noCallbacksStopTheTimerInsteadOfDrawingInventedPeaks() = runBlocking {
        val wave = CallWave()
        assertEquals(WaveformStop.UNAVAILABLE, withTimeout(3000) { wave.stream { fail() } })
        assertFalse(wave.observing)
    }
}
