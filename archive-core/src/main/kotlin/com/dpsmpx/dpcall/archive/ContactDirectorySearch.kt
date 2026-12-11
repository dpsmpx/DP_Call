// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale

/** Shared search for the two local directories. No identity association or dialing. */
object ContactDirectorySearch {
    enum class Filter { ALL, P2P, PHONE }
    private fun fold(text:String)=text.lowercase(Locale.ROOT).replace('ё','е')
    private fun terms(query:String)=fold(query.take(256)).trim().split(Regex("\\s+")).filter{it.isNotEmpty()}
    private fun numberQuery(query:String):String? {
        val q=query.trim()
        if(q.isEmpty() || q.any{it !in "0123456789+ ()-.\u00a0"})return null
        return q.filter{it in '0'..'9'}.takeIf{it.isNotEmpty()}
    }
    fun matchesPeer(name:String,code:String,query:String):Boolean {
        val fields=fold("$name $code")
        return terms(query).all{it in fields}
    }
    fun matchesPhone(row:PhoneContactCandidate,query:String):Boolean {
        val fields=fold("${row.name} ${row.number}")
        val digits=numberQuery(query)
        if(digits!=null && row.number.filter{it in '0'..'9'}.contains(digits))return true
        return terms(query).all{it in fields}
    }
    /** Search within all numbers of a group; display matching groups intact. */
    fun phoneGroups(rows:List<PhoneContactCandidate>,query:String):List<PhoneContactImport.Group> =
        PhoneContactImport.groups(rows).filter{group->group.rows.any{matchesPhone(it,query)}}
            .sortedWith(compareBy({fold(it.rows.first().name)},{it.key}))
}
