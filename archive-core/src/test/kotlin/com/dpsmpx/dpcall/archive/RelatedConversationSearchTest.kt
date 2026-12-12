// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator

class RelatedConversationSearchTest{
    @get:Rule val folder=TemporaryFolder()
    private val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
    private val sourceId=UUID(0,0)
    private fun record(n:Int,name:String="call-$n.wav")=ArchiveRecording(UUID(0,n.toLong()),name,1,"b".repeat(64),n.toLong(),null)
    private fun transcript(vararg texts:String)=LocalTranscript(model,texts.mapIndexed{i,text->TranscriptSegment(i*100L,i*100L+90,text)})
    private val source=transcript("Договор поставка оборудование","Договор расчёт")
    @Test fun rankDistinctOverlapAndExcludeSelf(){
        val a=record(1);val b=record(2);val self=record(0)
        val result=RelatedConversationSearch.search(sourceId,source,listOf(a,b,self),0,read={id->
            when(id){a.id->transcript("Договор поставка оборудование");b.id->transcript("Договор расчёт");else->error("self")}
        })
        assertEquals(listOf(a.id,b.id),result.matches.map{it.recordingId})
        assertEquals(listOf(3,2),result.matches.map{it.sharedTerms})
        assertEquals(2,result.eligibleRecords)
    }
    @Test fun evidencePairsVerifiedBothSides(){
        val other=transcript("Поставка договор","Оборудование новое")
        val result=RelatedConversationSearch.search(sourceId,source,listOf(record(1)),0,read={other})
        for(pair in result.matches.single().evidence){
            assertTrue(QuestionEvidence.matches(source,pair.source))
            assertTrue(QuestionEvidence.matches(other,pair.candidate))
            assertTrue(RussianQuestionRetriever.contentTerms(pair.source.quote).contains(pair.term))
            assertTrue(RussianQuestionRetriever.contentTerms(pair.candidate.quote).contains(pair.term))
        }
    }
    @Test fun genericWordsAndSingleOverlapDoNotQualify(){
        val result=RelatedConversationSearch.search(sourceId,source,listOf(record(1)),0,
            read={transcript("Договор привет спасибо хорошо")})
        assertTrue(result.matches.isEmpty())
        val empty=RelatedConversationSearch.search(sourceId,transcript("Привет спасибо хорошо"),listOf(record(1)),0,read={error("no read")})
        assertEquals(0,empty.sourceTerms);assertEquals(0,empty.visitedRecords)
    }
    @Test fun exactNormalizedWordsNotSubstrings(){
        val result=RelatedConversationSearch.search(sourceId,source,listOf(record(1)),0,
            read={transcript("ДОГОВОР РАСЧЕТ")})
        assertEquals(2,result.matches.single().sharedTerms)
        val different=RelatedConversationSearch.search(sourceId,source,listOf(record(1)),0,
            read={transcript("договорный расчётный")})
        assertTrue(different.matches.isEmpty())
    }
    @Test fun filterBeforeReadAndNoIdentityGuess(){
        val a=record(1,"Старый звонок.wav");val b=record(2,"Новый звонок.wav")
        val reads=mutableListOf<UUID>()
        val result=RelatedConversationSearch.search(sourceId,source,listOf(a,b),0,"старый",read={id->
            reads.add(id);transcript("Договор поставка")
        })
        assertEquals(listOf(a.id),reads);assertEquals(a.id,result.matches.single().recordingId)
    }
    @Test fun missingAndCorruptCounted(){
        val result=RelatedConversationSearch.search(sourceId,source,listOf(record(1),record(2),record(3)),2,read={id->
            when(id.leastSignificantBits){1L->null;2L->throw IOException("bad");else->transcript("Договор поставка")}
        })
        assertEquals(3,result.visitedRecords);assertEquals(1,result.searchedRecords)
        assertEquals(1,result.missingTranscripts);assertEquals(1,result.transcriptFailures);assertEquals(2,result.metadataFailures)
    }
    @Test fun boundedResultsStableAndNewestScope(){
        val result=RelatedConversationSearch.search(sourceId,source,(1..260).map{record(it)},0,read={transcript("Договор поставка")})
        assertEquals(256,result.visitedRecords);assertEquals(10,result.matches.size)
        assertEquals((5..14).map{UUID(0,it.toLong())},result.matches.map{it.recordingId})
        assertTrue(result.limited)
    }
    @Test fun sourceVocabularyAndEvidenceLimits(){
        val text=transcript((1..30).joinToString(" "){"word"+it})
        val result=RelatedConversationSearch.search(sourceId,text,listOf(record(1)),0,read={text})
        assertEquals(24,result.sourceTerms);assertEquals(4,result.matches.single().evidence.size)
        assertTrue(result.limited)
    }
    @Test fun longRowsAndTotalBudget(){
        val long=transcript("я".repeat(4097),*Array(500){"я".repeat(4000)})
        val result=RelatedConversationSearch.search(sourceId,source,(1..6).map{record(it)},0,read={long})
        assertTrue(result.limited);assertTrue(result.visitedRecords<=4)
        assertTrue(result.skippedLong>0)
    }
    @Test fun perTranscriptCapDoesNotStopRemainingRecords(){
        val long=transcript(*Array(501){"я".repeat(4000)})
        val result=RelatedConversationSearch.search(sourceId,source,listOf(record(2),record(1)),0,
            read={id->if(id.leastSignificantBits==2L)long else transcript("Договор поставка")})
        assertEquals(2,result.visitedRecords)
        assertEquals(record(1).id,result.matches.single().recordingId)
        assertTrue(result.limited)
    }
    @Test fun cancellationAndRevocationPropagate(){
        assertThrows(CancellationException::class.java){
            RelatedConversationSearch.search(sourceId,source,listOf(record(1)),0,read={throw CancellationException()})
        }
        assertThrows(SecurityException::class.java){
            RelatedConversationSearch.search(sourceId,source,listOf(record(1)),0,read={throw SecurityException()})
        }
    }
    @Test fun currentEncryptedTranscriptAndCorrection(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val archive=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val a=(archive.import(AudioSource("a.wav"){ByteArrayInputStream(byteArrayOf(1))}) as ImportResult.Added).recording
        val b=(archive.import(AudioSource("b.wav"){ByteArrayInputStream(byteArrayOf(2))}) as ImportResult.Added).recording
        val other=transcript("Договор поставка")
        archive.saveTranscript(a.id,source);archive.saveTranscript(b.id,other)
        assertEquals(b.id,archive.relatedConversations(a.id).matches.single().recordingId)
        archive.correctTranscript(b.id,0,TaskSourceFingerprint.of(other.segments[0]),"Совершенно другой текст")
        assertTrue(archive.relatedConversations(a.id).matches.isEmpty())
        archive.revoke()
        assertThrows(SecurityException::class.java){archive.relatedConversations(a.id)}
    }
}
