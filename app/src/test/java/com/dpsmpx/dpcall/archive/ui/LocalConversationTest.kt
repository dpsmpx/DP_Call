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

    private val commitments = ConversationAnalysisTemplate.COMMITMENTS
    private fun notes(vararg phrases: String, template: ConversationAnalysisTemplate = commitments): ConversationNotes {
        val rows = phrases.mapIndexed { i, text -> TranscriptSegment(i * 1000L, i * 1000L + 900, text) }
        archive.saveTranscript(record.id, transcript().copy(segments = rows))
        return archive.analyzeTemplate(record.id, template)
    }

    private fun review(report: ConversationNotes, template: ConversationAnalysisTemplate = commitments,
        permitted: () -> Boolean = { true }, answer: (EvidenceSelectionRequest) -> String) =
        runBlocking { selectAgreements(archive, report, template, LocalLanguageModel.Q4, permitted, answer) }

    @Test fun agreementsReturnExactPlayableSourcesInTimeOrderWithoutDuplicateSegments() {
        val report = notes("Договорились, я пришлю смету завтра.", "Нужно проверить адрес.",
            "Я оплачу доставку в пятницу.", "Осталось уточнить цену.")
        val result = review(report) { request ->
            assertEquals(listOf(2, 0), request.sources.map { it.candidate.evidence.index })
            val prompt = request.promptBytes().decodeToString()
            for (value in listOf(record.displayName, record.id.toString(), "адрес", "цену"))
                assertFalse(value in prompt)
            "[1] [2]"
        }
        assertEquals(R.string.llm_selected, result.message)
        assertEquals(listOf(0L, 2000L), result.quotes.map { it.startMs })
        for (quote in result.quotes) {
            val source = report.agreementSources().single { it.evidence == quote }
            assertTrue(archive.currentNoteSource(record, source))
        }
    }

    @Test fun categoriesOutsideTheTemplateNeverReachTheModel() {
        val template = ConversationAnalysisTemplate(setOf(NoteKind.PROMISE))
        val report = notes("Договорились встретиться во вторник.", "Я отправлю документы.", template = template)
        val reply = review(report, template) {
            assertEquals(1, it.sources.size)
            assertFalse("вторник" in it.promptBytes().decodeToString())
            "[1]"
        }
        assertEquals("Я отправлю документы.", reply.quotes.single().quote)
    }

    @Test fun questionsUncertaintyAndLongQuotesCannotTriggerInferenceAlone() {
        val report = notes("Не договорились о дате", "Если получится, я пришлю файл", "Мы согласовали цену?",
            "Пожалуйста, пришлите адрес.", "Осталось уточнить срок", "Обещаю " + "слово ".repeat(340))
        val reply = review(report) { error("Unexpected inference") }
        assertEquals(R.string.agreements_empty, reply.message)
        assertEquals(1, reply.omitted)
    }

    @Test fun bareAgreementAndUnpunctuatedNegationsDoNotLoadTheModel() {
        val report = notes("Договорились.", "НЕ условились о сумме", "Решили ли мы подписать договор",
            "Договорились встретиться, но передумали")
        assertTrue(report.notes.any { it.kind == NoteKind.DECISION })
        assertTrue(report.agreementSources().isEmpty())
        review(report) { error("Unexpected inference") }
    }

    @Test fun coverageIncludesBothTemplateCategoriesAndAllPromptLimits() {
        val phrases = (1..10).flatMap { listOf("Решили проверить пункт $it", "Я пришлю документ $it") }
        val report = notes(*phrases.toTypedArray())
        val result = review(report) {
            assertEquals(listOf(19,18,17,16,15,14), it.sources.map { item -> item.candidate.evidence.index })
            "[1]"
        }
        assertEquals(6, result.supplied)
        assertEquals(14, result.omitted)
    }

    @Test fun amendmentsBeforeOrDuringInferenceInvalidateReview() {
        val quote = "Договорились встретиться в 12 часов."
        val report = notes(quote)
        val result = review(report) {
            notes(quote, "Решили перенести на 14 часов.")
            "[1]"
        }
        assertEquals(R.string.llm_stale, result.message)
        assertTrue(result.quotes.isEmpty())
        assertEquals(R.string.llm_stale, review(report) { error("Stale report") }.message)
    }

    // Replay the source IDs returned by the host models on the fixed M163
    // fixtures. This checks preparation and resolution without loading weights.
    @Test fun hostSelectionsMapBackToTheOriginalSegments() {
        fun verify(phrases: List<String>, order: List<Int>, responses: Map<String, List<Int>>) {
            val report = notes(*phrases.toTypedArray())
            for ((answer, expected) in responses) {
                val result = review(report) { request ->
                    assertEquals(order, request.sources.map { it.candidate.evidence.index })
                    answer
                }
                assertEquals(expected.map { phrases[it] }, result.quotes.map { it.quote })
            }
        }
        verify(listOf("Договорились доставить шкаф во вторник.", "Осталось уточнить этаж."),
            listOf(0), mapOf("[1]" to listOf(0)))
        verify(listOf("Не договорились о цене.", "Договорились проверить документы в четверг."),
            listOf(1), mapOf("[1]" to listOf(1)))
        verify(listOf("Я пришлю смету завтра.", "Я перезвоню в пятницу."),
            listOf(1, 0), mapOf("[1]" to listOf(1), "[1] [2]" to listOf(0, 1)))
        verify(listOf("Решили встретиться в 12 часов.", "Решили перенести встречу на 14 часов."),
            listOf(1, 0), mapOf("[1]" to listOf(1)))
        val empty = notes("Мы так и не договорились.", "Пожалуйста, пришлите договор.",
            "Если получится, я проверю адрес.")
        assertTrue(empty.agreementSources().isEmpty())
    }

    @Test fun invalidModelAnswersAndInterruptionsNeverProduceAgreements() {
        val report = notes("Я обещаю проверить расчёты.")
        for (answer in listOf("UNKNOWN", "Согласовано", "[1] [1]", "[2]")) {
            assertTrue(review(report) { answer }.quotes.isEmpty())
        }
        var allowed = true
        assertThrows(CancellationException::class.java) {
            review(report, permitted = { allowed }) { allowed = false; "[1]" }
        }
        assertThrows(CancellationException::class.java) { review(report) { archive.revoke(); "[1]" } }
    }
}
