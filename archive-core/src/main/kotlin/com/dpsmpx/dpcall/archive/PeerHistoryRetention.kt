// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Selection-only retention policy. No clock-driven destructive write. */
object PeerHistoryRetention{
    val DAY_OPTIONS=listOf(30,90,365)
    fun olderThan(rows:List<PeerHistoryEntry>,days:Int,nowMs:Long):Set<Int>{
        require(days in DAY_OPTIONS&&nowMs>0)
        require(rows.size<=ArchivedPeerHistory.MAX_ENTRIES)
        val cutoff=nowMs-days*86_400_000L
        return rows.indices.filterTo(LinkedHashSet()){rows[it].startedAtMs<cutoff}
    }
    /** Ordinals are valid only against the entire confirmed immutable snapshot.
     * Identical legacy rows can be removed one at a time without guessing identity. */
    fun remove(current:List<PeerHistoryEntry>,expected:List<PeerHistoryEntry>,indices:Set<Int>,
               guard:()->Unit={}):List<PeerHistoryEntry>{
        guard()
        require(current==expected){"Protected history changed"}
        ArchivedPeerHistory.validate(current,ArchivedPeerHistory.MAX_ENTRIES,guard)
        require(indices.isNotEmpty()&&indices.all{it in current.indices}){"Invalid selection"}
        return current.filterIndexed{index,_->guard();index !in indices}.also{guard()}
    }
}
