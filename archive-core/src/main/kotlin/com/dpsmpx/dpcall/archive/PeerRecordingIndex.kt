// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

/** Match only authenticated pending-journal provenance and IDs captured by call owner.
 * Never trust file names, timestamps, contact names, hashes alone or ambiguous IDs. */
class PeerRecordingIndex(peers:List<PeerHistoryEntry>,records:List<ArchiveRecording>){
    private fun ids(entry:PeerHistoryEntry):Set<UUID> =
        entry.journalIds.mapNotNull{value->
            runCatching{UUID.fromString(value)}.getOrNull()?.takeIf{it.toString()==value}
        }.toSet()
    private val byEvent:Map<PeerHistoryEntry,List<ArchiveRecording>>
    init{
        // A malformed oversized ownership claim cannot be safely ignored.
        byEvent=if(peers.size>ArchivedPeerHistory.MAX_VIEW||peers.any{it.journalIds.size>64})emptyMap() else{
            val claims=peers.map{it to ids(it)}
            val counts=claims.flatMap{it.second}.groupingBy{it}.eachCount()
            val byJournal=records.filter{it.p2pOrigin!=null}.groupBy{it.p2pOrigin!!.journalId}
            claims.filter{it.first.outcome==PeerHistoryOutcome.ANSWERED}.associate{(entry,ids)->
                entry to ids.filter{counts[it]==1}.flatMap{journal->
                    byJournal[journal].orEmpty().groupBy{it.p2pOrigin!!.direction}.values.mapNotNull{it.singleOrNull()}
                }.sortedWith(compareBy({it.importedAtMs},{it.id.toString()}))
            }
        }
    }
    fun recordings(entry:PeerHistoryEntry):List<ArchiveRecording> = byEvent[entry].orEmpty()
    fun hasRecordings(entry:PeerHistoryEntry):Boolean=byEvent[entry]?.isNotEmpty()==true
}
