// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Locale

/** Ephemeral index of explicitly imported phone numbers. No provider or dialing access. */
class DialContactIndex(rows:List<PhoneContactCandidate>){
    private data class Entry(val contact:PhoneContactCandidate,val digits:String,val words:List<String>,val joined:String)
    companion object{
        const val MAX_RESULTS=6
        private val latin=listOf("ABC","DEF","GHI","JKL","MNO","PQRS","TUV","WXYZ")
        private val cyrillic=listOf("АБВГ","ДЕЁЖЗ","ИЙКЛ","МНОП","РСТУ","ФХЦЧ","ШЩЪЫ","ЬЭЮЯ")
        fun keyLetters(key:Char,russian:Boolean):String=
            (if(russian)cyrillic else latin).getOrNull(key-'2').orEmpty()
        private val letters=buildMap<Char,Char>{
            for(key in '2'..'9')for(c in keyLetters(key,false)+keyLetters(key,true))put(c,key)
        }
        private fun words(name:String):List<String>{
            val mapped=buildString{
                for(c in name.take(256).uppercase(Locale.ROOT))append(letters[c]?:' ')
            }
            return mapped.split(' ').filter{it.isNotEmpty()}
        }
    }
    private val entries:List<Entry>
    init{
        require(rows.size<=PhoneContactImport.MAX_CONTACTS)
        entries=rows.mapNotNull(PhoneContactImport::normalize).distinctBy{it.number}
            .sortedWith(compareBy<PhoneContactCandidate>({!it.favorite},{it.name.lowercase(Locale.ROOT).replace('ё','е')},{it.number}))
            .map{row->
                val words=words(row.name)
                Entry(row,row.number.filter{it in '0'..'9'},words,words.joinToString(""))
            }
    }
    private val uniqueLinks=rows.groupBy{it.number}.mapNotNull{(number,matches)->
        matches.singleOrNull()?.peerLink?.takeIf{it.valid()}?.let{number to it}
    }.toMap()
    fun exactPeer(raw:String):PhonePeerLink?=
        DialInput.parse(raw)?.takeIf{it.kind==DialInput.Kind.NUMBER}?.value?.let(uniqueLinks::get)
    val shortcuts:List<PhoneContactCandidate> = PhoneContactShortcuts.assigned(entries.map{it.contact})
    fun shortcut(key:Char):PhoneContactCandidate? =
        if(key in '2'..'9')shortcuts.singleOrNull{it.speedSlot==key-'0'}else null
    val favorites:List<PhoneContactCandidate> = entries.asSequence().map{it.contact}.filter{it.favorite}.take(MAX_RESULTS).toList()
    /** Exact number, number prefix, whole-name prefix, word prefix, number substring.
     * Formatted/+ input searches numbers only. No matches for service codes or single digits. */
    fun search(raw:String,limit:Int=MAX_RESULTS):List<PhoneContactCandidate>{
        require(limit in 1..MAX_RESULTS)
        val parsed=DialInput.parse(raw)?.takeIf{it.kind==DialInput.Kind.NUMBER}?:return emptyList()
        val digits=parsed.value.removePrefix("+")
        if(digits.length<2)return emptyList()
        val nameAllowed=raw.all{it in '0'..'9'}
        val international=parsed.value.startsWith("+")
        val buckets=List(5){ArrayList<PhoneContactCandidate>(limit)}
        for(entry in entries){
            if(international&&!entry.contact.number.startsWith("+"))continue
            val rank=when{
                entry.digits==digits->0
                entry.digits.startsWith(digits)->1
                nameAllowed&&entry.joined.startsWith(digits)->2
                nameAllowed&&entry.words.any{it.startsWith(digits)}->3
                !international&&entry.digits.contains(digits)->4
                else->continue
            }
            if(buckets[rank].size<limit)buckets[rank].add(entry.contact)
        }
        return buckets.flatten().take(limit)
    }
}
