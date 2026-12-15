// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class RecentHistoryFilterTest{
    private val a=PeerHistoryEntry("AAA","Фёдор",true,PeerHistoryOutcome.ANSWERED,100,10)
    private val b=PeerHistoryEntry("BBB","Мария",true,PeerHistoryOutcome.MISSED,200,0)
    private val c=PeerHistoryEntry("CCC","Иван",false,PeerHistoryOutcome.DECLINED,300,0)
    private val d=PeerHistoryEntry("DDD","Анна",false,PeerHistoryOutcome.NOT_CONNECTED,400,0)
    private val rows=listOf(a,b,c,d)
    @Test fun defaultReturnsOriginalOrder(){assertEquals(listOf(0,1,2,3),RecentHistoryFilter().indices(rows))}
    @Test fun incomingOnly(){assertEquals(listOf(0,1),RecentHistoryFilter(direction=RecentHistoryFilter.Direction.INCOMING).indices(rows))}
    @Test fun outgoingOnly(){assertEquals(listOf(2,3),RecentHistoryFilter(direction=RecentHistoryFilter.Direction.OUTGOING).indices(rows))}
    @Test fun allOutcomesDistinct(){
        rows.forEachIndexed{index,row->assertEquals(listOf(index),RecentHistoryFilter(outcome=row.outcome).indices(rows))}
    }
    @Test fun filtersIntersect(){assertTrue(RecentHistoryFilter(direction=RecentHistoryFilter.Direction.OUTGOING,outcome=PeerHistoryOutcome.MISSED).indices(rows).isEmpty())}
    @Test fun russianFoldAndCode(){assertEquals(listOf(0),RecentHistoryFilter("федор aaa").indices(rows))}
    @Test fun currentNameAndSavedName(){
        assertEquals(listOf(0),RecentHistoryFilter("новый федор").indices(rows){if(it==a)"Новый" else null})
    }
    @Test fun unknownSearchReturnsEmpty(){assertTrue(RecentHistoryFilter("missing").indices(rows).isEmpty())}
    @Test fun activeOnlyForEffectiveFilters(){assertFalse(RecentHistoryFilter("  ").active);assertTrue(RecentHistoryFilter("a").active);assertTrue(RecentHistoryFilter(outcome=PeerHistoryOutcome.ANSWERED).active)}
    @Test fun identicalRowsRemainDistinct(){assertEquals(listOf(0,2),RecentHistoryFilter("aaa").indices(listOf(a,b,a)))}
    @Test fun selectedRemovalDoesNotExpand(){
        val selection=RecentHistorySelection.create(rows,listOf(1,3))
        assertEquals(listOf(a,c),RecentPeerHistory.remove(rows,selection.expected,selection.indices))
    }
    @Test fun selectedRemovalRejectsConcurrentChanges(){
        val selection=RecentHistorySelection.create(rows,listOf(1))
        assertThrows(IllegalArgumentException::class.java){RecentPeerHistory.remove(listOf(d)+rows,selection.expected,selection.indices)}
    }
    @Test fun duplicateLegacyDeletionRemovesOnlySelectedOrdinal(){
        val same=listOf(a,b,a)
        val selection=RecentHistorySelection.create(same,listOf(2))
        assertEquals(listOf(a,b),RecentPeerHistory.remove(same,selection.expected,selection.indices))
    }
    @Test fun selectionCopiesInputsAndRejectsBadIndices(){
        val live=rows.toMutableList();val indices=mutableListOf(0)
        val selection=RecentHistorySelection.create(live,indices)
        live.clear();indices.clear()
        assertEquals(rows,selection.expected);assertEquals(setOf(0),selection.indices)
        for(bad in listOf(emptyList(),listOf(0,0),listOf(-1),listOf(4))){
            assertThrows(IllegalArgumentException::class.java){RecentHistorySelection.create(rows,bad)}
        }
    }
    @Test fun oversizedHistoryRejected(){
        val tooMany=List(RecentPeerHistory.CAPACITY+1){a}
        assertThrows(IllegalArgumentException::class.java){RecentHistoryFilter().indices(tooMany)}
        assertThrows(IllegalArgumentException::class.java){RecentHistorySelection.create(tooMany,listOf(0))}
    }
}
