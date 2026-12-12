// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

enum class PhoneContactSource { DEVICE, GOOGLE, OTHER_ACCOUNT, SIM, UNKNOWN, VCF, MANUAL }

data class PhoneContactCandidate(val name:String,val number:String,val source:PhoneContactSource,val simSlot:Int?=null,val groupId:String?=null,val favorite:Boolean=false,val speedSlot:Int?=null,val peerLink:PhonePeerLink?=null)

object PhoneContactImport {
    const val MAX_CONTACTS=20_000
    /** Exact dialable number only; never guess country prefixes or execute MMI/USSD. */
    fun normalize(candidate:PhoneContactCandidate):PhoneContactCandidate? {
        val n=DialInput.parse(candidate.number)?.takeIf{it.kind==DialInput.Kind.NUMBER}?.value ?: return null
        val name=candidate.name.filterNot{it.isISOControl()}.trim().take(256).ifBlank{n}
        val group=candidate.groupId?.let{value->
            runCatching{java.util.UUID.fromString(value)}.getOrNull()?.takeIf{it.toString()==value}?.toString()
        }
        return candidate.copy(name=name,number=n,simSlot=candidate.simSlot?.takeIf{it>=0 && candidate.source==PhoneContactSource.SIM},groupId=group,speedSlot=candidate.speedSlot?.takeIf{it in 2..9})
    }
    /** Existing local names and source provenance win. Never merge by name. */
    fun merge(existing:List<PhoneContactCandidate>,incoming:List<PhoneContactCandidate>):List<PhoneContactCandidate>{
        require(existing.size<=MAX_CONTACTS && incoming.size<=MAX_CONTACTS)
        val known=existing.mapTo(HashSet()){it.number}
        val added=incoming.mapNotNull(::normalize).map{it.copy(favorite=false,speedSlot=null,peerLink=null)}.filter{known.add(it.number)}
        require(existing.size+added.size<=MAX_CONTACTS){"Phonebook capacity exceeded"}
        return existing+added
    }
    /** Edit one exact normalized number, preserving provenance. Never overwrite another row. */
    fun edit(existing:List<PhoneContactCandidate>,oldNumber:String?,name:String,number:String):List<PhoneContactCandidate>{
        val old=oldNumber?.let{n->existing.singleOrNull{it.number==n} ?: throw IllegalArgumentException("Contact changed")}
        val next=normalize((old ?: PhoneContactCandidate(name,number,PhoneContactSource.MANUAL)).copy(name=name,number=number))
            ?: throw IllegalArgumentException("Invalid phone number")
        require(existing.none{it.number==next.number && it.number!=oldNumber}){"Duplicate phone number"}
        if(old==null){require(existing.size<MAX_CONTACTS);return existing+next}
        return existing.map{if(it.number==oldNumber) {
            if(next.number==oldNumber)next else next.copy(favorite=false,speedSlot=null,peerLink=null)
        } else it}
    }
    fun remove(existing:List<PhoneContactCandidate>,number:String):List<PhoneContactCandidate>{
        require(existing.any{it.number==number}){"Contact changed"}
        return existing.filterNot{it.number==number}
    }
    data class Group(val key:String,val rows:List<PhoneContactCandidate>)
    /** Group only explicitly linked numbers, never name collisions. */
    fun groups(rows:List<PhoneContactCandidate>):List<Group> =
        rows.groupBy{it.groupId?.let{g->"g:$g"} ?: "n:${it.source}:${it.simSlot}:${it.number}"}
            .map{Group(it.key,it.value)}

    fun addNumber(existing:List<PhoneContactCandidate>,anchorNumber:String,number:String):List<PhoneContactCandidate>{
        val anchor=existing.singleOrNull{it.number==anchorNumber}?:throw IllegalArgumentException("Contact changed")
        val group=anchor.groupId?:java.util.UUID.randomUUID().toString()
        val updated=existing.map{if(it.number==anchorNumber)it.copy(groupId=group) else it}
        val new=normalize(PhoneContactCandidate(anchor.name,number,PhoneContactSource.MANUAL,groupId=group))
            ?:throw IllegalArgumentException("Invalid phone number")
        require(updated.size<MAX_CONTACTS && updated.none{it.number==new.number})
        return updated+new
    }
    fun source(accountType:String?):PhoneContactSource=when(accountType){
        null,""->PhoneContactSource.DEVICE
        "com.google"->PhoneContactSource.GOOGLE
        else->PhoneContactSource.OTHER_ACCOUNT
    }
}
