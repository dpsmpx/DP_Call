// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Collections

/** Filter only the bounded local recent journal; never query the protected archive. */
data class RecentHistoryFilter(
    val query:String="",
    val direction:Direction=Direction.ALL,
    val outcome:PeerHistoryOutcome?=null
){
    enum class Direction{ALL,INCOMING,OUTGOING}
    val active:Boolean get()=query.take(256).isNotBlank()||direction!=Direction.ALL||outcome!=null

    fun indices(rows:List<PeerHistoryEntry>,currentName:(PeerHistoryEntry)->String?={null}):List<Int>{
        require(rows.size<=RecentPeerHistory.CAPACITY)
        val q=query.take(256)
        return rows.indices.filter{index->
            val row=rows[index]
            (direction==Direction.ALL||(direction==Direction.INCOMING)==row.incoming)&&
                (outcome==null||outcome==row.outcome)&&
                (q.isBlank()||ContactDirectorySearch.matchesPeer(row.name+" "+currentName(row).orEmpty(),row.code,q))
        }
    }
}

/** Original ordinal identity matters even for identical legacy rows. */
class RecentHistorySelection<T> private constructor(
    val expected:List<T>,val indices:Set<Int>
){
    companion object{
        fun <T> create(expected:List<T>,indices:List<Int>):RecentHistorySelection<T>{
            require(expected.size<=RecentPeerHistory.CAPACITY)
            require(indices.isNotEmpty()&&indices.size==indices.toSet().size&&indices.all{it in expected.indices})
            return RecentHistorySelection(Collections.unmodifiableList(expected.toList()),
                Collections.unmodifiableSet(indices.toSet()))
        }
    }
}
