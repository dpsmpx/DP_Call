// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.platform.ModelDownload.Source
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Explicit opt-in only. Downloads all five public artifacts, one at a time, into a disposable shelf. */
class LiveModelDownloadTest {
    @Test fun cancelReopenResumeAndVerify() {
        val root = System.getenv("DPCALL_LIVE_MODEL_DIR")
        assumeTrue(root != null)
        val speaker = SpeakerModelManifest.parse(File("src/main/assets/" + SpeakerModelManifest.ASSET).readText())
        val models = mapOf(Source.RUSSIAN to VoskModelRepository.SMALL_RU, Source.SPEAKER to speaker,
            Source.RNNOISE to RnnoiseArchive, Source.Q4 to LocalLanguageModel.Q4, Source.Q8 to LocalLanguageModel.Q8)
        for ((source, model) in models) {
            val dir = Files.createTempDirectory(File(checkNotNull(root)).toPath(), "dpcall-")
            try {
                var stop = false
                val first = LocalModelShelf(dir)
                val transport = ModelTransport { offset ->
                    ModelDownload.open(offset, { stop }, source).also {
                        println("$source offset=$offset HTTP ${it.status} range=${it.contentRange}")
                        if (offset > 0) assertEquals(206, it.status)
                    }
                }
                assertThrows(CancellationException::class.java) {
                    first.download(model, transport, { stop }) { stop = it >= 1024 * 1024 }
                }
                stop = false
                val reopened = LocalModelShelf(dir)
                val saved = reopened.partialBytes(model)
                assertTrue(saved in 1048576 until model.bytes)
                reopened.download(model, ModelTransport { offset ->
                    assertEquals(saved, offset)
                    transport.open(offset)
                })
                assertTrue(reopened.verified(model))
                assertEquals(0L, reopened.partialBytes(model))
                println("$source verified ${model.bytes} bytes")
            } finally { dir.toFile().deleteRecursively() }
        }
    }
}
