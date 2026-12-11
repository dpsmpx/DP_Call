// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

enum class PhoneContactSource { DEVICE, GOOGLE, OTHER_ACCOUNT, SIM, UNKNOWN }

data class PhoneContactCandidate(val name:String,val number:String,val source:PhoneContactSource,val simSlot:Int?=null)

object PhoneContactImport {
    const val MAX_CONTACTS=20_000
    /** Exact dialable number only; never guess country prefixes or execute MMI/USSD. */
    fun normalize(candidate:PhoneContactCandidate):PhoneContactCandidate? {
        val n=DialInput.parse(candidate.number)?.takeIf{it.kind==DialInput.Kind.NUMBER}?.value ?: return null
        val name=candidate.name.filterNot{it.isISOControl()}.trim().take(256).ifBlank{n}
        return candidate.copy(name=name,number=n,simSlot=candidate.simSlot?.takeIf{it>=0 && candidate.source==PhoneContactSource.SIM})
    }
    /** Existing local names and source provenance win. Never merge by name. */
    fun merge(existing:List<PhoneContactCandidate>,incoming:List<PhoneContactCandidate>):List<PhoneContactCandidate>{
        require(existing.size<=MAX_CONTACTS && incoming.size<=MAX_CONTACTS)
        val known=existing.mapTo(HashSet()){it.number}
        val added=incoming.mapNotNull(::normalize).filter{known.add(it.number)}
        require(existing.size+added.size<=MAX_CONTACTS){"Phonebook capacity exceeded"}
        return existing+added
    }
    fun source(accountType:String?):PhoneContactSource=when(accountType){
        null,""->PhoneContactSource.DEVICE
        "com.google"->PhoneContactSource.GOOGLE
        else->PhoneContactSource.OTHER_ACCOUNT
    }
}
