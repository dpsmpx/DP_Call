// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelResumeSearchTest {
    @get:Rule val folder = TemporaryFolder()
    private val model = AsrModel("fixture","1","test","test-only",
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",3)
    private fun response(status: Int, text: String, range: String? = null, length: Long = text.length.toLong()) =
        ModelResponse(status,range,length,ByteArrayInputStream(text.toByteArray()))
    @Test fun incompleteAndResume() {
        val shelf = LocalModelShelf(folder.newFolder().toPath(),0)
        assertThrows(IOException::class.java) { shelf.download(model,ModelTransport { response(200,"a",length=3) }) }
        assertEquals(1L,shelf.partialBytes(model))
        shelf.download(model,ModelTransport { offset ->
            assertEquals(1L,offset)
            response(206,"bc","bytes 1-2/3")
        })
        assertTrue(shelf.verified(model))
        assertEquals(0L,shelf.partialBytes(model))
    }
    @Test fun ignoredRangeRestarts() {
        val shelf = LocalModelShelf(folder.newFolder().toPath(),0)
        assertThrows(IOException::class.java) { shelf.download(model,ModelTransport { response(200,"x",length=3) }) }
        shelf.download(model,ModelTransport { offset -> assertEquals(1L,offset); response(200,"abc") })
        assertTrue(shelf.verified(model))
    }
    @Test fun invalidRangeDoesNotAppend() {
        val shelf = LocalModelShelf(folder.newFolder().toPath(),0)
        assertThrows(IOException::class.java) { shelf.download(model,ModelTransport { response(200,"a",length=3) }) }
        assertThrows(IOException::class.java) { shelf.download(model,ModelTransport { response(206,"bc","bytes 0-1/3") }) }
        assertEquals(1L,shelf.partialBytes(model))
        assertTrue(shelf.discardPartial(model))
    }
    @Test fun badHashAndOversizeDiscard() {
        val shelf = LocalModelShelf(folder.newFolder().toPath(),0)
        assertThrows(IOException::class.java) { shelf.download(model,ModelTransport { response(200,"abd") }) }
        assertEquals(0L,shelf.partialBytes(model))
        assertThrows(IOException::class.java) { shelf.download(model,ModelTransport { response(200,"abcd",length=3) }) }
        assertEquals(0L,shelf.partialBytes(model))
    }
    @Test fun canceledCompleteCheckpointCanVerifyWithoutNetwork() {
        val shelf = LocalModelShelf(folder.newFolder().toPath(),0)
        var cancel = false
        assertThrows(CancellationException::class.java) {
            shelf.download(model,ModelTransport { response(200,"abc") },{cancel}) { cancel = true }
        }
        assertEquals(3L,shelf.partialBytes(model))
        shelf.download(model,ModelTransport { error("No network needed") })
        assertTrue(shelf.verified(model))
    }
    @Test fun phraseAndRecordingFilter() {
        val one = UUID.randomUUID()
        val two = UUID.randomUUID()
        val index = TranscriptIndex({})
        index.add(one,LocalTranscript(model,listOf(TranscriptSegment(1,2,"завтра отчёт"),TranscriptSegment(3,4,"отчёт завтра"))),{false})
        index.add(two,LocalTranscript(model,listOf(TranscriptSegment(1,2,"завтра отчёт"))),{false})
        assertEquals(3,index.search("завтра отчет").size)
        assertEquals(2,index.search("завтра отчет",filter=TranscriptSearchFilter(phraseOnly=true)).size)
        assertEquals(listOf(1L),index.search("завтра отчёт",filter=TranscriptSearchFilter(setOf(one),true)).map { it.startMs })
        assertThrows(CancellationException::class.java) { index.search("отчёт",cancelled={true}) }
        index.close()
    }
    @Test fun cacheInvalidatedByTranscriptReplacementAndRevoke() {
        val store = EncryptedArchiveStore(folder.newFolder().toPath(),KeyGenerator.getInstance("AES").apply { init(256) }.generateKey())
        val archive = AuthorizedArchive(store,ArchiveSessionPolicy({0L}).apply { authenticated() })
        val id = (archive.import(AudioSource("test.mp3") { ByteArrayInputStream(byteArrayOf(1)) }) as ImportResult.Added).recording.id
        archive.saveTranscript(id,LocalTranscript(model,listOf(TranscriptSegment(0,1,"старый текст"))))
        assertEquals(1,archive.searchTranscripts("старый").size)
        assertEquals(1,archive.searchTranscripts("текст").size)
        archive.saveTranscript(id,LocalTranscript(model,listOf(TranscriptSegment(0,1,"новый текст"))))
        assertTrue(archive.searchTranscripts("старый").isEmpty())
        assertEquals(1,archive.searchTranscripts("новый").size)
        archive.revoke()
        assertThrows(SecurityException::class.java) { archive.searchTranscripts("новый") }
    }
}
