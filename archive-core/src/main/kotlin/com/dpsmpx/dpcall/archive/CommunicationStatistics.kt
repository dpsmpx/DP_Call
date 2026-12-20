// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.time.Instant
import java.time.ZoneId
import java.util.Locale

enum class CommunicationPeriod(val days:Int){ALL(0),DAYS_7(7),DAYS_30(30),DAYS_90(90)}
data class CommunicationSourceStats(val events:Int,val reportedSeconds:Long,val incoming:Int,val outgoing:Int,
    val directionUnknown:Int,val withRecordings:Int)
data class CommunicationIdentifier(val source:HistorySource,val identifier:String,val name:String?,val events:Int)
data class CommunicationStatistics(val events:Int,val peer:CommunicationSourceStats,val system:CommunicationSourceStats,
    val outcomes:Map<HistoryType,Int>,val hours:List<Int>,val weekdays:List<Int>,val identifiers:List<CommunicationIdentifier>,
    val identifierCount:Int,val hiddenIdentifiers:Int,val outsidePeriod:Int,val invalidTime:Int,val durationSaturated:Boolean)

/** One local calendar window shared by the totals and the explicit topic request. */
class CommunicationWindow internal constructor(
    val rows: List<UnifiedHistoryRow>, val zone: ZoneId, val outsidePeriod: Int, val invalidTime: Int
)

object CommunicationStats{
    const val TOP_IDENTIFIERS=10
    private data class IdentifierKey(val source:HistorySource,val identifier:String)
    private data class IdentifierCount(var events:Int,var name:String?)
    private class Counts{
        var events=0;var seconds=0L;var incoming=0;var outgoing=0;var unknown=0;var linked=0
        fun result()=CommunicationSourceStats(events,seconds,incoming,outgoing,unknown,linked)
    }
    /** Counts recorded events, not unique real calls or verified conversations.
     * System source is not proof of SIM; durations are journal-reported only.
     * Periods are local calendar days including today, through the supplied now. */
    fun select(rows: List<UnifiedHistoryRow>, period: CommunicationPeriod, now: Instant, zone: ZoneId,
               guard: () -> Unit = {}): CommunicationWindow {
        guard()
        require(rows.size <= SystemCallHistory.MAX_ENTRIES + ArchivedPeerHistory.MAX_VIEW)
        val lower = if (period.days == 0) null else now.atZone(zone).toLocalDate()
            .minusDays((period.days - 1).toLong()).atStartOfDay(zone).toInstant()
        var invalid = 0
        var excluded = 0
        val selected = rows.filter { row ->
            guard()
            val instant = Instant.ofEpochMilli(row.startedAtMs)
            when {
                row.startedAtMs <= 0 || instant > now -> { invalid++; false }
                lower != null && instant < lower -> { excluded++; false }
                else -> true
            }
        }
        guard()
        return CommunicationWindow(selected, zone, excluded, invalid)
    }

    fun calculate(rows:List<UnifiedHistoryRow>,period:CommunicationPeriod,now:Instant,zone:ZoneId,
        peerRecordings:PeerRecordingIndex?=null,guard:()->Unit={}):CommunicationStatistics =
        calculate(select(rows,period,now,zone,guard),peerRecordings,guard)

    fun calculate(window:CommunicationWindow,peerRecordings:PeerRecordingIndex?=null,
        guard:()->Unit={}):CommunicationStatistics{
        guard()
        val p=Counts();val s=Counts()
        val outcomes=linkedMapOf<HistoryType,Int>()
        val hours=IntArray(24);val weekdays=IntArray(7)
        val identifiers=HashMap<IdentifierKey,IdentifierCount>()
        var hidden=0;var saturated=false
        fun addDuration(counts:Counts,seconds:Long){
            if(seconds<0)return
            if(seconds>Long.MAX_VALUE-counts.seconds){counts.seconds=Long.MAX_VALUE;saturated=true}
            else counts.seconds+=seconds
        }
        fun identity(source:HistorySource,id:String?,name:String?){
            if(id.isNullOrBlank()){hidden++;return}
            val key=IdentifierKey(source,id)
            val previous=identifiers[key]
            if(previous==null)identifiers[key]=IdentifierCount(1,name?.takeIf{it.isNotBlank()})
            else{
                previous.events++
                // Never assign one historical name when snapshot labels disagree.
                if(previous.name!=name)previous.name=null
            }
        }
        for(row in window.rows){
            guard()
            val time=Instant.ofEpochMilli(row.startedAtMs).atZone(window.zone)
            hours[time.hour]++;weekdays[time.dayOfWeek.value-1]++
            val type=when(row){
                is UnifiedHistoryRow.Peer->{
                    val entry=row.entry;p.events++
                    addDuration(p,entry.durationSec)
                    if(entry.incoming)p.incoming++ else p.outgoing++
                    if(peerRecordings?.hasRecordings(entry)==true)p.linked++
                    identity(HistorySource.P2P,entry.code.uppercase(Locale.ROOT),entry.name)
                    UnifiedCallHistory.peerType(entry)
                }
                is UnifiedHistoryRow.System->{
                    val entry=row.entry;s.events++
                    addDuration(s,entry.durationSec)
                    when(entry.kind){
                        SystemCallKind.INCOMING->s.incoming++
                        SystemCallKind.OUTGOING->s.outgoing++
                        else->s.unknown++
                    }
                    if(row.links>0)s.linked++
                    identity(HistorySource.SYSTEM,entry.number,row.name)
                    UnifiedCallHistory.systemType(entry.kind)
                }
            }
            outcomes[type]=(outcomes[type]?:0)+1
        }
        val top=identifiers.entries.sortedWith(compareByDescending<Map.Entry<IdentifierKey,IdentifierCount>>{it.value.events}
            .thenBy{it.key.source.name}.thenBy{it.key.identifier}).take(TOP_IDENTIFIERS).map{
                CommunicationIdentifier(it.key.source,it.key.identifier,it.value.name,it.value.events)
            }
        guard()
        return CommunicationStatistics(p.events+s.events,p.result(),s.result(),outcomes,hours.toList(),weekdays.toList(),
            top,identifiers.size,hidden,window.outsidePeriod,window.invalidTime,saturated)
    }
}
