// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale

/** Ephemeral view only: no name persistence, suffix guesses, P2P matching or dialing. */
class SystemHistoryDirectory(contacts:List<PhoneContactCandidate> = emptyList()){
    private val names:Map<String,String> = contacts.mapNotNull(PhoneContactImport::normalize)
        .groupBy{it.number}.mapNotNull{(number,rows)->
            rows.singleOrNull()?.name?.takeIf{it!=number}?.let{number to it}
        }.toMap()
    fun name(row:SystemCallEntry):String?=row.number?.let(names::get)
    private fun fold(text:String)=text.lowercase(Locale.ROOT).replace('ё','е')
    fun filter(rows:List<SystemCallEntry>,query:String,kind:SystemCallKind?=null,
               privateOnly:Boolean=false,linkedOnly:Boolean=false,
               links:Map<SystemCallKey,Int> = emptyMap()):List<SystemCallEntry>{
        val terms=fold(query.take(80)).trim().split(Regex("\\s+")).filter{it.isNotEmpty()}
        return rows.filter{row->
            (kind==null||row.kind==kind) && (!privateOnly||row.number==null) &&
                (!linkedOnly||(links[SystemCallHistory.key(row)]?:0)>0) &&
                (SystemCallHistory.matches(row,query) ||
                    (terms.isNotEmpty()&&name(row)?.let{n->val value=fold(n);terms.all{it in value}}==true))
        }
    }
    companion object{
        fun linkCounts(links:List<CallRecordingAssociation>):Map<SystemCallKey,Int> =
            links.groupingBy{it.callKey}.eachCount()
    }
}
