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

class ContactQuestionSearchTest{
    @get:Rule val folder=TemporaryFolder()
    private val code="A".repeat(52)
    private val scope=HistoryContactScope.create(code,listOf("9001"))!!
    private val call=SystemCallEntry(1,100,10,SystemCallKind.INCOMING,"9001")
    private val otherCall=SystemCallEntry(2,200,10,SystemCallKind.INCOMING,"9002")
    private val journal=UUID.randomUUID()
    private val peer=PeerHistoryEntry(code,"Name",true,PeerHistoryOutcome.ANSWERED,300,10,listOf(journal.toString()))
    private fun record(n:Long,origin:P2pRecordingOrigin?=null,name:String="call-$n.wav")=
        ArchiveRecording(UUID(0,n),name,42,"a".repeat(64),n,null,origin)
    private val sim=record(1)
    private val other=record(2)
    private val p2p=record(3,P2pRecordingOrigin(journal,PcmDirection.LOCAL))
    private fun link(row:SystemCallEntry,rec:ArchiveRecording)=CallRecordingAssociation(SystemCallHistory.key(row),rec.id,1)
    private val links=listOf(link(call,sim),link(otherCall,other))
    private val catalog=listOf(sim,other,p2p)
    private val model=AsrModel("test","1","test","test","a".repeat(64),1)
    private fun transcript(text:String="Договор подписан")=LocalTranscript(model,listOf(TranscriptSegment(0,1000,text)))
    private fun search(question:String="договор",file:String="",peers:List<PeerHistoryEntry>?=listOf(peer),
        read:(UUID)->LocalTranscript?={transcript()})=
        ContactQuestionSearch.search(scope,listOf(call,otherCall),peers,links,catalog,0,question,file,read)
    private fun hit()=search().result.matches.first{it.recordingId==sim.id}
    @Test fun onlyScopedRecordsRead(){
        val reads=mutableListOf<UUID>()
        val report=search(read={reads.add(it);transcript()})
        assertEquals(setOf(sim.id,p2p.id),reads.toSet())
        assertEquals(2,report.result.eligibleRecords)
    }
    @Test fun filenameCannotExpandScope(){
        val report=search(file=other.displayName,read={error("out of scope read")})
        assertEquals(0,report.result.eligibleRecords)
    }
    @Test fun filenameNarrowsWithinScope(){
        assertEquals(sim.id,search(file=sim.displayName).result.matches.single().recordingId)
    }
    @Test fun peerUnavailableExplicit(){
        val report=search(peers=null)
        assertTrue(report.peerUnavailable);assertEquals(sim.id,report.result.matches.single().recordingId)
    }
    @Test fun crossPeerAmbiguityExcluded(){
        val report=search(peers=listOf(peer,peer.copy(code="B".repeat(52))))
        assertEquals(sim.id,report.result.matches.single().recordingId)
    }
    @Test fun missingAndUnreadableCoverage(){
        val report=search(read={if(it==sim.id)null else throw java.io.IOException()}).result
        assertEquals(2,report.visitedRecords);assertEquals(1,report.missingTranscripts);assertEquals(1,report.transcriptFailures)
    }
    @Test fun unusableQueryDoesNotRead(){
        assertFalse(search("Что и когда?",read={error("unexpected")}).result.usableQuery)
    }
    @Test fun oversizedQueryRejected(){
        assertThrows(IllegalArgumentException::class.java){search("a".repeat(RussianQuestionRetriever.MAX_QUERY+1))}
    }
    @Test fun exactQuoteAndRanking(){
        val report=search("Сколько стоит ремонт?",read={id->
            if(id==sim.id)transcript("Ремонт стоит 500 рублей.")else transcript("Ремонт обсуждали.")
        }).result
        assertEquals(sim.id,report.matches.first().recordingId)
        assertTrue(QuestionEvidence.matches(transcript("Ремонт стоит 500 рублей."),report.matches.first().match.evidence))
    }
    @Test fun sourceRechecksCurrentAssociation(){
        val hit=hit()
        assertEquals(sim,ContactQuestionSearch.currentSource(scope,listOf(call),listOf(peer),links,catalog,hit,{transcript()}))
        assertNull(ContactQuestionSearch.currentSource(scope,listOf(call),listOf(peer),emptyList(),catalog,hit,{error("unexpected")}))
    }
    @Test fun changedQuoteOrMissingTranscriptRejectsSource(){
        val hit=hit()
        assertNull(ContactQuestionSearch.currentSource(scope,listOf(call),listOf(peer),links,catalog,hit,{transcript("Договор отменён")}))
        assertNull(ContactQuestionSearch.currentSource(scope,listOf(call),listOf(peer),links,catalog,hit,{null}))
    }
    @Test fun forgedOtherSourceCannotBeOpened(){
        val forged=hit().copy(recordingId=other.id,displayName=other.displayName)
        assertNull(ContactQuestionSearch.currentSource(scope,listOf(call,otherCall),listOf(peer),links,catalog,forged,{error("unexpected")}))
    }
    @Test fun cancellationAndRevocationPropagate(){
        assertThrows(CancellationException::class.java){search(read={throw CancellationException()})}
        assertThrows(SecurityException::class.java){
            ContactQuestionSearch.currentSource(scope,listOf(call),listOf(peer),links,catalog,hit(),{throw SecurityException()})
        }
    }
    @Test fun encryptedArchiveCurrentCorrectionsAndRevocation(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val archive=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),
            ArchiveSessionPolicy({0L}).apply{authenticated()})
        val a=(archive.import(AudioSource("first.wav"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording
        val b=(archive.import(AudioSource("second.wav"){ByteArrayInputStream(byteArrayOf(4,5,6))}) as ImportResult.Added).recording
        val original=transcript()
        archive.saveTranscript(a.id,original);archive.saveTranscript(b.id,original)
        archive.importSystemHistory(listOf(call,otherCall))
        archive.linkSystemCallRecording(SystemCallHistory.key(call),a.id)
        archive.linkSystemCallRecording(SystemCallHistory.key(otherCall),b.id)
        val numberScope=HistoryContactScope.create(null,listOf("9001"))!!
        val hit=archive.questionContact(numberScope,null,"договор").result.matches.single()
        assertEquals(a.id,hit.recordingId)
        assertEquals(a,archive.contactQuestionSource(numberScope,null,hit))
        archive.correctTranscript(a.id,0,com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint.of(original.segments[0]),"Счёт готов")
        assertNull(archive.contactQuestionSource(numberScope,null,hit))
        assertTrue(archive.questionContact(numberScope,null,"договор").result.matches.isEmpty())
        archive.revoke()
        assertThrows(SecurityException::class.java){archive.questionContact(numberScope,null,"договор")}
    }
}
