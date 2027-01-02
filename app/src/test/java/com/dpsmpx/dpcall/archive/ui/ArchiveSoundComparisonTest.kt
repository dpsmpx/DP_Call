// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.platform.ArchiveExcerptDecoder
import com.dpsmpx.dpcall.ui.call.VoicePreviewSession
import com.dpsmpx.dpcall.webrtc.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.KeyGenerator
import kotlin.random.Random
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveSoundComparisonTest {
    @get:Rule val folder = TemporaryFolder()

    private class Output : PreviewAudio {
        val heard = mutableListOf<ShortArray>()
        var playing: ShortArray? = null
        var hold = false
        override suspend fun record(samples: ShortArray) = error("No microphone in archive")
        override suspend fun play(samples: ShortArray) {
            playing = samples
            heard.add(samples.copyOf())
            if (hold) awaitCancellation()
        }
    }

    private suspend fun until(done: () -> Boolean) = withTimeout(10000) {
        while (!done()) delay(1)
    }

    @Test fun encryptedWavComparisonLeavesOriginalAndArchiveUntouched() = runBlocking<Unit> {
        val archive = AuthorizedArchive(
            EncryptedArchiveStore(folder.root.toPath(), KeyGenerator.getInstance("AES").generateKey()) { 1L },
            ArchiveSessionPolicy({ 0L }).apply { authenticated() })
        val bytes = ByteBuffer.allocate(44 + 64000).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(64036); put("WAVEfmt ".toByteArray()); putInt(16)
            putShort(1); putShort(1); putInt(16000); putInt(32000); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(64000)
            repeat(32000) { putShort(if (it < 16000) 500 else 30) }
        }.array()
        val record = (archive.import(AudioSource("private.wav") { bytes.inputStream() }) as ImportResult.Added).recording
        fun files() = folder.root.walkTopDown().filter { it.isFile }.associate { it.path to it.readBytes().toList() }
        val before = files()
        val audio = Output()
        val comparison = ArchiveSoundComparison(1000, this, audio, null, archive::isAuthorized)
        lateinit var staging: ShortArray
        comparison.prepare { buffer, cancelled ->
            staging = buffer
            ArchiveExcerptDecoder.read(archive, record, comparison.startMs, buffer, cancelled)
        }
        until { !comparison.loading }
        assertTrue(comparison.session.ready)
        assertTrue(staging.all { it.toInt() == 0 })
        assertTrue(audio.heard.isEmpty())
        comparison.play(NoiseLevel.RNNOISE)
        assertTrue(audio.heard.isEmpty())
        for (mode in listOf(NoiseLevel.OFF, NoiseLevel.LIGHT, NoiseLevel.STRONG, NoiseLevel.OFF)) {
            comparison.play(mode, levelVoice = true)
            until { comparison.session.active == null }
        }
        assertEquals(4, audio.heard.size)
        assertArrayEquals(ShortArray(16000) { 30 }, audio.heard.first())
        assertArrayEquals(audio.heard.first(), audio.heard.last())
        assertTrue(audio.heard[1].last() < 30)
        assertTrue(audio.heard[2].last() < audio.heard[1].last())
        assertTrue(audio.playing!!.all { it.toInt() == 0 })
        assertEquals(before, files())
        assertThrows(IllegalArgumentException::class.java) {
            ArchiveExcerptDecoder.read(archive, record.copy(displayName = "other.wav"), 0, staging) { false }
        }
        archive.revoke()
        comparison.play(NoiseLevel.OFF)
        assertEquals(4, audio.heard.size)
        comparison.close()
        assertFalse(comparison.session.ready)
        assertThrows(SecurityException::class.java) {
            ArchiveExcerptDecoder.read(archive, record, 0, staging) { false }
        }
    }

    @Test fun reviewWindowCoversTheEntireWordOrLeavesOnlyNormalSeek() {
        fun clip(start: Long, end: Long, score: Int? = 300) =
            WordExcerpt.forReview(TranscriptWord(0, 1, start, end, score))
        assertEquals(0, clip(50, 500)!!.startMs)
        assertEquals(8000, clip(50, 500)!!.minSamples)
        assertEquals(8200, clip(10000, 10400)!!.startMs)
        assertEquals(35200, clip(10000, 10400)!!.minSamples)
        assertEquals(64000, clip(8000, 12000)!!.minSamples)
        assertNull(clip(8000, 12001))
        assertNull(clip(0, 100, null))
        assertNull(clip(0, 100, 700))
    }

    @Test fun explicitReviewPlaysOnceAndNeverPublishesIncompleteOrRevokedAudio() = runBlocking {
        val word = checkNotNull(WordExcerpt.forReview(TranscriptWord(0, 1, 200, 500, 300)))
        for (case in listOf("short", "revoked", "complete")) {
            val audio = Output()
            val allowed = AtomicBoolean(true)
            val comparison = ArchiveSoundComparison(word.startMs, this, audio, null, allowed::get)
            lateinit var staging: ShortArray
            comparison.prepare(word) { samples, _ ->
                staging = samples
                samples.fill(123)
                if (case == "revoked") allowed.set(false)
                if (case == "short") word.minSamples - 1 else word.minSamples
            }
            until { !comparison.loading && comparison.session.active == null }
            assertTrue(staging.all { it.toInt() == 0 })
            assertEquals(case == "complete", comparison.session.ready)
            if (case == "complete") {
                assertArrayEquals(ShortArray(8000) { 123 }, audio.heard.single())
                assertTrue(audio.playing!!.all { it.toInt() == 0 })
            } else assertTrue(audio.heard.isEmpty())
            comparison.close()
        }
    }

    @Test fun closingDuringReadCancelsAndErasesUnpublishedSamples() = runBlocking {
        val audio = Output()
        val comparison = ArchiveSoundComparison(0, this, audio, null) { true }
        val began = AtomicBoolean()
        lateinit var staging: ShortArray
        comparison.prepare(WordExcerpt.forReview(TranscriptWord(0, 1, 200, 500, 300))) { samples, cancelled ->
            staging = samples
            samples.fill(900)
            began.set(true)
            while (!cancelled()) Thread.sleep(1)
            samples.size
        }
        until { began.get() }
        comparison.close()
        until { !comparison.loading }
        assertTrue(staging.all { it.toInt() == 0 })
        assertFalse(comparison.session.ready)
        assertTrue(audio.heard.isEmpty())
    }

    @Test fun decoderFailureDoesNotEnablePlayback() = runBlocking {
        val audio = Output()
        val comparison = ArchiveSoundComparison(0, this, audio, null) { true }
        lateinit var staging: ShortArray
        comparison.prepare { samples, _ ->
            staging = samples
            samples.fill(20)
            error("Broken stream")
        }
        until { !comparison.loading }
        assertFalse(comparison.session.ready)
        assertTrue(staging.all { it.toInt() == 0 })
        comparison.play(NoiseLevel.OFF)
        assertTrue(audio.heard.isEmpty())
        comparison.close()
    }

    @Test fun interruptedPlaybackDropsAudioAndBlocksFurtherPlayback() = runBlocking {
        val audio = Output().apply { hold = true }
        val comparison = ArchiveSoundComparison(0, this, audio, null) { true }
        comparison.prepare { samples, _ -> samples.fill(40); 500 }
        until { !comparison.loading }
        comparison.play(NoiseLevel.OFF)
        until { audio.playing != null }
        comparison.play(NoiseLevel.STRONG)
        comparison.close()
        until { comparison.session.active == null }
        assertTrue(audio.playing!!.all { it.toInt() == 0 })
        assertFalse(comparison.session.ready)
        comparison.play(NoiseLevel.OFF)
        assertEquals(1, audio.heard.size)
    }

    @Test(timeout = 60000) fun shortRnnoiseClipHasNoAudiblePaddingAndNoStaleTail() = runBlocking {
        val path = System.getenv("DPCALL_RNNOISE_ARCHIVE")
        val lib = System.getenv("DPCALL_RNNOISE_JNI")
        assumeTrue(path != null || lib != null)
        System.load(checkNotNull(lib))
        val model = RnnoiseWeights(folder.root)
        File(checkNotNull(path)).inputStream().use { model.install(it, coroutineContext.job) {} }
        val audio = Output()
        val session = VoicePreviewSession(this, audio, model)
        val random = Random(164)
        val source = ShortArray(PREVIEW_SAMPLES) { random.nextInt(-1200, 1201).toShort() }
        val valid = 17771
        val expected = source.copyOf(valid).copyOf(PREVIEW_SAMPLES)
        RnnoisePreview.apply(model, expected)
        session.loadExcerpt(source, valid)
        val sound = CallSound(incoming = SoundChannel(NoiseLevel.RNNOISE))
        session.start(PreviewAction.INCOMING, sound)
        until { session.active == null }
        assertFalse(session.filterFailed)
        assertArrayEquals(expected.copyOf(valid), audio.heard.single())
        model.delete()
        session.start(PreviewAction.INCOMING, sound)
        until { session.active == null }
        assertTrue(session.filterFailed)
        assertEquals(1, audio.heard.size)
        session.start(PreviewAction.ORIGINAL, CallSound.ORIGINAL)
        until { session.active == null }
        assertArrayEquals(source.copyOf(valid), audio.heard.last())
        session.clear()
    }
}
