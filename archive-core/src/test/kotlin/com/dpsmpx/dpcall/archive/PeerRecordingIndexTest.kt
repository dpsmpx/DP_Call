// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class PeerRecordingIndexTest{
    private val journal=UUID.randomUUID()
    private val event=PeerHistoryEntry("CODE","Name",true,PeerHistoryOutcome.ANSWERED,100,10,listOf(journal.toString()))
    private fun record(direction:PcmDirection=PcmDirection.LOCAL,id:UUID=journal)=ArchiveRecording(
        UUID.randomUUID(),"P2P-$id-local.wav",42,"a".repeat(64),100,null,P2pRecordingOrigin(id,direction))
    @Test fun exactAuthenticatedOrigin(){
        val local=record()
        val remote=record(PcmDirection.REMOTE)
        assertEquals(setOf(local,remote),PeerRecordingIndex(listOf(event),listOf(local,remote)).recordings(event).toSet())
    }
    @Test fun filenameCannotEstablishProvenance(){
        val forged=record().copy(p2pOrigin=null)
        assertTrue(PeerRecordingIndex(listOf(event),listOf(forged)).recordings(event).isEmpty())
    }
    @Test fun differentJournalNotMatched(){
        assertTrue(PeerRecordingIndex(listOf(event),listOf(record(id=UUID.randomUUID()))).recordings(event).isEmpty())
    }
    @Test fun duplicateEventOwnershipFailsClosed(){
        assertTrue(PeerRecordingIndex(listOf(event,event.copy(startedAtMs=101)),listOf(record())).recordings(event).isEmpty())
    }
    @Test fun ambiguousLaneNotMatched(){
        val remote=record(PcmDirection.REMOTE)
        assertEquals(listOf(remote),PeerRecordingIndex(listOf(event),listOf(record(),record(),remote)).recordings(event))
    }
    @Test fun missingOrMalformedIdsNeverMatched(){
        for(ids in listOf(emptyList(),listOf("bad"),listOf(journal.toString().uppercase()))){
            val old=event.copy(journalIds=ids)
            assertTrue(PeerRecordingIndex(listOf(old),listOf(record())).recordings(old).isEmpty())
        }
    }
    @Test fun missedEventNotMatched(){
        val missed=event.copy(outcome=PeerHistoryOutcome.MISSED)
        assertTrue(PeerRecordingIndex(listOf(missed),listOf(record())).recordings(missed).isEmpty())
    }
    @Test fun boundedJournalIds(){
        val bad=event.copy(journalIds=List(65){journal.toString()})
        assertTrue(PeerRecordingIndex(listOf(bad),listOf(record())).recordings(bad).isEmpty())
    }
    @Test fun repeatedIdWithinSameEventIsNotAmbiguous(){
        val repeated=event.copy(journalIds=List(2){journal.toString()})
        val audio=record()
        assertEquals(listOf(audio),PeerRecordingIndex(listOf(repeated),listOf(audio)).recordings(repeated))
    }
    @Test fun multipleCaptureSessions(){
        val other=UUID.randomUUID()
        val both=event.copy(journalIds=listOf(journal.toString(),other.toString()))
        assertEquals(2,PeerRecordingIndex(listOf(both),listOf(record(),record(id=other))).recordings(both).size)
    }
}
