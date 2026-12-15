// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint

class ConversationAnalysisTemplateTest{
    @get:Rule val folder=TemporaryFolder()
    private val id=UUID.randomUUID()
    private val model=AsrModel("test","1","test","test","a".repeat(64),1)
    private fun text(vararg rows:String)=LocalTranscript(model,rows.mapIndexed{i,s->TranscriptSegment(i*100L,i*100L+90,s)})
    private val input=text("Договорились отправить документы","Я обещаю проверить договор","Сумма 1500 рублей","Когда будет готов договор?")
    private val report=RussianConversationNotes.analyze(id,input)
    @Test fun allPreservesOutput(){assertEquals(report,ConversationAnalysisTemplate.ALL.select(report,input))}
    @Test fun commitmentsOnly(){
        val result=ConversationAnalysisTemplate.COMMITMENTS.select(report,input)
        assertTrue(result.notes.any{it.kind==NoteKind.PROMISE})
        assertTrue(result.notes.all{it.kind in ConversationAnalysisTemplate.COMMITMENTS.kinds})
    }
    @Test fun detailsOnly(){
        val result=ConversationAnalysisTemplate.DETAILS.select(report,input)
        assertTrue(result.notes.any{it.kind==NoteKind.AMOUNT})
        assertTrue(result.notes.all{it.kind in ConversationAnalysisTemplate.DETAILS.kinds})
    }
    @Test fun arbitrarySelection(){
        val result=ConversationAnalysisTemplate(setOf(NoteKind.DECISION,NoteKind.AMOUNT)).select(report,input)
        assertEquals(setOf(NoteKind.DECISION,NoteKind.AMOUNT),result.notes.map{it.kind}.toSet())
    }
    @Test fun emptyRejected(){assertThrows(IllegalArgumentException::class.java){ConversationAnalysisTemplate(emptySet())}}
    @Test fun immutableSelection(){
        val mutable=mutableSetOf(NoteKind.PROMISE)
        val template=ConversationAnalysisTemplate(mutable)
        mutable.add(NoteKind.AMOUNT)
        assertEquals(setOf(NoteKind.PROMISE),template.kinds)
    }
    @Test fun absentCategoryEmpty(){
        assertTrue(ConversationAnalysisTemplate(setOf(NoteKind.ADDRESS)).select(report,input).notes.isEmpty())
    }
    @Test fun coveragePreserved(){
        val result=ConversationAnalysisTemplate.DETAILS.select(report,input)
        assertEquals(report,result.copy(notes=report.notes))
    }
    @Test fun alteredQuoteRejected(){
        val note=report.notes.first()
        val forged=report.copy(notes=listOf(note.copy(evidence=note.evidence.copy(quote="changed"))))
        assertThrows(IllegalArgumentException::class.java){ConversationAnalysisTemplate.ALL.select(forged,input)}
    }
    @Test fun changedTranscriptRejected(){
        val changed=input.copy(segments=input.segments.map{it.copy(text="Изменено")})
        assertThrows(IllegalArgumentException::class.java){ConversationAnalysisTemplate.ALL.select(report,changed)}
    }
    @Test fun changedCountRejected(){
        assertThrows(IllegalArgumentException::class.java){ConversationAnalysisTemplate.ALL.select(report,text("Договор"))}
    }
    @Test fun cancellation(){assertThrows(CancellationException::class.java){
        ConversationAnalysisTemplate.ALL.select(report,input){throw CancellationException()}
    }}
    @Test fun revocation(){assertThrows(SecurityException::class.java){
        ConversationAnalysisTemplate.ALL.select(report,input){throw SecurityException()}
    }}
    @Test fun encryptedCurrentEvidenceAndCorrection(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val archive=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),
            ArchiveSessionPolicy({0L}).apply{authenticated()})
        val record=(archive.import(AudioSource("call.wav"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording
        archive.saveTranscript(record.id,input)
        val note=archive.analyzeTemplate(record.id,ConversationAnalysisTemplate.COMMITMENTS).notes.first{it.kind==NoteKind.PROMISE}
        assertTrue(archive.currentNoteSource(record,note))
        assertFalse(archive.currentNoteSource(record.copy(displayName="changed.wav"),note))
        archive.correctTranscript(record.id,note.evidence.index,TaskSourceFingerprint.of(input.segments[note.evidence.index]),"Обсудили договор")
        assertFalse(archive.currentNoteSource(record,note))
        assertTrue(archive.tasks().tasks.isEmpty())
        archive.revoke()
        assertThrows(SecurityException::class.java){archive.currentNoteSource(record,note)}
    }
}
