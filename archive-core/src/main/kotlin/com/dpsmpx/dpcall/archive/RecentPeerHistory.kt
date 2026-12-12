// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Recent journal policy. Keep insertion order, never infer identity by time/name.
 * The storage adapter performs compare-and-write in one transaction. */
object RecentPeerHistory{
    const val CAPACITY=ArchivedPeerHistory.MAX_RECENT
    fun <T> append(current:List<T>,entry:T):List<T>{
        require(current.size<=CAPACITY){"Invalid recent history capacity"}
        return (listOf(entry)+current).take(CAPACITY)
    }
    fun <T> remove(current:List<T>,expected:List<T>,indices:Set<Int>):List<T>{
        require(current.size<=CAPACITY&&current==expected){"Recent history changed"}
        require(indices.isNotEmpty()&&indices.all{it in current.indices}){"Invalid selection"}
        return current.filterIndexed{index,_->index !in indices}
    }
    /** Snapshot-local keys stay unique even for identical legacy rows. */
    fun <T> keys(rows:List<T>,id:(T)->String?):List<String>{
        require(rows.size<=CAPACITY)
        val counts=rows.mapNotNull(id).groupingBy{it}.eachCount()
        return rows.mapIndexed{index,row->
            val value=id(row)
            if(value!=null&&counts[value]==1)"event:$value" else "ordinal:$index"
        }
    }
}
