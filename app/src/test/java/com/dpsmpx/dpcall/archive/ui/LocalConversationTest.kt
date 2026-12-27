// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import java.io.ByteArrayInputStream
import javax.crypto.KeyGenerator
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalConversationTest {
    @get:Rule val folder = TemporaryFolder()
    private val archive by lazy {
        AuthorizedArchive(EncryptedArchiveStore(folder.root.toPath(), KeyGenerator.getInstance("AES").generateKey()) { 1L },
            ArchiveSessionPolicy({ 0L }).apply { authenticated() })
    }
    private val record by lazy {
        (archive.import(AudioSource("private-name.wav") { ByteArrayInputStream(byteArrayOf(1)) }) as ImportResult.Added)
            .recording.also { archive.saveTranscript(it.id, transcript()) }
    }
    private fun transcript(second: String = "Доставка ожидается завтра.") = LocalTranscript(
        AsrModel("sample", "1", "test", "test", "b".repeat(64), 1),
        listOf(TranscriptSegment(100, 200, "Доставка стоит 500 рублей."), TranscriptSegment(300, 400, second)))
    private val query = "Сколько стоит доставка?"
    private fun ask(permitted: () -> Boolean = { true }, answer: (EvidenceSelectionRequest) -> String) =
        runBlocking { selectConversationEvidence(archive, record.id, query, LocalLanguageModel.Q4, permitted, answer) }

    @Test fun onlyOriginalValidatedQuotesAndTimestampsAreShown() {
        val result = ask { request ->
            val prompt = request.promptBytes().decodeToString()
            assertFalse(prompt.contains(record.id.toString()))
            assertFalse(prompt.contains(record.displayName))
            assertTrue(prompt.contains(query))
            "[1]"
        }
        assertEquals(2, result.supplied)
        assertEquals(R.string.llm_selected, result.message)
        assertEquals(100L, result.quotes.single().startMs)
        assertEquals("Доставка стоит 500 рублей.", result.quotes.single().quote)
    }

    @Test fun noMatchDoesNotStartInference() = runBlocking {
        val result = selectConversationEvidence(archive, record.id, "автобус", LocalLanguageModel.Q8, { true }) {
            error("Model should not be loaded")
        }
        assertEquals(R.string.llm_no_candidates, result.message)
        assertTrue(result.quotes.isEmpty())
    }

    @Test fun refusesInventedTextUnknownDuplicateIndexesAndUnsupportedAmounts() {
        for (ids in listOf("UNKNOWN", "free text", "[6]", "[1] [1]", "[2]")) {
            assertTrue(ask { ids }.quotes.isEmpty())
        }
    }

    @Test fun changingUnselectedEvidenceDuringInferenceInvalidatesReply() {
        val result = ask {
            archive.saveTranscript(record.id, transcript("Доставка в пятницу."))
            "[1]"
        }
        assertEquals(R.string.llm_stale, result.message)
        assertTrue(result.quotes.isEmpty())
    }

    @Test fun callOrRevocationDuringInferenceDiscardsReply() {
        var permitted = true
        assertThrows(CancellationException::class.java) {
            ask({ permitted }) { permitted = false; "[1]" }
        }
        assertThrows(CancellationException::class.java) { ask { archive.revoke(); "[1]" } }
    }
}
