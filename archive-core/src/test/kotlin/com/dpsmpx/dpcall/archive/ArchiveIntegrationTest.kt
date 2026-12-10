// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.CallTaskKind
import com.dpsmpx.dpcall.archive.tasks.CallTaskRules
import com.dpsmpx.dpcall.archive.tasks.Task
import com.dpsmpx.dpcall.archive.tasks.TaskEvidence
import com.dpsmpx.dpcall.archive.tasks.TaskProposal
import com.dpsmpx.dpcall.archive.tasks.TaskRules
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator

/** Integration of production archive/queue/search/task rules. Synthetic audio and a
 * deterministic test engine isolate the boundaries; this is not native ASR accuracy QA. */
class ArchiveIntegrationTest {
    @get:Rule val folder = TemporaryFolder()
    private val model = AsrModel("fixture","1","test","test-only","0".repeat(64),1)
    private fun session(root: java.nio.file.Path,key: javax.crypto.SecretKey) =
        AuthorizedArchive(EncryptedArchiveStore(root,key),ArchiveSessionPolicy({0L}).apply { authenticated() })

    @Test fun importQueueReopenSearchEvidenceAndRevocation() {
        val root = folder.newFolder().toPath()
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val archive = session(root,key)
        val audio = ByteArray(150_000) { (it % 251).toByte() }
        val original = audio.copyOf()
        val second = byteArrayOf(91,92,93)
        fun source(name: String, data: ByteArray) = AudioSource(name) { ByteArrayInputStream(data) }
        val batch = BatchImport.run(listOf(source("Xiaomi.mp3",audio),source("duplicate.mp3",audio),
            source("second.mp3",second),source("not-a-record.txt",second)),archive::import)
        assertEquals(2,batch.added)
        assertEquals(1,batch.duplicates)
        assertEquals(1,batch.rejected)
        assertArrayEquals(original,audio)
        val records = archive.list().associateBy { it.displayName }
        val id = records.getValue("Xiaomi.mp3").id
        val id2 = records.getValue("second.mp3").id
        val verified = ByteArrayOutputStream()
        archive.copyVerified(id,verified)
        assertArrayEquals(original,verified.toByteArray())
        archive.saveAsrQueue(PendingAsrQueue(model.sha256,listOf(id,id2)))
        val engine = object : LocalAsrEngine {
            override val model = this@ArchiveIntegrationTest.model
            override fun close() {}
            override fun transcribe(audio: SeekableAudio,cancelled: () -> Boolean,onSegment: (TranscriptSegment)->Unit): LocalTranscript {
                val sample = ByteArray(1)
                assertEquals(1,audio.readAt(0,sample,0,1))
                val segment = if (audio.size == 150_000L) TranscriptSegment(100,300,"Алёна обещала отправить отчёт")
                    else TranscriptSegment(0,200,"другая запись")
                onSegment(segment)
                return LocalTranscript(model,listOf(segment))
            }
        }
        var stop = false
        assertThrows(CancellationException::class.java) {
            ResumableAsrRunner(archive).run(engine,{stop},progress = { if (it.completed == 1) stop = true })
        }
        assertEquals(1,archive.pendingAsrQueue()!!.completed)
        val oldReader = archive.openAudio(id)
        archive.revoke()
        oldReader.use { assertThrows(SecurityException::class.java) { it.readAt(0,ByteArray(1),0,1) } }
        assertThrows(SecurityException::class.java) { archive.searchTranscripts("отчёт") }
        val reopened = session(root,key)
        ResumableAsrRunner(reopened).run(engine)
        assertNull(reopened.pendingAsrQueue())
        val hit = reopened.searchTranscripts("АЛЕНА обещала",TranscriptSearchFilter(phraseOnly=true)).single()
        assertEquals(id,hit.recordingId)
        assertEquals(100L,hit.startMs)
        assertEquals(300L,hit.endMs)
        val proposal = TaskProposal(UUID.randomUUID(),CallTaskKind.PROMISE,"Отправить отчёт",
            evidence=TaskEvidence(hit.recordingId,hit.startMs,hit.endMs))
        val date = LocalDate.of(2026,12,11)
        val accepted = CallTaskRules.confirm(proposal,Task(proposal.id.toString(),"Отправить отчёт",
            date=date,time=LocalTime.NOON,reminder=15),123L)
        assertEquals(proposal.evidence,accepted.evidence)
        assertEquals(Instant.parse("2026-12-11T11:45:00Z"),
            CallTaskRules.reminder(accepted,ZoneId.of("UTC"),Instant.parse("2026-12-10T00:00:00Z"))!!.at)
        assertTrue(TaskRules.complete(accepted.task,date,456L).done)
        assertEquals(2,reopened.list().size)
        assertArrayEquals(original,audio)
        reopened.revoke()
    }

    @Test fun transcriptCopiedAcrossRecordsCannotBeAuthenticated() {
        val root = folder.newFolder().toPath()
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val archive = session(root,key)
        val ids = (1..2).map { i ->
            (archive.import(AudioSource("$i.mp3") { ByteArrayInputStream(byteArrayOf(i.toByte())) }) as ImportResult.Added).recording.id
        }
        archive.saveTranscript(ids[0],LocalTranscript(model,listOf(TranscriptSegment(1,2,"проверка"))))
        Files.copy(root.resolve(ids[0].toString()).resolve("transcript.enc"),
            root.resolve(ids[1].toString()).resolve("transcript.enc"))
        assertThrows(Exception::class.java) { archive.transcript(ids[1]) }
        assertEquals("проверка",archive.transcript(ids[0])!!.segments.single().text)
        archive.revoke()
    }
}
