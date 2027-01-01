// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall

import com.dpsmpx.dpcall.call.CallUiState
import com.dpsmpx.dpcall.call.SoundReview
import com.dpsmpx.dpcall.webrtc.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CallSoundTest {
    @Test fun distinctProfilesRoundTripAndRespectLegacyPreference() {
        val channels = NoiseLevel.entries.flatMap { listOf(SoundChannel(it), SoundChannel(it, true)) }
        val codes = mutableSetOf<Int>()
        for (mic in channels) for (other in channels) {
            val sound = CallSound(mic, other)
            assertTrue(codes.add(sound.code))
            assertEquals(sound, CallSound.decode(sound.code, false))
        }
        assertEquals((0..63).toSet(), codes)
        assertEquals(CallSound.LIGHT, CallSound.decode(-1, true))
        assertEquals(CallSound.ORIGINAL, CallSound.decode(-1, false))
        assertEquals(CallSound.LIGHT, CallSound.decode(Int.MAX_VALUE, true))
    }

    @Test fun reviewRequiresFirstConnectedInternetCallWithThisProfile() {
        val trial = CallUiState(state = CallState.CONNECTED, connectedAt = 1L, sound = CallSound.STRONG)
        val review = SoundReview.afterCall(trial, 42, false) { it == CallSound.LIGHT }
        assertEquals(42, review!!.generation)
        assertEquals(CallSound.STRONG, review.sound)
        assertNull(SoundReview.afterCall(trial, 42, false) { it == CallSound.STRONG })
        assertNull(SoundReview.afterCall(trial, 42, true) { false })
        assertNull(SoundReview.afterCall(trial.copy(connectedAt = 0L), 42, false) { false })
        for (state in CallState.entries - CallState.CONNECTED) {
            assertNull(SoundReview.afterCall(trial.copy(state = state), 42, false) { false })
        }
    }

    private val samples = ByteBuffer.allocateDirect(480 * 4).order(ByteOrder.nativeOrder())

    private fun frame(processor: CallSoundProcessor, input: Float, frames: Int = 1): Float {
        repeat(frames) {
            for (i in 0 until 480) samples.putFloat(4 * i, input)
            processor.process(3, 160, samples)
        }
        return samples.getFloat(479 * 4)
    }

    @Test fun lightPreservesWebRtcMicAndIncomingGateWhileStrongAttenuatesPauses() {
        val mic = CallSoundProcessor(true)
        val other = CallSoundProcessor(false)
        assertEquals(30f, frame(mic, 30f, 160), 0f)
        assertEquals(3f, frame(other, 30f, 160), 0.02f)
        for (processor in listOf(mic, other)) {
            processor.configure(CallSound.STRONG.microphone)
            assertEquals(0.95f, frame(processor, 30f, 160), 0.02f)
            processor.configure(SoundChannel(NoiseLevel.OFF))
            assertEquals(30f, frame(processor, 30f), 0f)
        }
    }

    @Test fun levellingLimitsPeaksDoesNotBoostSilenceAndResetsBetweenCalls() {
        val processor = CallSoundProcessor(false)
        val voice = SoundChannel(NoiseLevel.OFF, true)
        processor.configure(voice)
        assertTrue(frame(processor, 1000f, 120) in 1500f..1601f)
        assertTrue(frame(processor, -32768f) in -32001f..0f)
        assertTrue(frame(processor, 30f) in 0f..30f)
        assertEquals(0f, frame(processor, 0f), 0f)
        processor.configure(voice)
        assertEquals(1030f, frame(processor, 1000f), 0.01f)
        processor.reset(48000)
        assertEquals(1030f, frame(processor, 1000f), 0.01f)
    }

    @Test fun truncatedFramesAreIgnored() {
        val processor = CallSoundProcessor(false)
        processor.configure(CallSound.STRONG.incoming)
        samples.putFloat(0, 1000f)
        samples.limit(8)
        processor.process(3, 160, samples)
        assertEquals(1000f, samples.getFloat(0), 0f)
    }
}
