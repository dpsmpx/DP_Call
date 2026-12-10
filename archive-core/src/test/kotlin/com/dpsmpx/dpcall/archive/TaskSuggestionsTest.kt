// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import com.dpsmpx.dpcall.archive.tasks.*
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class TaskSuggestionsTest {
    @get:Rule val folder=TemporaryFolder()
    private val model=AsrModel("fixture","1","test","test-only","0".repeat(64),1)
    private val id=UUID.randomUUID()
    private fun transcript(vararg lines:String)=LocalTranscript(model,lines.mapIndexed{i,s->TranscriptSegment(i*100L,i*100L+90,s)})
    @Test fun positiveRulesAndEvidence() {
        val text=transcript("Я отправлю отчёт завтра","Договорились подписать документы","Пожалуйста проверьте договор")
        val batch=RussianTaskSuggestions.scan(id,text)
        assertEquals(listOf(CallTaskKind.PROMISE,CallTaskKind.AGREEMENT,CallTaskKind.TASK),batch.items.map{it.proposal.kind})
        assertEquals(text.segments.map{it.text},batch.items.map{it.quote})
        assertEquals(listOf(0L,100L,200L),batch.items.map{it.proposal.evidence.startMs})
        assertTrue(batch.items.all{it.proposal.evidence.recordingId==id})
    }
    @Test fun questionsNegationUncertainAndIdleExcluded() {
        val text=transcript("Не обещаю отправить отчёт","Я отправлю отчёт?","Если получится я отправлю отчёт","Не нужно отправить отчёт","Договорились","обычный разговор")
        assertTrue(RussianTaskSuggestions.scan(id,text).items.isEmpty())
    }
    @Test fun normalizedDuplicatesAndExistingExcluded() {
        val text=transcript("Я отправлю отчёт завтра","я отправлю отчет завтра","Договорились подписать документы")
        assertEquals(2,RussianTaskSuggestions.scan(id,text).items.size)
        val existing=setOf(TaskEvidence(id,0,90),TaskEvidence(id,100,190))
        assertEquals(CallTaskKind.AGREEMENT,RussianTaskSuggestions.scan(id,text,existing).items.single().proposal.kind)
    }
    @Test fun deterministicIdentityAndTextBoundFingerprint() {
        val text=transcript("Я отправлю отчёт завтра")
        val a=RussianTaskSuggestions.scan(id,text).items.single().proposal
        val b=RussianTaskSuggestions.scan(id,text).items.single().proposal
        assertEquals(a,b)
        assertNotEquals(a.id,RussianTaskSuggestions.scan(UUID.randomUUID(),text).items.single().proposal.id)
        assertNotEquals(a.sourceFingerprint,TaskSourceFingerprint.of(text.segments.single().copy(text="Я отправлю отчёт сегодня")))
    }
    @Test fun boundedResultsAndCancellation() {
        val text=transcript(*Array(10){"Я отправлю отчёт номер $it"})
        val batch=RussianTaskSuggestions.scan(id,text,limit=2)
        assertEquals(2,batch.items.size);assertTrue(batch.truncated)
        assertThrows(CancellationException::class.java){RussianTaskSuggestions.scan(id,text,cancelled={true})}
    }
    @Test fun scanReadOnlyAndStaleEvidenceRejected() {
        val archive=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),
            KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val record=(archive.import(AudioSource("call.mp3"){ByteArrayInputStream(byteArrayOf(1))}) as ImportResult.Added).recording.id
        val old=transcript("Я отправлю отчёт завтра")
        archive.saveTranscript(record,old)
        val proposal=archive.suggestTasks(record).items.single().proposal
        assertTrue(archive.tasks().tasks.isEmpty())
        archive.saveTranscript(record,transcript("Я отправлю отчёт сегодня"))
        assertThrows(IllegalArgumentException::class.java){archive.confirmTask(proposal,Task(proposal.id.toString(),proposal.title),100)}
        archive.saveTranscript(record,old)
        archive.confirmTask(proposal,Task(proposal.id.toString(),proposal.title),100)
        assertTrue(archive.suggestTasks(record).items.isEmpty())
        archive.revoke()
        assertThrows(SecurityException::class.java){archive.suggestTasks(record)}
    }
}
