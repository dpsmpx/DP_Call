// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** In-memory projection. The underlying journals retain independent provenance and keys. */
enum class HistorySource { ALL, P2P, SYSTEM }
enum class HistoryType { ALL, INCOMING, OUTGOING, MISSED, REJECTED, NOT_CONNECTED, BLOCKED, ELSEWHERE, OTHER }
enum class PeerHistoryOutcome { ANSWERED, MISSED, DECLINED, NOT_CONNECTED }
data class PeerHistoryEntry(val code:String,val name:String,val incoming:Boolean,val outcome:PeerHistoryOutcome,
                            val startedAtMs:Long,val durationSec:Long,val journalIds:List<String> = emptyList(),val eventId:String?=null)
sealed class UnifiedHistoryRow{
    abstract val startedAtMs:Long
    abstract val key:String
    data class System(val entry:SystemCallEntry,val name:String?,val links:Int):UnifiedHistoryRow(){
        override val startedAtMs=entry.startedAtMs
        override val key="system:${entry.providerId}:${entry.startedAtMs}"
    }
    data class Peer(val entry:PeerHistoryEntry,val ordinal:Int):UnifiedHistoryRow(){
        override val startedAtMs=entry.startedAtMs
        // Preserve even identical events: no inferred deduplication.
        override val key="peer:$ordinal"
    }
}
class UnifiedCallHistory(system:List<SystemCallEntry>,peer:List<PeerHistoryEntry>,
                         private val directory:SystemHistoryDirectory,
                         links:Map<SystemCallKey,Int>,private val peerRecordings:PeerRecordingIndex?=null){
    private val rows:List<UnifiedHistoryRow>
    init{
        require(system.size<=SystemCallHistory.MAX_ENTRIES&&peer.size<=ArchivedPeerHistory.MAX_VIEW)
        rows=(system.distinctBy(SystemCallHistory::key).map{
            UnifiedHistoryRow.System(it,directory.name(it),links[SystemCallHistory.key(it)]?:0)
        }+peer.mapIndexed{index,entry->UnifiedHistoryRow.Peer(entry,index)})
            .sortedWith(compareByDescending<UnifiedHistoryRow>{it.startedAtMs}.thenBy{it.key})
    }
    fun filter(source:HistorySource=HistorySource.ALL,type:HistoryType=HistoryType.ALL,
               query:String="",linkedOnly:Boolean=false,scope:HistoryContactScope?=null):List<UnifiedHistoryRow>{
        val q=query.take(80)
        val systemMatches=if(source==HistorySource.P2P)emptySet() else directory.filter(
            rows.mapNotNull{(it as? UnifiedHistoryRow.System)?.entry},q
        ).mapTo(HashSet(),SystemCallHistory::key)
        return rows.filter{row->(scope==null||scope.matches(row))&&when(row){
            is UnifiedHistoryRow.System->source!=HistorySource.P2P&&(!linkedOnly||row.links>0)&&
                (type==HistoryType.ALL||type==systemType(row.entry.kind))&&
                SystemCallHistory.key(row.entry) in systemMatches
            is UnifiedHistoryRow.Peer->source!=HistorySource.SYSTEM&&(!linkedOnly||peerRecordings?.hasRecordings(row.entry)==true)&&
                (type==HistoryType.ALL||type==peerType(row.entry))&&
                ContactDirectorySearch.matchesPeer(row.entry.name,row.entry.code,q)
        }}
    }
    companion object{
        internal fun systemType(kind:SystemCallKind)=when(kind){
            SystemCallKind.INCOMING->HistoryType.INCOMING
            SystemCallKind.OUTGOING->HistoryType.OUTGOING
            SystemCallKind.MISSED->HistoryType.MISSED
            SystemCallKind.REJECTED->HistoryType.REJECTED
            SystemCallKind.BLOCKED->HistoryType.BLOCKED
            SystemCallKind.ANSWERED_ELSEWHERE->HistoryType.ELSEWHERE
            SystemCallKind.OTHER->HistoryType.OTHER
        }
        internal fun peerType(entry:PeerHistoryEntry)=when(entry.outcome){
            PeerHistoryOutcome.ANSWERED->if(entry.incoming)HistoryType.INCOMING else HistoryType.OUTGOING
            PeerHistoryOutcome.MISSED->HistoryType.MISSED
            PeerHistoryOutcome.DECLINED->HistoryType.REJECTED
            PeerHistoryOutcome.NOT_CONNECTED->HistoryType.NOT_CONNECTED
        }
    }
}
