// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import java.util.concurrent.CancellationException

class ContactContextSearchTest{
    private val code="A".repeat(52)
    private val scope=HistoryContactScope.create(code,listOf("9001"))!!
    private val call=SystemCallEntry(1,100,10,SystemCallKind.INCOMING,"9001")
    private val journal=UUID.randomUUID()
    private val peer=PeerHistoryEntry(code,"Name",true,PeerHistoryOutcome.ANSWERED,200,10,listOf(journal.toString()))
    private fun record(origin:P2pRecordingOrigin?=null)=ArchiveRecording(UUID.randomUUID(),"9001.wav",42,"a".repeat(64),100,null,origin)
    private val sim=record()
    private val p2p=record(P2pRecordingOrigin(journal,PcmDirection.LOCAL))
    private fun link(row:SystemCallEntry=call,rec:ArchiveRecording=sim)=CallRecordingAssociation(SystemCallHistory.key(row),rec.id,1)
    private val model=AsrModel("test","1","test","test","a".repeat(64),1)
    private val transcript=LocalTranscript(model,listOf(
        TranscriptSegment(0,1000,"Договорились отправить документы."),
        TranscriptSegment(1000,2000,"Документы нужно подготовить.")))
    private fun records(s:List<SystemCallEntry> = listOf(call),p:List<PeerHistoryEntry>? = listOf(peer),
        l:List<CallRecordingAssociation> = listOf(link()),r:List<ArchiveRecording> = listOf(sim,p2p))=
        ContactContextSearch.records(scope,s,p,l,r)
    @Test fun exactBothSources(){assertEquals(listOf(p2p,sim),records())}
    @Test fun filenameAloneDoesNotMatch(){assertTrue(records(p=emptyList(),l=emptyList()).isEmpty())}
    @Test fun wrongNumberAndHiddenDoNotMatch(){
        for(number in listOf("9002",null))assertTrue(records(s=listOf(call.copy(number=number)),p=emptyList()).isEmpty())
    }
    @Test fun sameNameDifferentPeerExcluded(){assertEquals(listOf(sim),records(p=listOf(peer.copy(code="B".repeat(52)))))}
    @Test fun crossContactJournalAmbiguityRejected(){assertEquals(listOf(sim),records(p=listOf(peer,peer.copy(code="B".repeat(52)))))}
    @Test fun duplicateRecordingIdRejected(){assertEquals(listOf(p2p),records(r=listOf(sim,sim,p2p)))}
    @Test fun ambiguousLaneNotResurrectedByDuplicateIdRemoval(){
        val competing=record(p2p.p2pOrigin)
        assertEquals(listOf(sim),records(r=listOf(sim,p2p,p2p,competing)))
    }
    @Test fun duplicateSystemKeyRejected(){assertEquals(listOf(p2p),records(s=listOf(call,call)))}
    @Test fun duplicateRecordingLinksRejected(){assertEquals(listOf(p2p),records(l=listOf(link(),link())))}
    @Test fun p2pOriginNotAdmittedThroughSystemLink(){assertTrue(records(p=emptyList(),l=listOf(link(rec=p2p))).isEmpty())}
    @Test fun unavailablePeerDoesNotAdmitP2p(){
        val report=ContactContextSearch.search(scope,listOf(call),null,listOf(link()),listOf(sim,p2p),0,{transcript})
        assertTrue(report.peerUnavailable);assertEquals(1,report.eligibleRecords)
        assertTrue(report.excerpts.all{it.recordingId==sim.id})
    }
    @Test fun exactEvidenceAndCoverage(){
        val report=ContactContextSearch.search(scope,listOf(call),listOf(peer),listOf(link()),listOf(sim,p2p),2,{transcript})
        assertEquals(2,report.searchedRecords);assertEquals(2,report.metadataFailures);assertFalse(report.peerUnavailable)
        assertTrue(report.excerpts.isNotEmpty());assertTrue(report.excerpts.all{QuestionEvidence.matches(transcript,it.note.evidence)})
    }
    @Test fun linkedOpenQuestionsHaveIndependentCoverageAndLimit(){
        val text=LocalTranscript(model,listOf(
            TranscriptSegment(0,100,"Когда?"),
            TranscriptSegment(100,200,"Осталось уточнить время"),
            TranscriptSegment(200,300,"Мы ещё не решили где встречаемся")))
        val report=ContactContextSearch.search(scope,listOf(call),emptyList(),listOf(link()),listOf(sim,p2p),0,{text})
        val candidate=report.excerpts.single{it.note.kind==NoteKind.OPEN_QUESTION}
        assertEquals(sim.id,candidate.recordingId)
        assertEquals(1,candidate.note.evidence.index)
        assertTrue(QuestionEvidence.matches(text,candidate.note.evidence))
        assertTrue(report.excerpts.any{it.note.kind==NoteKind.QUESTION})
        assertTrue(report.limited)
        assertTrue(report.excerpts.size<=ContactContextSearch.MAX_EXCERPTS_PER_RECORD)
    }
    @Test fun missingAndReadFailureVisible(){
        val report=ContactContextSearch.search(scope,listOf(call),listOf(peer),listOf(link()),listOf(sim,p2p),0,
            {if(it==sim.id)null else throw java.io.IOException()})
        assertEquals(2,report.visitedRecords);assertEquals(1,report.missingTranscripts);assertEquals(1,report.transcriptFailures)
    }
    @Test fun boundsNewestLinkedRecordings(){
        val rows=List(12){call.copy(providerId=it.toLong()+1,startedAtMs=it.toLong()+1)}
        val recs=rows.map{record()}
        val links=rows.zip(recs).map{(row,rec)->link(row,rec)}
        val visited=mutableListOf<UUID>()
        val report=ContactContextSearch.search(scope,rows,emptyList(),links,recs,0,{visited.add(it);transcript})
        assertTrue(report.limited);assertEquals(12,report.eligibleRecords)
        assertEquals(recs.takeLast(ContactContextSearch.MAX_RECORDS).reversed().map{it.id},visited)
        assertTrue(report.excerpts.size<=ContactContextSearch.MAX_RECORDS*ContactContextSearch.MAX_EXCERPTS_PER_RECORD)
    }
    @Test fun cancellationAndRevocationPropagate(){
        assertThrows(CancellationException::class.java){
            ContactContextSearch.search(scope,listOf(call),listOf(peer),listOf(link()),listOf(sim,p2p),0,{throw CancellationException()})
        }
        assertThrows(SecurityException::class.java){
            ContactContextSearch.search(scope,listOf(call),listOf(peer),listOf(link()),listOf(sim,p2p),0,{throw SecurityException()})
        }
    }
}
