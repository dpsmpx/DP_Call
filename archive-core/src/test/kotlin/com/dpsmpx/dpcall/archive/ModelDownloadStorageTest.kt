// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelDownloadStorageTest {
    @get:Rule val folder = TemporaryFolder()
    private val model = AsrModel("fixture", "1", "test", "test",
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", 3)
    private val root get() = folder.root.toPath()

    @Test fun onlyMissingBytesPlusReserveAreNeeded() {
        var free = 100L
        val first = LocalModelShelf(root, 10) { free }
        assertThrows(ModelInterruptedException::class.java) {
            first.download(model, ModelTransport { ModelResponse(200, null, 3, "a".byteInputStream()) })
        }
        free = 11
        val reopened = LocalModelShelf(root, 10) { free }
        val error = assertThrows(ModelSpaceException::class.java) {
            reopened.download(model, ModelTransport { error("must check storage before connecting") })
        }
        assertEquals(12L, error.required)
        assertEquals(11L, error.available)
        assertEquals(1L, reopened.partialBytes(model))
        free = 12
        val progress = mutableListOf<Long>()
        reopened.download(model, ModelTransport {
            assertEquals(1L, it)
            ModelResponse(206, "bytes 1-2/3", -1, "bc".byteInputStream())
        }, progress = { progress.add(it) })
        assertEquals(listOf(1L, 3L), progress)
        assertTrue(reopened.verified(model))
    }

    @Test fun cancellationWhileOpeningAnIgnoredRangeKeepsSavedBytes() {
        val shelf = LocalModelShelf(root)
        assertThrows(ModelInterruptedException::class.java) {
            shelf.download(model, ModelTransport { ModelResponse(200, null, 3, "a".byteInputStream()) })
        }
        var stop = false
        assertThrows(CancellationException::class.java) {
            shelf.download(model, ModelTransport {
                stop = true
                ModelResponse(200, null, 3, "abc".byteInputStream())
            }, { stop })
        }
        assertEquals(1L, shelf.partialBytes(model))
    }

    @Test fun twoPointSixDecimalGigabytesEnoughForEveryModel() {
        val shelf = LocalModelShelf(root, 64L * 1024 * 1024) { 2_600_000_000L }
        for (spec in LocalLanguageModel.entries + listOf(RnnoiseArchive, model)) {
            var opened = false
            assertThrows(CancellationException::class.java) {
                shelf.download(spec, ModelTransport {
                    opened = true
                    throw CancellationException()
                })
            }
            assertTrue(opened)
        }
    }

    @Test fun wrongRangeIsNeverAppendedEvenWhenLengthMissing() {
        for (range in listOf("bytes 0-2/3", "bytes 1-2/9", "bytes 1-1/3", null)) {
            assertThrows(ModelResponseException::class.java) {
                ModelRange.start(ModelResponse(206, range, -1, "bc".byteInputStream()), 1, 3)
            }
        }
    }
}
