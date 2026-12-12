// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class CommunicationStatisticsTest{
    private val zone=ZoneId.of("Europe/Amsterdam")
    private val now=Instant.parse("2026-03-30T12:00:00Z")
    private val time=now.minusSeconds(3600).toEpochMilli()
    private fun peer(index:Int=0,code:String="CODE",name:String="Alice",incoming:Boolean=true,
        outcome:PeerHistoryOutcome=PeerHistoryOutcome.ANSWERED,at:Long=time,seconds:Long=7)=
        UnifiedHistoryRow.Peer(PeerHistoryEntry(code,name,incoming,outcome,at,seconds),index)
    private fun system(id:Long=1,number:String?="9001",kind:SystemCallKind=SystemCallKind.INCOMING,at:Long=time,
        seconds:Long=5,links:Int=0)=UnifiedHistoryRow.System(SystemCallEntry(id,at,seconds,kind,number),"Alice",links)
    private fun stats(vararg rows:UnifiedHistoryRow,period:CommunicationPeriod=CommunicationPeriod.ALL)=
        CommunicationStats.calculate(rows.toList(),period,now,zone)
    @Test fun sourceCountsAndReportedDurationSeparate(){
        val result=stats(peer(),system())
        assertEquals(2,result.events);assertEquals(7L,result.peer.reportedSeconds);assertEquals(5L,result.system.reportedSeconds)
        assertEquals(1,result.peer.incoming);assertEquals(1,result.system.incoming)
    }
    @Test fun directionDoesNotGuessSystemSpecialKinds(){
        val result=stats(peer(incoming=false,outcome=PeerHistoryOutcome.NOT_CONNECTED),system(kind=SystemCallKind.MISSED),system(2,kind=SystemCallKind.OUTGOING))
        assertEquals(1,result.peer.outgoing);assertEquals(1,result.system.directionUnknown);assertEquals(1,result.system.outgoing)
        assertEquals(1,result.outcomes[HistoryType.MISSED]);assertEquals(1,result.outcomes[HistoryType.NOT_CONNECTED])
    }
    @Test fun exactIdentifiersStaySeparateAndHiddenNotGrouped(){
        val result=stats(peer(code="9001"),system(),system(2,number=null),system(3,number=null))
        assertEquals(2,result.identifierCount);assertEquals(2,result.hiddenIdentifiers)
        assertEquals(setOf(HistorySource.SYSTEM,HistorySource.P2P),result.identifiers.map{it.source}.toSet())
    }
    @Test fun caseFoldPeerAndConflictingNamesNotAttributed(){
        val result=stats(peer(code="code"),peer(1,code="CODE",name="Other"))
        assertEquals(1,result.identifierCount);assertEquals(2,result.identifiers.single().events)
        assertNull(result.identifiers.single().name)
    }
    @Test fun calendarPeriodHandlesDstBoundary(){
        val lower=now.atZone(zone).toLocalDate().minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
        val result=stats(peer(at=lower),peer(1,at=lower-1),peer(2,at=now.toEpochMilli()),period=CommunicationPeriod.DAYS_7)
        assertEquals(2,result.events);assertEquals(1,result.outsidePeriod)
    }
    @Test fun futureAndInvalidExcluded(){
        val result=stats(peer(at=0),peer(1,at=now.toEpochMilli()+1),peer(2))
        assertEquals(1,result.events);assertEquals(2,result.invalidTime)
    }
    @Test fun localHourAndWeekday(){
        val result=stats(peer())
        assertEquals(1,result.hours[13]);assertEquals(1,result.weekdays[0])
        assertEquals(1,result.hours.sum());assertEquals(1,result.weekdays.sum())
    }
    @Test fun recordedEventCountNotNumberOfAudioFiles(){
        val result=stats(system(links=3),system(2,links=0))
        assertEquals(1,result.system.withRecordings)
    }
    @Test fun durationOverflowSaturates(){
        val result=stats(peer(seconds=Long.MAX_VALUE),peer(1,seconds=1))
        assertEquals(Long.MAX_VALUE,result.peer.reportedSeconds);assertTrue(result.durationSaturated)
    }
    @Test fun boundedTopAndEmpty(){
        val rows=(1..15).map{peer(it,code="CODE"+it)}
        val result=CommunicationStats.calculate(rows,CommunicationPeriod.ALL,now,zone)
        assertEquals(15,result.identifierCount);assertEquals(10,result.identifiers.size)
        assertEquals(0,stats().events);assertEquals(0,stats().hours.sum())
    }
    @Test fun exactScopeAndExistingFiltersAreRespected(){
        val code="A".repeat(52)
        val timeline=UnifiedCallHistory(listOf(system().entry,system(2,number="90012").entry),
            listOf(peer(code=code).entry,peer(1,code="B".repeat(52)).entry),SystemHistoryDirectory(),emptyMap())
        val scope=requireNotNull(HistoryContactScope.create(code,listOf("9001")))
        val result=CommunicationStats.calculate(timeline.filter(scope=scope),CommunicationPeriod.ALL,now,zone)
        assertEquals(2,result.events);assertEquals(1,result.peer.events);assertEquals(1,result.system.events)
    }
}
