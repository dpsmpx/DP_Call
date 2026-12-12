// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class RecentPeerHistoryTest{
    private fun event(at:Long)=PeerHistoryEntry("CODE","Name",true,PeerHistoryOutcome.ANSWERED,at,1,eventId=UUID.randomUUID().toString())
    @Test fun previousCapacityIsPreserved(){
        val old=(100L downTo 1L).toList()
        assertEquals(listOf(101L)+old,RecentPeerHistory.append(old,101L))
    }
    @Test fun boundedNewestInsertionOrder(){
        val old=(500 downTo 1).toList()
        assertEquals((501 downTo 2).toList(),RecentPeerHistory.append(old,501))
    }
    @Test fun overCapacityFailsClosed(){
        assertThrows(IllegalArgumentException::class.java){RecentPeerHistory.append(List(501){it},0)}
    }
    @Test fun exactSelectionAndLegacyMultiplicity(){
        val rows=listOf("a","b","b","c")
        assertEquals(listOf("a","b","c"),RecentPeerHistory.remove(rows,rows,setOf(1)))
    }
    @Test fun clearRequiresExactSnapshot(){
        val rows=listOf("a","b")
        assertTrue(RecentPeerHistory.remove(rows,rows,rows.indices.toSet()).isEmpty())
        assertThrows(IllegalArgumentException::class.java){RecentPeerHistory.remove(listOf("new")+rows,rows,rows.indices.toSet())}
    }
    @Test fun invalidSelectionRejected(){
        val rows=listOf(1)
        for(indices in listOf(emptySet(),setOf(-1),setOf(1))){
            assertThrows(IllegalArgumentException::class.java){RecentPeerHistory.remove(rows,rows,indices)}
        }
    }
    @Test fun uniqueKeysForLegacyAndDuplicateIds(){
        val rows=listOf(null,"a","a",null,"b")
        val keys=RecentPeerHistory.keys(rows){it}
        assertEquals(rows.size,keys.distinct().size)
        assertEquals("event:b",keys.last())
    }
    @Test fun stableKeyForNewEvents(){
        val first=event(1);val second=event(2)
        assertEquals(RecentPeerHistory.keys(listOf(first)){it.eventId}.single(),
            RecentPeerHistory.keys(listOf(second,first)){it.eventId}.last())
    }
    @Test fun expandedSnapshotMergesAndProjects(){
        val recent=List(500){event(it+1L)}
        val saved=List(2000){event(it+501L)}
        val all=ArchivedPeerHistory.view(saved,recent)
        assertEquals(2500,all.size)
        assertEquals(2500,UnifiedCallHistory(emptyList(),all,SystemHistoryDirectory(),emptyMap()).filter().size)
        assertThrows(IllegalArgumentException::class.java){ArchivedPeerHistory.merge(saved,recent)}
    }
    @Test fun removingRecentDoesNotChangeProtectedView(){
        val row=event(1)
        val recent=RecentPeerHistory.remove(listOf(row),listOf(row),setOf(0))
        assertEquals(listOf(row),ArchivedPeerHistory.view(listOf(row),recent))
    }
}
