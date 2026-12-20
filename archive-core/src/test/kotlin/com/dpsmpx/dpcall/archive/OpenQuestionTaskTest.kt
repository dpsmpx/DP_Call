// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OpenQuestionTaskTest {
    @get:Rule val folder = TemporaryFolder()
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val root by lazy { folder.newFolder().toPath() }
    private fun open() = AuthorizedArchive(EncryptedArchiveStore(root, key),
        ArchiveSessionPolicy({ 0L }).apply { authenticated() })
    private val archive by lazy { open() }
    private val record by lazy {
        (archive.import(AudioSource("call.wav") { ByteArrayInputStream(byteArrayOf(1,2,3)) }) as ImportResult.Added).recording
    }
    private val model = AsrModel("fixture", "1", "test", "test", "a".repeat(64), 1)
    private val source = TranscriptSegment(100, 350, "  Ещё не решили, когда я отправлю договор  ", "A")
    private val base = LocalTranscript(model, listOf(source))
    private val kind = CallTaskKind.OPEN_QUESTION
    private fun note(): ConversationNote {
        archive.saveTranscript(record.id, base)
        return archive.analyzeTemplate(record.id, ConversationAnalysisTemplate.COMMITMENTS).notes.single()
    }
    private fun proposal(): TaskProposal {
        val note = note()
        return requireNotNull(archive.proposeOpenQuestion(record, note))
    }
    private fun TaskProposal.edited() = Task(id.toString(), "Уточнить срок", note = "Договор")
    private fun scan(vararg texts: String) = RussianTaskSuggestions.scan(record.id, LocalTranscript(model,
        texts.mapIndexed { i, text -> TranscriptSegment(i * 100L, i * 100L + 90, text) }))

    @Test fun noteAndScanProduceOneReadOnlyDraft() {
        val draft = proposal()
        val candidate = archive.suggestTasks(record.id).items.single()
        assertEquals(SuggestionRule.OPEN_QUESTION, candidate.rule)
        assertEquals(kind, draft.kind)
        assertEquals(draft, candidate.proposal)
        assertEquals(source.text, candidate.quote)
        assertEquals(source.text.trim(), draft.title)
        assertEquals(TaskSourceFingerprint.of(source), draft.sourceFingerprint)
        assertEquals(TaskEvidence(record.id, 100, 350), draft.evidence)
        assertTrue(archive.tasks().tasks.isEmpty())
        assertFalse(Files.exists(root.resolve("tasks.enc")))
    }

    @Test fun explicitPendingPointTakesPrecedenceOverOtherRules() {
        val batch = scan("Осталось уточнить, когда я отправлю документы", "Мы ещё не договорились о цене",
            "Вопрос открыт", "Вопрос открыт?", "Вопрос закрыт", "Если вопрос открыт, позвоните")
        assertEquals(listOf(kind, kind, kind), batch.items.map { it.proposal.kind })
    }

    @Test fun proposalCapsAndDuplicateSuppression() {
        val batch = scan("Вопрос не решён", "ВОПРОС НЕ РЕШЕН!", *Array(101) { "Осталось уточнить срок $it" })
        assertTrue(batch.truncated)
        assertEquals(RussianTaskSuggestions.MAX_RESULTS, batch.items.size)
        assertEquals(200L, batch.items[1].proposal.evidence.startMs)
    }

    @Test fun titleLimitPreservesUnicodeAndExactQuote() {
        val phrase = "Осталось уточнить ".padEnd(Task.MAX_TITLE - 1, 'я') + "📅 срок"
        val item = scan(phrase).items.single()
        assertEquals(Task.MAX_TITLE - 1, item.proposal.title.length)
        assertEquals(phrase, item.quote)
    }

    @Test fun tamperedCategoryQuoteAndRecordingRejected() {
        val n = note()
        assertThrows(IllegalArgumentException::class.java) { archive.proposeOpenQuestion(record, n.copy(kind=NoteKind.QUESTION)) }
        assertThrows(IllegalArgumentException::class.java) {
            archive.proposeOpenQuestion(record, n.copy(evidence=n.evidence.copy(quote="Осталось уточнить время")))
        }
        assertThrows(IllegalArgumentException::class.java) { archive.proposeOpenQuestion(record.copy(displayName="other.wav"), n) }
        assertTrue(archive.tasks().tasks.isEmpty())
    }

    @Test fun staleBeforeEditorAndBeforeSave() {
        val n = note()
        val draft = archive.proposeOpenQuestion(record, n)!!
        archive.correctTranscript(record.id, 0, n.evidence.fingerprint, "Срок уже согласовали")
        assertThrows(IllegalArgumentException::class.java) { archive.proposeOpenQuestion(record, n) }
        assertThrows(IllegalArgumentException::class.java) { archive.confirmTask(draft, draft.edited(), 1) }
        assertTrue(archive.tasks().tasks.isEmpty())
    }

    @Test fun changedSpeakerOrAmbiguousQuoteCannotConfirm() {
        val draft = proposal()
        for (segments in listOf(listOf(source.copy(speaker="B")), listOf(source,source))) {
            archive.saveTranscript(record.id, base.copy(segments=segments))
            assertThrows(IllegalArgumentException::class.java) { archive.confirmTask(draft, draft.edited(), 2) }
        }
        assertTrue(archive.tasks().tasks.isEmpty())
    }

    @Test fun cancellationAndRevocationPreventHandoff() {
        val n = note()
        val draft = archive.proposeOpenQuestion(record, n)!!
        assertThrows(CancellationException::class.java) { archive.proposeOpenQuestion(record, n) { true } }
        archive.revoke()
        assertThrows(SecurityException::class.java) { archive.proposeOpenQuestion(record, n) }
        assertThrows(SecurityException::class.java) { archive.confirmTask(draft, draft.edited(), 3) }
        assertTrue(open().tasks().tasks.isEmpty())
    }

    @Test fun confirmedEditedQuestionSurvivesReopenAndSourceCorrection() {
        val draft = proposal()
        val row = archive.confirmTask(draft, draft.edited(), 5).tasks.single()
        assertEquals("Уточнить срок", row.task.title)
        assertEquals(kind, row.kind)
        assertEquals(TaskEvidenceReview(TaskEvidenceStatus.CURRENT, source.text), archive.reviewTaskEvidence(row.task.id))
        assertFalse(String(Files.readAllBytes(root.resolve("tasks.enc"))).contains(row.task.title))
        ArchiveRestoreValidation.validate(root, key)
        val reopened = open()
        assertEquals(row, reopened.tasks().tasks.single())
        reopened.correctTranscript(record.id, 0, draft.sourceFingerprint!!, "Решили")
        assertEquals(TaskEvidenceStatus.CHANGED, reopened.reviewTaskEvidence(row.task.id).status)
        assertEquals(row, reopened.tasks().tasks.single())
    }

    @Test fun portableBackupRestoresQuestionStatusAndEvidence() {
        val draft = proposal()
        archive.confirmTask(draft, draft.edited(), 1)
        val closed = archive.completeTask(draft.id.toString(), LocalDate.of(2026,12,20), 2)
        val password = "question-backup-fixture".toCharArray()
        val out = ByteArrayOutputStream()
        archive.exportBackup(out, password)
        val restored = ArchiveBackup.stage(ByteArrayInputStream(out.toByteArray()), password, folder.newFolder().toPath())
        val raw = PasswordKeyEnvelope.unwrap(password, restored.passwordEnvelope)
        val restoredKey = try { SecretKeySpec(raw,"AES") } finally { raw.fill(0) }
        ArchiveRestoreValidation.validate(restored.directory, restoredKey)
        val opened = AuthorizedArchive(EncryptedArchiveStore(restored.directory, restoredKey),
            ArchiveSessionPolicy({ 0L }).apply { authenticated() })
        assertEquals(closed, opened.tasks())
        assertEquals(TaskEvidenceReview(TaskEvidenceStatus.CURRENT, source.text), opened.reviewTaskEvidence(draft.id.toString()))
        assertTrue(opened.suggestTasks(record.id).items.isEmpty())
    }

    @Test fun concurrentAndCompletedDuplicatesDoNotReappear() {
        val n = note()
        val draft = archive.proposeOpenQuestion(record, n)!!
        archive.confirmTask(draft, draft.edited(), 1)
        archive.completeTask(draft.id.toString(), LocalDate.of(2026,12,20), 2)
        assertNull(archive.proposeOpenQuestion(record, n))
        assertTrue(archive.suggestTasks(record.id).items.isEmpty())
        val duplicate = draft.copy(id=UUID.randomUUID())
        assertThrows(IllegalArgumentException::class.java) { archive.confirmTask(duplicate, duplicate.edited(), 3) }
        archive.removeTask(draft.id.toString())
        assertEquals(draft, archive.proposeOpenQuestion(record, n))
    }

    @Test fun typeFilterComposesWithSearchSortStatusAndEdits() {
        archive.createTask(TaskDraft("Отчёт"), CallTaskKind.PROMISE, 1)
        val first = archive.createTask(TaskDraft("Отчёт Б"), kind, 2).tasks.last()
        val second = archive.createTask(TaskDraft("Отчёт А"), kind, 3).tasks.last()
        val ledger = archive.createTask(TaskDraft("Договор"), kind, 4)
        assertEquals(4, ledger.search("").size)
        assertEquals(listOf(second,first), ledger.search("отчет", sort=TaskSort.NAME, kind=kind))
        val closed = archive.completeTask(first.task.id, LocalDate.of(2026,12,20), 5)
        assertEquals(second, closed.search("отчет",kind=kind).single())
        assertEquals(2, closed.search("отчет",includeDone=true,kind=kind).size)
        assertEquals(2, archive.reopenTask(first.task.id).search("отчет",kind=kind).size)
        val changed = archive.editTask(second.task.id, TaskDraft("Отчёт А"), CallTaskKind.AGREEMENT)
        assertEquals(first, changed.search("отчет",kind=kind).single())
    }

    @Test fun noInferredReminderAndExplicitScheduleCanBeResolved() {
        val draft = proposal()
        val ledger = archive.confirmTask(draft, draft.edited(), 5)
        fun plan(rows: PrivateTaskLedger) = PrivateReminderPlan.from(rows, ZoneOffset.UTC, Instant.EPOCH)
        assertTrue(plan(ledger).instants.isEmpty())
        val date = LocalDate.of(2030,1,1)
        val scheduled = archive.editTask(draft.id.toString(), TaskDraft("Срок",date=date,reminder=15),kind)
        assertEquals(1, plan(scheduled).instants.size)
        assertFalse(plan(scheduled).encode().contains("Срок"))
        assertTrue(plan(archive.completeTask(draft.id.toString(),date,6)).instants.isEmpty())
    }

    private fun encode(rows: PrivateTaskLedger): ByteArray = ByteArrayOutputStream().also {
        PrivateTaskCodec.write(rows, it)
    }.toByteArray()

    @Test fun priorLedgerVersionsAndMixedRowsRoundTrip() {
        val draft = proposal()
        val old = CallTaskRules.confirm(draft.copy(kind=CallTaskKind.PROMISE), draft.edited(), 1)
        val manual = newPrivateTask(TaskDraft("Проверить"), CallTaskKind.TASK, 2)
        val question = newPrivateTask(TaskDraft("Когда"), kind, 3)
        val rows = listOf(manual,old,question)
        for (version in 1..3) {
            val ledger = PrivateTaskLedger(rows.take(version))
            val bytes = encode(ledger)
            assertEquals(version, ByteBuffer.wrap(bytes).int)
            assertEquals(ledger, PrivateTaskCodec.read(ByteArrayInputStream(bytes)))
        }
    }

    @Test fun unsupportedVersionAndDowngradedQuestionRefused() {
        val bytes = encode(PrivateTaskLedger(listOf(newPrivateTask(TaskDraft("Срок"), kind, 3))))
        ByteBuffer.wrap(bytes).putInt(2)
        assertThrows(IllegalArgumentException::class.java) { PrivateTaskCodec.read(ByteArrayInputStream(bytes)) }
        ByteBuffer.wrap(bytes).putInt(4)
        assertThrows(IOException::class.java) { PrivateTaskCodec.read(ByteArrayInputStream(bytes)) }
    }
}
