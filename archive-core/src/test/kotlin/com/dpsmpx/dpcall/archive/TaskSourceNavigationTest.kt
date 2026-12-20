// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.*
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TaskSourceNavigationTest {
    @get:Rule val folder = TemporaryFolder()
    private val archive by lazy {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        AuthorizedArchive(EncryptedArchiveStore(folder.root.toPath(), key),
            ArchiveSessionPolicy({ 0L }).apply { authenticated() })
    }
    private fun add(value: Byte) = (archive.import(AudioSource("call.wav") {
        ByteArrayInputStream(byteArrayOf(value))
    }) as ImportResult.Added).recording
    private val record by lazy { add(1) }
    private val model = AsrModel("fixture", "1", "test", "test", "a".repeat(64), 1)
    private val source = TranscriptSegment(100, 350, "Осталось уточнить дату", "A")
    private fun save(vararg rows: TranscriptSegment) = archive.saveTranscript(record.id, LocalTranscript(model, rows.toList()))
    private fun confirm(legacy: Boolean = false): CallTask {
        save(source)
        val proposal = TaskProposal(UUID.randomUUID(), if (legacy) CallTaskKind.PROMISE else CallTaskKind.OPEN_QUESTION,
            "Согласование", evidence = TaskEvidence(record.id, 100, 350),
            sourceFingerprint = if (legacy) null else TaskSourceFingerprint.of(source))
        return archive.confirmTask(proposal, Task(proposal.id.toString(), "Проверить срок"), 1).tasks.single()
    }
    private fun rejected(row: CallTask, status: TaskEvidenceStatus) =
        assertEquals(TaskSourceResult.Rejected(status), archive.resolveTaskSource(row))

    @Test fun resolvesCurrentIndexAcrossReorderingAndSameTimeNeighbors() {
        val row = confirm()
        val other = add(2)
        archive.saveTranscript(other.id, LocalTranscript(model, listOf(source)))
        save(TranscriptSegment(0, 50, "Начало"), source.copy(speaker = "B"), source, source.copy(text = "Другое"))
        val result = archive.resolveTaskSource(row) as TaskSourceResult.Found
        assertEquals(record, result.recording)
        assertEquals(2, result.index)
        assertEquals(source, result.transcript.segments[result.index])
        assertEquals(row, archive.tasks().tasks.single())
    }

    @Test fun duplicateExactSourcesAreAmbiguous() {
        val row = confirm()
        save(source, source)
        rejected(row, TaskEvidenceStatus.AMBIGUOUS)
        assertEquals(TaskEvidenceStatus.AMBIGUOUS, archive.reviewTaskEvidence(row.task.id).status)
    }

    @Test fun changesToEitherTextOrSpeakerInvalidateTarget() {
        val row = confirm()
        save(source.copy(text = "Уже решили"))
        rejected(row, TaskEvidenceStatus.CHANGED)
        save(source.copy(speaker = "B"))
        rejected(row, TaskEvidenceStatus.CHANGED)
        save(source.copy(endMs = 351))
        rejected(row, TaskEvidenceStatus.MISSING)
    }

    @Test fun sourceCannotBeSubstitutedAndOldTaskCannotNavigateAfterEditOrDeletion() {
        val row = confirm()
        rejected(row.copy(sourceFingerprint = "b".repeat(64)), TaskEvidenceStatus.CHANGED)
        val edited = archive.editTask(row.task.id, TaskDraft("Новое название"), CallTaskKind.PROMISE).tasks.single()
        rejected(row, TaskEvidenceStatus.CHANGED)
        assertTrue(archive.resolveTaskSource(edited) is TaskSourceResult.Found)
        archive.removeTask(row.task.id)
        rejected(edited, TaskEvidenceStatus.MISSING)
    }

    @Test fun missingOrBrokenTranscriptNeverFallsBackToAudioTime() {
        val row = confirm()
        val file = folder.root.resolve(record.id.toString()).resolve("transcript.enc")
        file.writeBytes(byteArrayOf(1))
        rejected(row, TaskEvidenceStatus.UNAVAILABLE)
        assertTrue(file.delete())
        rejected(row, TaskEvidenceStatus.MISSING)
    }

    @Test fun legacyAndManualTasksCannotNavigate() {
        rejected(confirm(legacy = true), TaskEvidenceStatus.LEGACY)
        val manual = archive.createTask(TaskDraft("Задача"), CallTaskKind.TASK, 2).tasks.single { it.evidence == null }
        rejected(manual, TaskEvidenceStatus.MISSING)
    }

    @Test fun cancellationAndRevocationInterruptLookup() {
        val row = confirm()
        var checks = 0
        assertThrows(CancellationException::class.java) { archive.resolveTaskSource(row) { ++checks > 3 } }
        assertThrows(SecurityException::class.java) { archive.resolveTaskSource(row) { archive.revoke(); false } }
    }
}
