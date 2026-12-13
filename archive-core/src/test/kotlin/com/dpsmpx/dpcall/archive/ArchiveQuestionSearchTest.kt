// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator

class ArchiveQuestionSearchTest{
    @get:Rule val folder=TemporaryFolder()
    private val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
    private fun record(n:Int,name:String="call-$n.wav")=ArchiveRecording(UUID(0,n.toLong()),name,1,"b".repeat(64),n.toLong(),null)
    private fun transcript(vararg texts:String)=LocalTranscript(model,texts.mapIndexed{i,text->TranscriptSegment(i*100L,i*100L+90,text)})
    @Test fun ranksAcrossRecordingsWithExactSource(){
        val a=record(1);val b=record(2)
        val result=ArchiveQuestionSearch.search(listOf(a,b),0,"оплата договора",read={id->
            if(id==a.id)transcript("Оплата договора завтра")else transcript("Оплата сегодня")
        })
        assertEquals(listOf(a.id,b.id),result.matches.map{it.recordingId})
        assertEquals(a.displayName,result.matches.first().displayName)
        assertEquals("Оплата договора завтра",result.matches.first().match.evidence.quote)
        assertEquals(2,result.searchedRecords)
    }
    @Test fun phraseTieAndStableOrder(){
        val a=record(1);val b=record(2);val c=record(3)
        val result=ArchiveQuestionSearch.search(listOf(c,b,a),0,"договор оплата",read={id->
            if(id==c.id)transcript("Оплата договор")else transcript("Договор оплата")
        })
        assertEquals(listOf(a.id,b.id,c.id),result.matches.map{it.recordingId})
    }
    @Test fun filterBeforeReading(){
        val a=record(1,"Старый договор.wav");val b=record(2,"Новый звонок.wav")
        val reads=mutableListOf<UUID>()
        val result=ArchiveQuestionSearch.search(listOf(a,b),0,"договор","старый",read={id->reads.add(id);transcript("Договор готов")})
        assertEquals(listOf(a.id),reads)
        assertEquals(1,result.eligibleRecords)
    }
    @Test fun missingAndUnreadableAreNotSilent(){
        val a=record(1);val b=record(2);val c=record(3)
        val result=ArchiveQuestionSearch.search(listOf(a,b,c),2,"договор",read={id->
            when(id){a.id->null;b.id->throw IOException("bad");else->transcript("Договор готов")}
        })
        assertEquals(3,result.visitedRecords);assertEquals(1,result.searchedRecords)
        assertEquals(1,result.missingTranscripts);assertEquals(1,result.transcriptFailures)
        assertEquals(2,result.metadataFailures);assertEquals(c.id,result.matches.single().recordingId)
    }
    @Test fun newestRecordLimitAndGlobalTop(){
        val records=(1..260).map{record(it)}
        val result=ArchiveQuestionSearch.search(records,0,"договор",read={transcript("Договор готов")})
        assertEquals(256,result.visitedRecords)
        assertEquals(260,result.eligibleRecords)
        assertTrue(result.limited)
        assertEquals((5..16).map{UUID(0,it.toLong())},result.matches.map{it.recordingId})
    }
    @Test fun globalCharacterBudget(){
        val records=(1..6).map{record(it)}
        val text=transcript(*Array(500){"я".repeat(4000)})
        val result=ArchiveQuestionSearch.search(records,0,"договор",read={text})
        assertEquals(4,result.visitedRecords)
        assertEquals(2000L,result.scannedSegments)
        assertTrue(result.limited)
    }
    @Test fun remainderTooSmallStopsAtGlobalBudget(){
        val records=(1..7).map{record(it)}
        val value=transcript(*Array(501){"я".repeat(3999)})
        val result=ArchiveQuestionSearch.search(records,0,"договор",read={value})
        assertEquals(5,result.visitedRecords)
        assertTrue(result.limited)
        assertEquals(2000L,result.scannedSegments)
    }
    @Test fun resultCapDoesNotStopRemainingRecords(){
        val records=(1..3).map{record(it)}
        val result=ArchiveQuestionSearch.search(records,0,"договор",read={transcript(*Array(20){"Договор готов"})})
        assertEquals(3,result.visitedRecords)
        assertEquals(12,result.matches.size)
    }
    @Test fun oversizedAndEmptyAreExplicit(){
        val result=ArchiveQuestionSearch.search(listOf(record(1)),0,"договор",read={transcript("я".repeat(4097))})
        assertEquals(1L,result.skippedLong);assertTrue(result.matches.isEmpty())
        val empty=ArchiveQuestionSearch.search(emptyList(),0,"договор",read={error("unexpected")})
        assertTrue(empty.usableQuery);assertEquals(0,empty.visitedRecords)
    }
    @Test fun unusableQueryDoesNotRead(){
        val result=ArchiveQuestionSearch.search(listOf(record(1)),0,"Что и когда?",read={error("unexpected")})
        assertFalse(result.usableQuery);assertEquals(0,result.visitedRecords)
    }
    @Test fun cancellationAndRevocationNotPartialSuccess(){
        assertThrows(CancellationException::class.java){
            ArchiveQuestionSearch.search(listOf(record(1)),0,"договор",read={throw CancellationException()})
        }
        assertThrows(SecurityException::class.java){
            ArchiveQuestionSearch.search(listOf(record(1)),0,"договор",read={throw SecurityException()})
        }
    }

    @Test fun directEvidenceSurvivesGlobalTopKAndRecordOrder(){
        val records=(1..20).map{record(it)}
        val result=ArchiveQuestionSearch.search(records,0,"Сколько стоит ремонт?",read={id->
            if(id==records.last().id)transcript("Ремонт стоит 500 рублей.")
            else transcript("Доставка стоит 400 рублей. Ремонт обсуждали.")
        })
        assertEquals(records.last().id,result.matches.first().recordingId)
        assertEquals(2,result.matches.first().match.factPriority)
        assertEquals(12,result.matches.size)
        assertEquals(20,result.visitedRecords)
        assertTrue(result.limited)
    }
    @Test fun explicitPriorityDoesNotBypassFilenameFilter(){
        val a=record(1,"Склад.wav");val b=record(2,"Офис.wav")
        val reads=mutableListOf<UUID>()
        val result=ArchiveQuestionSearch.search(listOf(a,b),0,"Какой адрес склада?","офис",read={id->
            reads.add(id);transcript("Адрес офиса: улица Мира, дом 15.")
        })
        assertEquals(listOf(b.id),reads)
        assertEquals(1,result.eligibleRecords)
        assertTrue(result.matches.none{it.match.factPriority==2})
    }
    @Test fun explicitSearchStillHonorsMissingTranscriptAndCancellation(){
        val a=record(1);val b=record(2)
        val result=ArchiveQuestionSearch.search(listOf(a,b),0,"Какова длина моста?",read={id->
            if(id==a.id)null else transcript("Мост длиной 120 метров.")
        })
        assertEquals(1,result.missingTranscripts)
        assertEquals(2,result.matches.single().match.factPriority)
        assertThrows(CancellationException::class.java){
            ArchiveQuestionSearch.search(listOf(a,b),0,"Какова длина моста?",read={throw CancellationException()})
        }
    }
    @Test fun unsupportedQuestionsPreserveGlobalLexicalOrder(){
        val a=record(1);val b=record(2)
        val result=ArchiveQuestionSearch.search(listOf(b,a),0,"договор оплата",read={transcript("Договор оплата")})
        assertEquals(listOf(a.id,b.id),result.matches.map{it.recordingId})
        assertTrue(result.matches.all{it.match.factPriority==1})
    }
    @Test fun realArchiveReadsCurrentCorrectionsAndRevokes(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val archive=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val a=(archive.import(AudioSource("first.wav"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording
        val b=(archive.import(AudioSource("second.wav"){ByteArrayInputStream(byteArrayOf(4,5,6))}) as ImportResult.Added).recording
        val original=transcript("Договор готов")
        archive.saveTranscript(a.id,original)
        assertEquals(a.id,archive.questionArchive("договор").matches.single().recordingId)
        assertEquals(1,archive.questionArchive("договор").missingTranscripts)
        archive.correctTranscript(a.id,0,com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint.of(original.segments[0]),"Счёт готов")
        archive.saveTranscript(b.id,transcript("Договор подписан"))
        assertEquals(b.id,archive.questionArchive("договор").matches.single().recordingId)
        archive.revoke()
        assertThrows(SecurityException::class.java){archive.questionArchive("договор")}
    }
}
