// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class HistoryContactScopeTest{
    private val code="A".repeat(52)
    private fun peer(value:String=code)=UnifiedHistoryRow.Peer(PeerHistoryEntry(value,"Same",true,PeerHistoryOutcome.ANSWERED,100,1),0)
    private fun system(number:String?)=UnifiedHistoryRow.System(SystemCallEntry(1,100,1,SystemCallKind.INCOMING,number),"Same",0)
    private val scope=HistoryContactScope.create(code,listOf("+79001","9002"))!!
    @Test fun exactSourceSpecificIdentifiers(){
        assertTrue(scope.matches(peer()))
        assertTrue(scope.matches(system("+79001")))
        assertTrue(scope.matches(system("9002")))
        assertFalse(scope.matches(system("79001")))
        assertFalse(scope.matches(system("9001")))
    }
    @Test fun peerCaseButNeverNameOrPrefix(){
        assertTrue(scope.matches(peer(code.lowercase())))
        assertFalse(scope.matches(peer("A".repeat(51))))
        assertFalse(scope.matches(peer("B".repeat(52))))
    }
    @Test fun hiddenNumberExcluded(){assertFalse(scope.matches(system(null)))}
    @Test fun malformedEmptyAndServiceScopeRejected(){
        assertNull(HistoryContactScope.create(null,emptyList()))
        assertNull(HistoryContactScope.create("bad",listOf("9001")))
        assertNull(HistoryContactScope.create(null,listOf("*100#")))
        assertNull(HistoryContactScope.create(null,listOf("90-01")))
    }
    @Test fun independentSources(){
        assertFalse(HistoryContactScope.create(code,emptyList())!!.matches(system("9002")))
        assertFalse(HistoryContactScope.create(null,listOf("9002"))!!.matches(peer()))
    }
    @Test fun filterIntersectsScopeAndQuery(){
        val timeline=UnifiedCallHistory(listOf(system("9002").entry,system("9999").entry.copy(providerId=2)),
            listOf(peer().entry),SystemHistoryDirectory(),emptyMap())
        assertEquals(2,timeline.filter(scope=scope).size)
        assertEquals(1,timeline.filter(source=HistorySource.SYSTEM,scope=scope).size)
        assertTrue(timeline.filter(query="9999",scope=scope).isEmpty())
    }
    @Test fun tokenOneUse(){
        val h=HistoryScopeHandoff{10}
        val token=h.issue(scope)
        assertSame(scope,h.take(token));assertNull(h.take(token))
    }
    @Test fun wrongTokenDoesNotConsume(){
        val h=HistoryScopeHandoff{10}
        val token=h.issue(scope)
        assertNull(h.take("wrong"));assertSame(scope,h.take(token))
    }
    @Test fun expiryAndClockRollback(){
        var now=100L
        val h=HistoryScopeHandoff{now}
        val token=h.issue(scope)
        now+=30_001
        assertNull(h.take(token))
        val next=h.issue(scope)
        now--
        assertNull(h.take(next))
    }
    @Test fun replacementAndRevocation(){
        val h=HistoryScopeHandoff{10}
        val first=h.issue(scope)
        val next=h.issue(scope)
        assertNull(h.take(first))
        h.revoke(first);assertSame(scope,h.take(next))
        val third=h.issue(scope);h.revoke(third);assertNull(h.take(third))
    }
}
