// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator

class ExplicitOpenQuestionsTest {
    @get:Rule val folder = TemporaryFolder()
    private val id = UUID.randomUUID()
    private val model = AsrModel("fixture", "1", "test", "test-only", "a".repeat(64), 1)
    private val open = ConversationAnalysisTemplate(setOf(NoteKind.OPEN_QUESTION))
    private fun transcript(vararg rows: String) = LocalTranscript(model, rows.mapIndexed { i, text ->
        TranscriptSegment(i * 100L, i * 100L + 90, text)
    })
    private fun analyze(vararg rows: String) = RussianConversationNotes.analyze(id, transcript(*rows))
    private fun questions(vararg rows: String) = analyze(*rows).notes.filter { it.kind == NoteKind.OPEN_QUESTION }

    @Test fun explicitAsrCuesWithoutPunctuation() {
        val rows = arrayOf(
            "осталось уточнить срок", "нам предстоит согласовать бюджет", "мы ещё не решили где встречаемся",
            "пока неясно будет ли доставка", "вопрос остаётся открытым", "у нас остался нерешённый вопрос",
            "ещё не известно кто приедет", "вопрос пока без ответа", "мы до сих пор не договорились о цене"
        )
        assertEquals(rows.toList(), questions(*rows).map { it.evidence.quote })
    }

    @Test fun preserveExactSourceEvenAfterWhitespaceAndCaseFolding() {
        val quote = "  ВОПРОС\u00a0ещё   не решён: сроки!"
        val input = transcript("Здравствуйте", quote)
        val note = questions("Здравствуйте", quote).single()
        val row = input.segments[1]
        assertEquals(NoteEvidence(1, 100, 190, quote, TaskSourceFingerprint.of(row)), note.evidence)
        assertTrue(QuestionEvidence.matches(input, note.evidence))
    }

    @Test fun punctuationAloneDoesNotImplyUnresolvedStatus() {
        val notes = analyze("Кто принимает заказ?", "Вопрос ещё не решён?", "Как дела").notes
        assertEquals(2, notes.count { it.kind == NoteKind.QUESTION })
        assertFalse(notes.any { it.kind == NoteKind.OPEN_QUESTION })
    }

    @Test fun noCommitmentInferredFromAnUnresolvedPoint() {
        val notes = analyze("Мы ещё не решили, нужно ли платить", "Осталось уточнить, когда я отправлю заказ").notes
        assertEquals(2, notes.count { it.kind == NoteKind.OPEN_QUESTION })
        assertFalse(notes.any { it.kind in setOf(NoteKind.DECISION, NoteKind.REQUEST, NoteKind.PROMISE) })
    }

    @Test fun rejectResolvedNegatedConditionalAndMixedRows() {
        assertTrue(questions(
            "Вопрос решён", "Мы уже определились", "Вопрос не остаётся открытым", "Открытых вопросов нет",
            "Если вопрос остаётся открытым, позвоните", "Осталось бы уточнить адрес", "Вопрос открыт, но мы уже договорились",
            "Не решили ли вы переехать", "Например, осталось уточнить срок", "Вопрос без ответа. Теперь вопрос закрыт",
            "Остался вопрос, который мы решили", "Вопрос открытый", "Осталось уточнитьДанные", "Осталось обсудить_пример"
        ).isEmpty())
    }

    @Test fun laterReplyDoesNotRewriteHistoricalEvidence() {
        val notes = questions("Вопрос пока не решён", "Вопрос решён")
        assertEquals(0, notes.single().evidence.index)
    }

    @Test fun independentCapsAndDeduplication() {
        val rows = Array(14) { "Осталось уточнить срок $it" }
        val report = analyze("Вопрос не решён", "ВОПРОС НЕ РЕШЕН", *rows, "Когда?")
        val candidates = report.notes.filter { it.kind == NoteKind.OPEN_QUESTION }
        assertEquals(RussianConversationNotes.MAX_PER_KIND, candidates.size)
        assertEquals(0, candidates.first().evidence.index)
        assertEquals(2, candidates[1].evidence.index)
        assertTrue(report.limited)
        assertEquals(1, report.notes.count { it.kind == NoteKind.QUESTION })
    }

    @Test fun longRowsAreSkippedAndDisclosed() {
        val report = analyze("Вопрос открыт " + "а".repeat(RussianConversationNotes.MAX_QUOTE_CHARS))
        assertEquals(1, report.skippedLong)
        assertTrue(report.notes.isEmpty())
    }

    @Test fun presetIncludesBothKindsWithoutExpandingSavedTemplates() {
        val input = transcript("Осталось выяснить адрес", "Когда?")
        val report = RussianConversationNotes.analyze(id, input)
        val selected = ConversationAnalysisTemplate.COMMITMENTS.select(report, input)
        assertEquals(setOf(NoteKind.OPEN_QUESTION, NoteKind.QUESTION), selected.notes.map { it.kind }.toSet())
        val old = AnalysisTemplateDraft("Раньше", setOf(NoteKind.QUESTION))
        val saved = SavedAnalysisTemplates.update(SavedAnalysisTemplates.update(emptyList(), null, old), null,
            AnalysisTemplateDraft("Уточнить", open.kinds))
        val buffer = ByteArrayOutputStream()
        SavedAnalysisTemplatesCodec.write(saved, buffer) {}
        val loaded = SavedAnalysisTemplatesCodec.read(ByteArrayInputStream(buffer.toByteArray())) {}
        assertEquals(saved, loaded)
        assertEquals(NoteKind.QUESTION, ConversationAnalysisTemplate(loaded.first().kinds).select(report, input).notes.single().kind)
    }

    @Test fun exportPreservesCategoryAndCitationInEveryAnalysisFormat() {
        val input = transcript("Осталось уточнить дату")
        val report = open.select(RussianConversationNotes.analyze(id, input), input)
        for (format in TranscriptExportFormat.analysisFormats) {
            val text = AnalysisExport.encode(report, open, format).toString(Charsets.UTF_8)
            assertTrue(text.contains("OPEN_QUESTION"))
            assertTrue(text.contains(report.notes.single().evidence.fingerprint))
            assertTrue(text.contains(input.segments.single().text))
        }
    }

    @Test fun fullReportFitsExistingExportLimit() {
        val rows = (0 until 12).flatMap { i ->
            val suffix = 'а' + i
            listOf(
                "Договорились отправить документы $i", "Я обещаю проверить договор $i",
                "Нужно уточнить поставку $i", "Когда будет встреча $i?", "Завтра в офисе $i",
                "Сумма $i рублей", "Адрес улица Ленина $i", "Меня зовут Анн$suffix",
                "Компания «Проект $i»", "Осталось согласовать цену $i"
            )
        }
        val report = analyze(*rows.toTypedArray())
        assertEquals(NoteKind.entries.toSet(), report.notes.map { it.kind }.toSet())
        assertEquals(158, report.notes.size)
        for (format in TranscriptExportFormat.analysisFormats) {
            val bytes = AnalysisExport.encode(report, ConversationAnalysisTemplate.ALL, format)
            assertTrue(bytes.size in 1..AnalysisExport.MAX_BYTES)
        }
    }

    @Test fun correctedSourceInvalidatesPlaybackAndPendingExport() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val archive = AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(), key),
            ArchiveSessionPolicy({ 0L }).apply { authenticated() })
        val record = (archive.import(AudioSource("call.wav") { ByteArrayInputStream(byteArrayOf(1, 2)) }) as ImportResult.Added).recording
        archive.saveTranscript(record.id, transcript("Мы пока не согласовали цену"))
        val report = archive.analyzeTemplate(record.id, open)
        val note = report.notes.single()
        assertTrue(archive.currentNoteSource(record, note))
        val plan = archive.prepareAnalysisExport(record, open, report, TranscriptExportFormat.JSON)
        archive.correctTranscript(record.id, 0, note.evidence.fingerprint, "Мы согласовали цену")
        assertFalse(archive.currentNoteSource(record, note))
        assertTrue(archive.analyzeTemplate(record.id, open).notes.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { archive.resolveAnalysisExport(plan) }
        assertTrue(archive.tasks().tasks.isEmpty())
        archive.revoke()
        assertThrows(SecurityException::class.java) { archive.analyzeTemplate(record.id, open) }
    }

    @Test fun cancellationInterruptsScan() {
        val input = transcript(*Array(100) { "Осталось решить вопрос $it" })
        var checks = 0
        assertThrows(CancellationException::class.java) {
            RussianConversationNotes.analyze(id, input) { if (++checks == 20) throw CancellationException() }
        }
    }
}
