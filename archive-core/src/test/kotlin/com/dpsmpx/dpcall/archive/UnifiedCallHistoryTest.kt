// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class UnifiedCallHistoryTest{
    private val system=SystemCallEntry(1,100,5,SystemCallKind.INCOMING,"9001")
    private val peer=PeerHistoryEntry("CODE","Alice",true,PeerHistoryOutcome.ANSWERED,200,7)
    private val dir=SystemHistoryDirectory(listOf(PhoneContactCandidate("Алёна","9001",PhoneContactSource.MANUAL)))
    private fun timeline(s:List<SystemCallEntry> = listOf(system),p:List<PeerHistoryEntry> = listOf(peer),
                         links:Map<SystemCallKey,Int> = emptyMap())=UnifiedCallHistory(s,p,dir,links)
    @Test fun chronologicalWithoutCrossSourceMerge(){
        val rows=timeline().filter()
        assertTrue(rows.first() is UnifiedHistoryRow.Peer)
        assertTrue(rows.last() is UnifiedHistoryRow.System)
        assertEquals(2,timeline(p=listOf(peer.copy(startedAtMs=100))).filter().size)
    }
    @Test fun sourceFilters(){
        assertTrue(timeline().filter(source=HistorySource.SYSTEM).single() is UnifiedHistoryRow.System)
        assertTrue(timeline().filter(source=HistorySource.P2P).single() is UnifiedHistoryRow.Peer)
    }
    @Test fun exactLocalNameAndPeerSearch(){
        assertTrue(timeline().filter(query="алена").single() is UnifiedHistoryRow.System)
        assertTrue(timeline().filter(query="Alice").single() is UnifiedHistoryRow.Peer)
        assertTrue(timeline().filter(query="CODE").single() is UnifiedHistoryRow.Peer)
    }
    @Test fun formattedNumberOnlyFindsSystem(){
        assertTrue(timeline().filter(query="90-01").single() is UnifiedHistoryRow.System)
    }
    @Test fun outcomeAndDirection(){
        val outgoing=peer.copy(incoming=false)
        val missed=peer.copy(outcome=PeerHistoryOutcome.MISSED)
        val declined=peer.copy(outcome=PeerHistoryOutcome.DECLINED)
        val failed=peer.copy(outcome=PeerHistoryOutcome.NOT_CONNECTED)
        val t=timeline(p=listOf(outgoing,missed,declined,failed))
        assertEquals(1,t.filter(type=HistoryType.INCOMING).size)
        for(type in listOf(HistoryType.OUTGOING,HistoryType.MISSED,HistoryType.REJECTED,HistoryType.NOT_CONNECTED))
            assertEquals(1,t.filter(type=type).size)
    }
    @Test fun systemSpecialKinds(){
        val rows=listOf(SystemCallKind.BLOCKED,SystemCallKind.ANSWERED_ELSEWHERE,SystemCallKind.OTHER).mapIndexed{i,kind->system.copy(providerId=i.toLong(),kind=kind)}
        val t=timeline(s=rows,p=emptyList())
        for(type in listOf(HistoryType.BLOCKED,HistoryType.ELSEWHERE,HistoryType.OTHER))
            assertEquals(1,t.filter(type=type).size)
    }
    @Test fun linkedFilterNeverInfersPeerRecording(){
        val t=timeline(links=mapOf(SystemCallHistory.key(system) to 2))
        assertEquals(2,(t.filter(linkedOnly=true).single() as UnifiedHistoryRow.System).links)
        assertTrue(t.filter(source=HistorySource.P2P,linkedOnly=true).isEmpty())
    }
    @Test fun identicalPeerEventsHaveUniqueKeys(){
        val rows=timeline(p=listOf(peer,peer)).filter()
        assertEquals(3,rows.size);assertEquals(3,rows.map{it.key}.distinct().size)
    }
    @Test fun privateSystemNumberNeverGuessed(){
        val t=timeline(s=listOf(system.copy(number=null)),p=emptyList())
        assertNull((t.filter().single() as UnifiedHistoryRow.System).name)
        assertTrue(t.filter(query="9001").isEmpty())
    }
    @Test fun systemKeysDeduplicateOnlyExactProviderKey(){
        val t=timeline(s=listOf(system,system,system.copy(startedAtMs=101)),p=emptyList())
        assertEquals(2,t.filter().size)
    }
}
