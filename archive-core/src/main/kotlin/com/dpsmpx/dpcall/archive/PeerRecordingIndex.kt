// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

/** Match only authenticated pending-journal provenance and IDs captured by call owner.
 * Never trust file names, timestamps, contact names, hashes alone or ambiguous IDs. */
class PeerRecordingIndex(peers:List<PeerHistoryEntry>,records:List<ArchiveRecording>){
    private fun ids(entry:PeerHistoryEntry):Set<UUID>{
        if(entry.outcome!=PeerHistoryOutcome.ANSWERED||entry.journalIds.size>64)return emptySet()
        return entry.journalIds.mapNotNull{value->
            runCatching{UUID.fromString(value)}.getOrNull()?.takeIf{it.toString()==value}
        }.toSet()
    }
    private val counts=peers.flatMap{ids(it)}.groupingBy{it}.eachCount()
    private val byJournal=records.filter{it.p2pOrigin!=null}.groupBy{it.p2pOrigin!!.journalId}
    fun recordings(entry:PeerHistoryEntry):List<ArchiveRecording> =
        ids(entry).filter{counts[it]==1}.flatMap{journal->
            byJournal[journal].orEmpty().groupBy{it.p2pOrigin!!.direction}.values.mapNotNull{it.singleOrNull()}
        }.sortedWith(compareBy({it.importedAtMs},{it.id.toString()}))
}
