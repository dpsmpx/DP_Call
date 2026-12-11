// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.*
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.time.LocalDate
import java.util.UUID
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrivateTaskLedgerTest {
    @get:Rule val folder=TemporaryFolder()
    private val model=AsrModel("fixture","1","test","test-only","0".repeat(64),1)
    @Test fun confirmReopenPersistAndDeleteOnlyTask() {
        val root=folder.newFolder().toPath()
        val key=KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        fun open()=AuthorizedArchive(EncryptedArchiveStore(root,key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val a=open()
        val id=(a.import(AudioSource("call.mp3"){ByteArrayInputStream(byteArrayOf(1))}) as ImportResult.Added).recording.id
        a.saveTranscript(id,LocalTranscript(model,listOf(TranscriptSegment(1,5,"Алёна обещала отчёт"))))
        val proposal=TaskProposal(UUID.randomUUID(),CallTaskKind.PROMISE,"Алёна: отчёт",evidence=TaskEvidence(id,1,5))
        val row=a.confirmTask(proposal,Task(proposal.id.toString(),proposal.title),100).tasks.single()
        assertEquals(proposal.evidence,row.evidence)
        assertFalse(String(Files.readAllBytes(root.resolve("tasks.enc")),Charsets.UTF_8).contains("Алёна"))
        a.revoke()
        assertThrows(SecurityException::class.java){a.tasks()}
        assertThrows(SecurityException::class.java){a.removeTask(row.task.id)}
        val b=open()
        assertEquals(row,b.tasks().search("алена").single())
        b.completeTask(row.task.id,LocalDate.of(2026,12,10),200)
        assertTrue(b.tasks().tasks.single().task.done)
        b.reopenTask(row.task.id)
        assertFalse(b.tasks().tasks.single().task.done)
        b.removeTask(row.task.id)
        assertTrue(b.tasks().tasks.isEmpty())
        assertNotNull(b.transcript(id))
        assertEquals(1,b.list().size)
    }
    @Test fun forgedEvidenceAndDuplicateRejected() {
        val root=folder.newFolder().toPath()
        val a=AuthorizedArchive(EncryptedArchiveStore(root,KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val id=(a.import(AudioSource("call.mp3"){ByteArrayInputStream(byteArrayOf(1))}) as ImportResult.Added).recording.id
        a.saveTranscript(id,LocalTranscript(model,listOf(TranscriptSegment(1,5,"текст"))))
        val p=TaskProposal(UUID.randomUUID(),CallTaskKind.TASK,"задача",evidence=TaskEvidence(id,1,6))
        val edited=Task(p.id.toString(),p.title)
        assertThrows(IllegalArgumentException::class.java){a.confirmTask(p,edited,100)}
        val valid=p.copy(evidence=TaskEvidence(id,1,5))
        a.confirmTask(valid,edited,100)
        assertThrows(IllegalArgumentException::class.java){a.confirmTask(valid,edited,100)}
        val file=root.resolve("tasks.enc")
        val bytes=Files.readAllBytes(file);bytes[30]=(bytes[30].toInt() xor 1).toByte();Files.write(file,bytes)
        assertThrows(Exception::class.java){a.tasks()}
        assertThrows(Exception::class.java){a.removeTask(p.id.toString())}
    }
    @Test fun repeatAndPermanentFollowClockRules() {
        val id=UUID.randomUUID().toString()
        val date=LocalDate.of(2026,12,10)
        val repeated=CallTask(Task(id,"повтор",date=date,repeat=TaskRepeat.Daily),CallTaskKind.TASK)
        val permanent=CallTask(Task(UUID.randomUUID().toString(),"постоянная",permanent=true),CallTaskKind.TASK)
        val ledger=PrivateTaskLedger(listOf(repeated,permanent)).complete(id,date,1).complete(permanent.task.id,date,2)
        assertEquals(date.plusDays(1),ledger.tasks.first().task.date)
        assertFalse(ledger.tasks.last().task.done)
        assertEquals(permanent.task.id,ledger.marks.single().taskId)
    }
    @Test fun malformedParentAndCycleRejected() {
        val a=UUID.randomUUID().toString();val b=UUID.randomUUID().toString()
        assertThrows(IllegalArgumentException::class.java){PrivateTaskLedger(listOf(CallTask(Task(a,"A",parentId=b),CallTaskKind.TASK)))}
        assertThrows(IllegalArgumentException::class.java){PrivateTaskLedger(listOf(CallTask(Task(a,"A",parentId=b),CallTaskKind.TASK),CallTask(Task(b,"B",parentId=a),CallTaskKind.TASK)))}
    }
}
