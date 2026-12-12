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

class ConversationQuestionsTest{
    @get:Rule val folder=TemporaryFolder()
    private val id=UUID.randomUUID()
    private val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
    private fun transcript(vararg texts:String)=LocalTranscript(model,texts.mapIndexed{i,text->TranscriptSegment(i*100L,i*100L+90,text)})
    private fun search(question:String,vararg texts:String)=RussianQuestionRetriever.retrieve(id,transcript(*texts),question){}
    @Test fun exactTermsRankAbovePartial(){
        val result=search("Когда оплата договора?","Оплата завтра","Оплата договора в пятницу","Документы готовы")
        assertEquals(listOf(1,0),result.matches.map{it.evidence.index})
        assertEquals(2,result.matches.first().matchedTerms)
        assertEquals(2,result.matches.first().exactTerms)
    }
    @Test fun russianFormsAndYo(){
        val result=search("Что с договором и расчётом?","Договор и расчет готовы")
        assertEquals(2,result.matches.single().matchedTerms)
        assertEquals(0,result.matches.single().exactTerms)
    }
    @Test fun exactOutranksApproximationAndPhraseBreaksTie(){
        val result=search("договор оплата","договора оплата","оплата договора","оплата договор","договор оплата")
        assertEquals(3,result.matches.first().evidence.index)
        assertEquals(2,result.matches.first().exactTerms)
        assertEquals(2,result.matches[1].evidence.index)
    }
    @Test fun noSubstringOrInventedAnswer(){
        assertTrue(search("кот","котельная готова").matches.isEmpty())
        assertTrue(search("автомобиль","договор готов").matches.isEmpty())
    }
    @Test fun unusableAndOverlongQueries(){
        assertFalse(search("Что и когда?","договор").usableQuery)
        assertFalse(search((1..25).joinToString(" "){"word"+it},"word1").usableQuery)
        assertThrows(IllegalArgumentException::class.java){search("я".repeat(513),"договор")}
    }
    @Test fun evidenceBindsExactTextTimeAndIndex(){
        val original=transcript("Договор готов")
        val result=RussianQuestionRetriever.retrieve(id,original,"договор"){}
        val evidence=result.matches.single().evidence
        assertTrue(QuestionEvidence.matches(original,evidence))
        assertFalse(QuestionEvidence.matches(transcript("Договор не готов"),evidence))
        assertFalse(QuestionEvidence.matches(original,evidence.copy(index=1)))
        assertFalse(QuestionEvidence.matches(original,evidence.copy(startMs=1)))
    }
    @Test fun cappedResultsStableAndExplicit(){
        val result=search("договор",*Array(30){"Договор номер "+it})
        assertEquals((0..11).toList(),result.matches.map{it.evidence.index})
        assertTrue(result.limited)
    }
    @Test fun oversizedRowsAndScanBudget(){
        val result=search("договор","я".repeat(4097),*Array(510){"я".repeat(4000)})
        assertEquals(1,result.skippedLong)
        assertEquals(500,result.scannedSegments)
        assertTrue(result.limited)
    }
    @Test fun cancellationAndEmptyTranscript(){
        assertTrue(search("договор").matches.isEmpty())
        var checks=0
        assertThrows(CancellationException::class.java){
            RussianQuestionRetriever.retrieve(id,transcript("Договор готов"),"договор"){
                if(++checks==2)throw CancellationException()
            }
        }
    }
    @Test fun authorizedCurrentTranscriptAndRevocation(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val archive=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val record=(archive.import(AudioSource("call.wav"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording
        val original=transcript("Договор готов")
        archive.saveTranscript(record.id,original)
        assertEquals("Договор готов",archive.questionConversation(record.id,"договор").matches.single().evidence.quote)
        archive.correctTranscript(record.id,0,TaskSourceFingerprint.of(original.segments[0]),"Счёт готов")
        assertTrue(archive.questionConversation(record.id,"договор").matches.isEmpty())
        assertEquals("Счёт готов",archive.questionConversation(record.id,"счет").matches.single().evidence.quote)
        archive.revoke()
        assertThrows(SecurityException::class.java){archive.questionConversation(record.id,"счет")}
    }
}
