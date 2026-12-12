// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator

class ConversationNotesTest{
    @get:Rule val folder=TemporaryFolder()
    private val id=UUID.randomUUID()
    private val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
    private fun transcript(vararg texts:String)=LocalTranscript(model,texts.mapIndexed{i,text->TranscriptSegment(i*100L,i*100L+90,text)})
    private fun report(vararg texts:String)=RussianConversationNotes.analyze(id,transcript(*texts))
    @Test fun exactSourceAndCategories(){
        val input=transcript("Договорились отправить документы","Я обещаю проверить договор","Пожалуйста проверьте договор","Когда будет готов договор?")
        val result=RussianConversationNotes.analyze(id,input)
        for(kind in listOf(NoteKind.DECISION,NoteKind.PROMISE,NoteKind.REQUEST,NoteKind.QUESTION))
            assertTrue(result.notes.any{it.kind==kind})
        for(note in result.notes){
            val row=input.segments[note.evidence.index]
            assertEquals(row.text,note.evidence.quote)
            assertEquals(row.startMs,note.evidence.startMs)
            assertEquals(row.endMs,note.evidence.endMs)
            assertEquals(TaskSourceFingerprint.of(row),note.evidence.fingerprint)
        }
    }
    @Test fun uncertainAndQuestionNotCommitment(){
        val result=report("Если получится, обещаю отправить","Не договорились подписать договор","Нужно проверить договор?")
        assertFalse(result.notes.any{it.kind in setOf(NoteKind.DECISION,NoteKind.PROMISE,NoteKind.REQUEST)})
        assertTrue(result.notes.any{it.kind==NoteKind.QUESTION})
    }
    @Test fun literalMentionsNotInventedEntities(){
        val result=report("Встреча завтра в 12:30","Сумма 1500 рублей","Адрес улица Ленина 10")
        for(kind in listOf(NoteKind.DATE,NoteKind.AMOUNT,NoteKind.ADDRESS))assertTrue(result.notes.any{it.kind==kind})
        assertFalse(report("Мы обсуждаем договор").notes.any{it.kind in setOf(NoteKind.DATE,NoteKind.AMOUNT,NoteKind.ADDRESS)})
    }
    @Test fun repeatedWordsHaveEvidence(){
        val result=report("Проверили договор","Обсудили договор","Договор готов")
        val tag=result.notes.single{it.kind==NoteKind.KEYWORD&&it.keyword=="договор"}
        assertEquals(0,tag.evidence.index)
    }
    @Test fun chronologicalSummaryBounded(){
        val rows=Array(60){"Содержательная реплика номер "+it}
        val summary=report(*rows).notes.filter{it.kind==NoteKind.SUMMARY}
        assertEquals(6,summary.size)
        assertEquals(summary.sortedBy{it.evidence.startMs},summary)
    }
    @Test fun duplicateQuotesDoNotMultiplyCandidates(){
        assertEquals(1,report("Я обещаю проверить договор","Я обещаю проверить договор").notes.count{it.kind==NoteKind.PROMISE})
    }
    @Test fun categoryLimitExplicit(){
        val rows=Array(20){"Договорились отправить документ "+it}
        val result=report(*rows)
        assertEquals(RussianConversationNotes.MAX_PER_KIND,result.notes.count{it.kind==NoteKind.DECISION})
        assertTrue(result.limited)
    }
    @Test fun longRowsAndBudgetReported(){
        val rows=Array(510){"я".repeat(4000)}
        val result=report("я".repeat(4097),*rows)
        assertEquals(1,result.skippedLong)
        assertEquals(500,result.scannedSegments)
        assertTrue(result.limited)
    }
    @Test fun emptyAndCancelled(){
        assertTrue(report().notes.isEmpty())
        var checks=0
        assertThrows(CancellationException::class.java){
            RussianConversationNotes.analyze(id,transcript("Обещаю отправить договор")){
                if(++checks==2)throw CancellationException()
            }
        }
    }
    @Test fun authenticatedCurrentTextAndNoTaskMutation(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val archive=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val record=(archive.import(AudioSource("call.wav"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording
        val original=transcript("Я обещаю проверить договор")
        archive.saveTranscript(record.id,original)
        assertTrue(archive.analyzeConversation(record.id).notes.any{it.kind==NoteKind.PROMISE})
        archive.correctTranscript(record.id,0,TaskSourceFingerprint.of(original.segments[0]),"Обсудили договор")
        val report=archive.analyzeConversation(record.id)
        assertFalse(report.notes.any{it.kind==NoteKind.PROMISE})
        assertTrue(archive.tasks().tasks.isEmpty())
        archive.revoke()
        assertThrows(SecurityException::class.java){archive.analyzeConversation(record.id)}
    }
}
