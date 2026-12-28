// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall

import com.dpsmpx.dpcall.ui.call.VoicePreviewSession
import com.dpsmpx.dpcall.webrtc.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class VoicePreviewTest {
    private class FakeAudio : PreviewAudio {
        var input: ShortArray? = null
        var output: ShortArray? = null
        val heard = mutableListOf<Short>()
        var fail = false
        var silent = false
        var suspendRecording = false
        var suspendPlayback = false
        override suspend fun record(samples: ShortArray) {
            input = samples
            if (!silent) samples.fill(30)
            if (suspendRecording) awaitCancellation()
            if (fail) throw SecurityException()
        }
        override suspend fun play(samples: ShortArray) {
            output = samples
            heard.add(samples.last())
            if (suspendPlayback) awaitCancellation()
        }
    }

    private suspend fun waitUntil(done: () -> Boolean) = withTimeout(3000) {
        while (!done()) delay(1)
    }

    @Test fun oneSampleDifferentFiltersAndUnchangedOriginal() = runBlocking {
        val audio = FakeAudio()
        val session = VoicePreviewSession(this, audio)
        suspend fun tryMode(action: PreviewAction, sound: CallSound) {
            session.start(action, sound)
            waitUntil { session.active == null }
            assertFalse(session.failed)
        }
        tryMode(PreviewAction.RECORD, CallSound.LIGHT)
        assertEquals(64000, audio.input!!.size)
        tryMode(PreviewAction.ORIGINAL, CallSound.LIGHT)
        tryMode(PreviewAction.INCOMING, CallSound.LIGHT)
        tryMode(PreviewAction.MICROPHONE, CallSound.LIGHT) // no external capture DSP
        tryMode(PreviewAction.MICROPHONE, CallSound.STRONG)
        tryMode(PreviewAction.INCOMING, CallSound.LIGHT)
        tryMode(PreviewAction.ORIGINAL, CallSound.STRONG)
        assertEquals(listOf(30, 3, 1, 3, 30), audio.heard.map { it.toInt() })
        assertTrue(audio.output!!.all { it.toInt() == 0 })
        assertTrue(audio.input!!.all { it.toInt() == 30 })
        session.clear()
        assertTrue(audio.input!!.all { it.toInt() == 0 })
        assertFalse(session.ready)
    }

    @Test fun independentDirectionsAndVoiceLevelling() = runBlocking {
        val custom = CallSound(SoundChannel(NoiseLevel.OFF, true), SoundChannel(NoiseLevel.OFF))
        assertTrue(PreviewAction.MICROPHONE.hasEffect(custom))
        assertFalse(PreviewAction.INCOMING.hasEffect(custom))
        assertFalse(PreviewAction.MICROPHONE.hasEffect(CallSound.LIGHT))
        assertFalse(PreviewAction.INCOMING.hasEffect(CallSound.ORIGINAL))
        val samples = ShortArray(PREVIEW_SAMPLES) { 1000 }
        PreviewAction.MICROPHONE.process(samples, custom)
        assertEquals(1030, samples[159].toInt())
        assertEquals(1600, samples.last().toInt())
    }

    @Test fun cancelledCaptureDoesNotPublishPartialAudioOrStartAnotherCapture() = runBlocking {
        val audio = FakeAudio().apply { suspendRecording = true }
        val session = VoicePreviewSession(this, audio)
        session.start(PreviewAction.RECORD, CallSound.LIGHT)
        waitUntil { audio.input != null }
        val input = audio.input
        session.start(PreviewAction.RECORD, CallSound.LIGHT)
        session.clear()
        waitUntil { session.active == null }
        assertSame(input, audio.input)
        assertTrue(input!!.all { it.toInt() == 0 })
        assertFalse(session.ready)
        assertFalse(session.failed)
    }

    @Test fun interruptedPlaybackErasesBothCopies() = runBlocking {
        val audio = FakeAudio().apply { suspendPlayback = true }
        val session = VoicePreviewSession(this, audio)
        session.start(PreviewAction.RECORD, CallSound.STRONG)
        waitUntil { session.ready }
        session.start(PreviewAction.INCOMING, CallSound.STRONG)
        waitUntil { audio.output != null }
        session.clear()
        waitUntil { session.active == null }
        assertTrue(audio.input!!.all { it.toInt() == 0 })
        assertTrue(audio.output!!.all { it.toInt() == 0 })
        assertFalse(session.ready)
    }

    @Test fun stoppingPlaybackKeepsOriginalUntilReplacement() = runBlocking {
        val audio = FakeAudio().apply { suspendPlayback = true }
        val session = VoicePreviewSession(this, audio)
        session.start(PreviewAction.RECORD, CallSound.LIGHT)
        waitUntil { session.ready }
        val original = audio.input!!
        session.start(PreviewAction.ORIGINAL, CallSound.LIGHT)
        waitUntil { audio.output != null }
        session.stop()
        waitUntil { session.active == null }
        assertTrue(session.ready)
        assertTrue(audio.output!!.all { it.toInt() == 0 })
        assertTrue(original.all { it.toInt() == 30 })
        session.start(PreviewAction.RECORD, CallSound.LIGHT)
        waitUntil { session.ready }
        assertTrue(original.all { it.toInt() == 0 })
        assertNotSame(original, audio.input)
        session.clear()
    }

    @Test fun invalidRecordingsAreWipedAndRetryIsPossible() = runBlocking {
        val audio = FakeAudio()
        val session = VoicePreviewSession(this, audio)
        for (fail in listOf(true, false)) {
            audio.fail = fail
            audio.silent = !fail
            session.start(PreviewAction.RECORD, CallSound.LIGHT)
            waitUntil { session.active == null }
            assertTrue(session.failed)
            assertFalse(session.ready)
            assertTrue(audio.input!!.all { it.toInt() == 0 })
        }
        audio.silent = false
        session.start(PreviewAction.RECORD, CallSound.LIGHT)
        waitUntil { session.ready }
        assertFalse(session.failed)
        session.clear()
    }
}
