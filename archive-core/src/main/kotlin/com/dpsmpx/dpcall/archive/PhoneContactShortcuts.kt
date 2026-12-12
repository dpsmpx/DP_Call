// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Atomic row mutation; no implicit reassignment of an occupied speed slot. */
object PhoneContactShortcuts{
    fun update(rows:List<PhoneContactCandidate>,expected:PhoneContactCandidate,
               favorite:Boolean,slot:Int?):List<PhoneContactCandidate>{
        require(slot==null||slot in 2..9)
        require(rows.size<=PhoneContactImport.MAX_CONTACTS)
        require(rows.singleOrNull{it.number==expected.number}==expected){"Contact changed"}
        require(slot==null||rows.none{it.number!=expected.number&&it.speedSlot==slot}){"Slot occupied"}
        require(DialInput.parse(expected.number)?.let{it.kind==DialInput.Kind.NUMBER&&it.value==expected.number}==true)
        return rows.map{if(it.number==expected.number)it.copy(favorite=favorite,speedSlot=slot)else it}
    }
    /** Ambiguous slots never become actionable. Slot 1 is reserved. */
    fun assigned(rows:List<PhoneContactCandidate>):List<PhoneContactCandidate> =
        rows.filter{it.speedSlot in 2..9&&DialInput.parse(it.number)?.let{d->
            d.kind==DialInput.Kind.NUMBER&&d.value==it.number
        }==true}.groupBy{it.speedSlot}.values.mapNotNull{it.singleOrNull()}.sortedBy{it.speedSlot}
}
