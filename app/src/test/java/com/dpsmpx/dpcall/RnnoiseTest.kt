// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall

import com.dpsmpx.dpcall.archive.ModelResponse
import com.dpsmpx.dpcall.archive.ModelTransport
import com.dpsmpx.dpcall.archive.ModelInterruptedException
import com.dpsmpx.dpcall.archive.platform.ModelDownload
import com.dpsmpx.dpcall.webrtc.*
import com.dpsmpx.dpcall.ui.call.VoicePreviewSession
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RnnoiseTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun onlyPinnedHttpsLocationIsAccepted() {
        val source = ModelDownload.Source.RNNOISE
        val url = ModelDownload.initial(source)
        assertTrue(ModelDownload.trusted(url, source))
        for (bad in listOf("http://media.xiph.org/", RnnoiseWeights.URL + "?x=y",
            RnnoiseWeights.URL.replace(".org", ".org.example"), "https://media.xiph.org/other")) {
            assertFalse(ModelDownload.trusted(bad.toHttpUrl(), source))
        }
    }

    @Test fun rejectPartialCorruptAndCancelledInstallation() {
        val store = RnnoiseWeights(temp.root)
        val existing = temp.root.resolve("rnnoise-v1/0b50c45.bin")
        existing.parentFile!!.mkdirs()
        existing.writeText("previous")
        assertThrows(IllegalArgumentException::class.java) {
            store.install(ByteArray(29).inputStream(), Job()) {}
        }
        val job = Job()
        assertThrows(CancellationException::class.java) {
            store.install(ByteArray(65537).inputStream(), job) { job.cancel() }
        }
        assertEquals("previous", existing.readText())
        assertEquals(listOf(existing), existing.parentFile!!.listFiles()!!.toList())
        existing.writeBytes(ByteArray(RnnoiseWeights.SIZE))
        assertThrows(IllegalArgumentException::class.java) { store.verified() }
        store.delete()
        assertFalse(store.present())
    }

    @Test fun interruptedDownloadSurvivesReopeningAndFailedImport() {
        val store = RnnoiseWeights(temp.root)
        val total = RnnoiseWeights.ARCHIVE_SIZE.toLong()
        assertThrows(ModelInterruptedException::class.java) {
            store.download(ModelTransport { ModelResponse(200, null, total, ByteArray(3000).inputStream()) }, Job()) {}
        }
        val reopened = RnnoiseWeights(temp.root)
        assertFalse(reopened.present())
        assertEquals(3000L, reopened.pendingBytes())
        assertThrows(IllegalArgumentException::class.java) {
            reopened.install(ByteArray(42).inputStream(), Job()) {}
        }
        assertEquals(3000L, reopened.pendingBytes())
        reopened.discardDownload()
        assertEquals(0L, reopened.pendingBytes())
    }

    @Test fun missingModelNeverPlaysUnfilteredAudioAsProcessed() = runBlocking {
        var played = 0
        val audio = object : PreviewAudio {
            override suspend fun record(samples: ShortArray) = samples.fill(500)
            override suspend fun play(samples: ShortArray) {
                played++
                assertTrue(samples.all { it.toInt() == 500 })
            }
        }
        val session = VoicePreviewSession(this, audio, RnnoiseWeights(temp.root))
        session.start(PreviewAction.RECORD, CallSound.LIGHT)
        session.start(PreviewAction.RNNOISE, CallSound.LIGHT)
        withTimeout(3000) { while (session.active != null) delay(1) }
        assertTrue(session.filterFailed)
        assertTrue(session.ready)
        assertEquals(0, played)
        session.start(PreviewAction.ORIGINAL, CallSound.LIGHT)
        withTimeout(3000) { while (session.active != null) delay(1) }
        assertEquals(1, played)
        session.clear()
    }

    @Test(timeout = 60000) fun officialArchiveConvertsToReferenceBlobAndRunsRealJni() = runBlocking {
        val path = System.getenv("DPCALL_RNNOISE_ARCHIVE")
        val lib = System.getenv("DPCALL_RNNOISE_JNI")
        assumeTrue(path != null || lib != null)
        System.load(checkNotNull(lib))
        val store = RnnoiseWeights(temp.root)
        var copied = 0
        File(checkNotNull(path)).inputStream().use { store.install(it, coroutineContext.job) { n -> copied = n } }
        assertEquals(RnnoiseWeights.ARCHIVE_SIZE, copied)
        assertEquals(RnnoiseWeights.SIZE, store.verified().size)
        val expected = store.verified()
        store.delete()
        val file = File(checkNotNull(path))
        val transfer = Job()
        assertThrows(CancellationException::class.java) {
            store.download(ModelTransport {
                ModelResponse(200, null, file.length(), file.inputStream())
            }, transfer) { if (it >= 65536) transfer.cancel() }
        }
        val saved = store.pendingBytes()
        assertTrue(saved in 65536L until file.length())
        val reopened = RnnoiseWeights(temp.root)
        reopened.download(ModelTransport { offset ->
            assertEquals(saved, offset)
            val stream = file.inputStream()
            assertEquals(offset, stream.skip(offset))
            ModelResponse(206, "bytes $offset-${file.length()-1}/${file.length()}",
                file.length() - offset, stream)
        }, Job()) {}
        assertEquals(0L, reopened.pendingBytes())
        assertArrayEquals(expected, reopened.verified())
        val random = Random(156)
        val noise = ShortArray(PREVIEW_SAMPLES) { random.nextInt(-1200, 1201).toShort() }
        val first = noise.clone()
        val second = noise.clone()
        RnnoisePreview.apply(store, first)
        RnnoisePreview.apply(store, second)
        assertArrayEquals(first, second)
        assertTrue(first.any { it.toInt() != 0 })
        assertTrue(first.sumOf { it.toDouble() * it } < noise.sumOf { it.toDouble() * it } * .5)
        val silence = ShortArray(PREVIEW_SAMPLES)
        RnnoisePreview.apply(store, silence)
        assertArrayEquals(ShortArray(PREVIEW_SAMPLES), silence)
        var played = 0
        val audio = object : PreviewAudio {
            override suspend fun record(samples: ShortArray) { noise.copyInto(samples) }
            override suspend fun play(samples: ShortArray) {
                if (played++ == 0) assertArrayEquals(first, samples)
                else assertArrayEquals(noise, samples)
            }
        }
        val session = VoicePreviewSession(this, audio, store)
        for (action in listOf(PreviewAction.RECORD, PreviewAction.RNNOISE, PreviewAction.ORIGINAL)) {
            session.start(action, CallSound.STRONG)
            withTimeout(5000) { while (session.active != null) delay(1) }
            assertFalse(session.failed || session.filterFailed)
        }
        assertNotNull(session.previewMillis)
        assertEquals(2, played)
        session.clear()
        assertNull(session.previewMillis)
        store.delete()
        assertFalse(store.present())
    }
}
