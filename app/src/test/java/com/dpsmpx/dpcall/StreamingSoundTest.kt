// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall

import com.dpsmpx.dpcall.call.CallUiState
import com.dpsmpx.dpcall.call.LiveSoundController
import com.dpsmpx.dpcall.call.SoundReview
import com.dpsmpx.dpcall.webrtc.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class StreamingSoundTest {
    @Test fun allLegacyKeysKeepTheirMeaning() {
        val old = listOf(NoiseLevel.OFF, NoiseLevel.LIGHT, NoiseLevel.STRONG)
        fun channel(i: Int) = SoundChannel(old[i % 3], i >= 3)
        for (i in 0..35) {
            val sound = CallSound.decode(i, false)
            assertFalse(sound.neural)
            assertEquals(CallSound(channel(i / 6), channel(i % 6)), sound)
            assertEquals(i, sound.code)
        }
        assertEquals(CallSound.AUTOMATIC, CallSound.decode(64, false))
        assertEquals(64, CallSound.AUTOMATIC.code)
        for (i in 36..63) assertTrue(CallSound.decode(i, false).neural)
        assertEquals(CallSound.LIGHT, CallSound.decode(65, true))
        assertEquals(CallSound.ORIGINAL, CallSound.decode(65, false))
    }

    @Test fun microphoneNeverStacksNeuralAndWebRtcSuppression() {
        for (i in 0..64) {
            val sound = CallSound.decode(i, true)
            assertEquals(sound.microphone.noise in setOf(NoiseLevel.STRONG, NoiseLevel.LIGHT), sound.webRtcNs)
            if (sound.microphone.neural) assertFalse(sound.webRtcNs)
        }
        assertTrue(CallSound.BALANCED.microphone.neural)
        assertFalse(CallSound.BALANCED.incoming.neural)
        assertTrue(CallSound.MAXIMUM.incoming.neural)
        assertTrue(CallSound(incoming = CallSound.MAXIMUM.incoming).webRtcNs)
    }

    @Test fun firstReviewIsNotConsumedByLoadOrFallback() {
        for (status in NeuralStatus.entries) {
            val state = CallUiState(state = CallState.CONNECTED, connectedAt = 10L,
                sound = CallSound.MAXIMUM, neuralStatus = status)
            assertEquals(status == NeuralStatus.ACTIVE, SoundReview.afterCall(state, 1, false) { false } != null)
        }
    }

    @Test fun budgetRecoversFromJitterAndStopsOnSustainedOrSevereDelay() {
        val budget = FrameBudget()
        repeat(30) {
            budget.complete(9_000_000L)
            budget.complete(1_000_000L)
        }
        assertNull(budget.failure)
        repeat(3) { budget.complete(8_000_000L) }
        assertEquals(NeuralStatus.OVERLOAD, budget.failure)
        val stalled = FrameBudget()
        stalled.complete(40_000_000L)
        assertNull(stalled.failure)
        repeat(2) { stalled.complete(40_000_000L) }
        assertEquals(NeuralStatus.OVERLOAD, stalled.failure)
    }

    @Test fun missingModelAndHotDeviceNeverReplaceAudio() = runBlocking {
        val controller = LiveSoundController()
        val statuses = mutableListOf<NeuralStatus>()
        var attempts = 0
        for (hot in listOf(true, false)) {
            controller.start(this, CallSound.BALANCED, { CallUiState() }, { hot },
                { attempts++; error("missing") }, { _, _ -> error("no switch") }, { statuses.add(it) })
            yield()
        }
        assertEquals(1, attempts)
        assertEquals(listOf(NeuralStatus.HOT, NeuralStatus.LOADING, NeuralStatus.MODEL), statuses)
    }

    @Test fun changingProfileDuringPreparationCancelsOldWork() = runBlocking {
        val controller = LiveSoundController()
        val statuses = mutableListOf<NeuralStatus>()
        controller.start(this, CallSound.MAXIMUM, { CallUiState() }, { false },
            { awaitCancellation() }, { _, _ -> error("stale request") }, { statuses.add(it) })
        yield()
        controller.stop()
        yield()
        assertEquals(listOf(NeuralStatus.LOADING), statuses)
    }

    @Test fun batterySaverSkipsAutomaticModelLoadOnly() = runBlocking {
        val states = mutableListOf<NeuralStatus>()
        var attempts = 0
        for (sound in listOf(CallSound.AUTOMATIC, CallSound.BALANCED)) {
            LiveSoundController().start(this, sound, { CallUiState() }, { false },
                { attempts++; error("missing") }, { _, _ -> error("no switch") },
                { states.add(it) }, savingPower = { true })
            yield()
        }
        assertEquals(1, attempts)
        assertEquals(listOf(NeuralStatus.POWER_SAVE, NeuralStatus.LOADING, NeuralStatus.MODEL), states)
    }

    @Test fun automaticFallbackKeepsItsOwnFirstTrialPending() {
        val state = CallUiState(state = CallState.CONNECTED, connectedAt = 10L,
            sound = CallSound.AUTOMATIC, neuralStatus = NeuralStatus.POWER_SAVE)
        assertNull(SoundReview.afterCall(state, 1, false) { false })
        val review = SoundReview.afterCall(state.copy(neuralStatus = NeuralStatus.ACTIVE), 1, false) {
            it == CallSound.BALANCED
        }
        assertEquals(CallSound.AUTOMATIC, review?.sound)
    }
}
