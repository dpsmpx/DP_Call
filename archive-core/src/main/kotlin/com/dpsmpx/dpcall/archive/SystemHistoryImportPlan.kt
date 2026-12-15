// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Collections

/** Frozen exact payloads, not just provider keys. No mutation of the source log. */
class SystemHistoryImportPlan private constructor(
    val expected:List<SystemCallEntry>,
    private val preview:List<SystemCallEntry>,
    val selected:List<SystemCallEntry>,
    val added:Int
){
    val existingCount:Int get()=selected.size-added
    fun matchesPreview(rows:List<SystemCallEntry>):Boolean=preview==rows
    fun validateArchive(rows:List<SystemCallEntry>){
        require(rows==expected){"Archive history changed"}
    }
    fun validateSource(rows:List<SystemCallEntry>){
        val byKey=index(rows,SystemCallHistory.MAX_SCAN)
        require(selected.all{byKey[SystemCallHistory.key(it)]==it}){"System call history changed"}
    }
    companion object{
        private fun index(rows:List<SystemCallEntry>,max:Int):Map<SystemCallKey,SystemCallEntry>{
            require(rows.size<=max)
            val result=rows.associateBy(SystemCallHistory::key)
            require(result.size==rows.size){"Duplicate system history key"}
            return result
        }
        fun create(existing:List<SystemCallEntry>,preview:List<SystemCallEntry>,selected:List<SystemCallEntry>):SystemHistoryImportPlan{
            val saved=index(existing,SystemCallHistory.MAX_ENTRIES)
            val known=index(preview,SystemCallHistory.MAX_SCAN)
            val chosen=index(selected,SystemCallHistory.MAX_SCAN)
            require(chosen.isNotEmpty()&&chosen.all{(key,row)->known[key]==row}){"Invalid selected history"}
            // Canonical scan order, not caller order; existing archived rows never replaced.
            val frozen=preview.filter{SystemCallHistory.key(it) in chosen}
            val added=chosen.keys.count{it !in saved}
            require(existing.size+added<=SystemCallHistory.MAX_ENTRIES){"System history capacity"}
            return SystemHistoryImportPlan(Collections.unmodifiableList(existing.toList()),
                Collections.unmodifiableList(preview.toList()),Collections.unmodifiableList(frozen),added)
        }
        fun createOrNull(existing:List<SystemCallEntry>,preview:List<SystemCallEntry>,selected:List<SystemCallEntry>):SystemHistoryImportPlan?=
            try{create(existing,preview,selected)}catch(_:IllegalArgumentException){null}
    }
}
