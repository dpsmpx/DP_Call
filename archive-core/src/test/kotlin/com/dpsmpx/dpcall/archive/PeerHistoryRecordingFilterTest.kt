// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class PeerHistoryRecordingFilterTest{
    private val id=UUID.randomUUID()
    private val event=PeerHistoryEntry("CODE","Alice",true,PeerHistoryOutcome.ANSWERED,100,1,listOf(id.toString()))
    private val audio=ArchiveRecording(UUID.randomUUID(),"local.wav",42,"a".repeat(64),100,null,P2pRecordingOrigin(id,PcmDirection.LOCAL))
    @Test fun linkedFilterWorksAcrossBothSources(){
        val system=SystemCallEntry(1,99,1,SystemCallKind.INCOMING,"9001")
        val old=event.copy(journalIds=emptyList())
        val peers=listOf(event,old)
        val index=PeerRecordingIndex(peers,listOf(audio))
        val history=UnifiedCallHistory(listOf(system),peers,SystemHistoryDirectory(),mapOf(SystemCallHistory.key(system) to 1),index)
        assertEquals(2,history.filter(linkedOnly=true).size)
        assertEquals(event,(history.filter(source=HistorySource.P2P,linkedOnly=true).single() as UnifiedHistoryRow.Peer).entry)
        assertTrue(history.filter(type=HistoryType.MISSED,linkedOnly=true).isEmpty())
        assertTrue(history.filter(query="unrelated",linkedOnly=true).isEmpty())
    }
    @Test fun entryOutsideSnapshotCannotClaimRecording(){
        val index=PeerRecordingIndex(listOf(event),listOf(audio))
        assertFalse(index.hasRecordings(event.copy(startedAtMs=101)))
        assertTrue(index.hasRecordings(event))
    }
    @Test fun malformedOwnershipCannotHideConflict(){
        assertFalse(PeerRecordingIndex(listOf(event,event.copy(outcome=PeerHistoryOutcome.MISSED)),listOf(audio)).hasRecordings(event))
        assertFalse(PeerRecordingIndex(listOf(event,event.copy(journalIds=List(65){id.toString()})),listOf(audio)).hasRecordings(event))
    }
    @Test fun unknownAndAmbiguousLanesNeverPassFilter(){
        val index=PeerRecordingIndex(listOf(event),listOf(audio,audio.copy(id=UUID.randomUUID())))
        val history=UnifiedCallHistory(emptyList(),listOf(event),SystemHistoryDirectory(),emptyMap(),index)
        assertTrue(history.filter(linkedOnly=true).isEmpty())
    }
}
