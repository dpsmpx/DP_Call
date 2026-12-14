// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/**
 * One scan, exact rows. Filtering never changes the selection; only the selected
 * visible subset is eligible for import. Distinct sources of a number remain
 * independently selectable until the existing import transaction deduplicates.
 */
class PhoneImportSelection private constructor(
    private val known:Set<PhoneContactCandidate>,
    private val excluded:Set<PhoneContactCandidate>
){
    companion object{
        fun create(rows:List<PhoneContactCandidate>):PhoneImportSelection{
            require(rows.size<=PhoneContactImport.MAX_CONTACTS)
            val known=rows.toHashSet()
            require(known.size==rows.size){"Duplicate scan row"}
            return PhoneImportSelection(known,emptySet())
        }
    }
    fun containsExact(rows:List<PhoneContactCandidate>):Boolean =
        rows.size<=known.size&&rows.toSet().size==rows.size&&rows.all{it in known}

    fun isSelected(row:PhoneContactCandidate):Boolean = row in known&&row !in excluded

    fun selectedRows(visible:List<PhoneContactCandidate>):List<PhoneContactCandidate>{
        require(containsExact(visible)){"Unknown visible row"}
        return visible.filter(::isSelected)
    }

    fun setVisible(visible:List<PhoneContactCandidate>,selected:Boolean):PhoneImportSelection{
        require(containsExact(visible)){"Unknown visible row"}
        if(visible.isEmpty())return this
        val next=excluded.toMutableSet()
        if(selected)next.removeAll(visible.toSet()) else next.addAll(visible)
        if(next==excluded)return this
        return PhoneImportSelection(known,next)
    }
}
