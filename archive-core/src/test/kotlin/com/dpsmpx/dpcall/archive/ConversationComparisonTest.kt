// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.util.UUID
import java.io.ByteArrayInputStream
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator

class ConversationComparisonTest{
    @get:Rule val folder=TemporaryFolder()
    private val model=AsrModel("test","1","test","test","a".repeat(64),1)
    private fun record(n:Long)=ArchiveRecording(UUID(0,n),"call-$n.wav",42,"a".repeat(64),n,null)
    private val a=record(1);private val b=record(2)
    private fun text(vararg rows:String)=LocalTranscript(model,rows.mapIndexed{i,s->TranscriptSegment(i*100L,i*100L+90,s)})
    private fun compare(x:LocalTranscript,y:LocalTranscript)=RelatedConversationSearch.compare(a,b,x,y)
    @Test fun sharedAndExclusive(){
        val result=compare(text("Договор ремонт"),text("Договор оплата"))
        assertEquals(1,result.shared);assertEquals(1,result.firstOnly);assertEquals(1,result.secondOnly)
        assertEquals(setOf("договор","ремонт","оплата"),result.terms.map{it.term}.toSet())
    }
    @Test fun exactEvidence(){
        val x=text("Договор ремонт");val y=text("Договор оплата")
        val result=compare(x,y)
        for(term in result.terms){
            term.first?.let{assertTrue(QuestionEvidence.matches(x,it))}
            term.second?.let{assertTrue(QuestionEvidence.matches(y,it))}
        }
    }
    @Test fun normalizedCaseAndYo(){
        assertEquals(1,compare(text("Ёлочка"),text("елочка")).shared)
    }
    @Test fun noMorphologicalEquivalence(){
        assertEquals(0,compare(text("ремонт"),text("ремонта")).shared)
    }
    @Test fun sameRecordingRejected(){
        assertThrows(IllegalArgumentException::class.java){RelatedConversationSearch.compare(a,a,text("ремонт"),text("ремонт"))}
    }
    @Test fun noContent(){assertTrue(compare(text("привет"),text("спасибо")).terms.isEmpty())}
    @Test fun emptyTranscript(){assertEquals(0,compare(text(),text("ремонт")).firstScanned)}
    @Test fun deterministicOrder(){
        val result=compare(text("ремонт договор договор","договор"),text("ремонт договор","договор"))
        assertEquals("договор",result.terms.first().term)
    }
    @Test fun excerptCap(){
        val words=(1..20).joinToString(" "){"слово$it"}
        val result=compare(text(words),text(words))
        assertEquals(20,result.shared);assertEquals(ConversationComparison.MAX_TERMS,result.terms.size);assertTrue(result.limited)
    }
    @Test fun longSegmentCoverage(){
        val result=compare(text("а".repeat(4097),"ремонт"),text("ремонт"))
        assertEquals(1,result.firstSkipped);assertEquals(1,result.firstScanned);assertEquals(2,result.firstTotal);assertTrue(result.limited)
    }
    @Test fun scanBudget(){
        val result=compare(text(*Array(501){"а".repeat(4000)}),text("ремонт"))
        assertEquals(500,result.firstScanned);assertTrue(result.limited)
    }
    @Test fun cancellation(){assertThrows(CancellationException::class.java){
        RelatedConversationSearch.compare(a,b,text("ремонт"),text("ремонт")){throw CancellationException()}
    }}
    @Test fun revocation(){assertThrows(SecurityException::class.java){
        RelatedConversationSearch.compare(a,b,text("ремонт"),text("ремонт")){throw SecurityException()}
    }}
    @Test fun authenticatedCurrentTranscriptAndMissing(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val archive=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),
            ArchiveSessionPolicy({0L}).apply{authenticated()})
        val first=(archive.import(AudioSource("first.wav"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording
        val second=(archive.import(AudioSource("second.wav"){ByteArrayInputStream(byteArrayOf(4,5,6))}) as ImportResult.Added).recording
        archive.saveTranscript(first.id,text("ремонт"))
        assertThrows(IllegalArgumentException::class.java){archive.compareConversations(first,second)}
        archive.saveTranscript(second.id,text("ремонт"))
        assertEquals(1,archive.compareConversations(first,second).shared)
        assertThrows(IllegalArgumentException::class.java){archive.compareConversations(first.copy(displayName="changed.wav"),second)}
        archive.revoke()
        assertThrows(SecurityException::class.java){archive.compareConversations(first,second)}
    }
}
