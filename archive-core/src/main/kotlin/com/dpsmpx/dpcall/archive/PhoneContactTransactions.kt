// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** A confirmed local import is an exact snapshot, not a later query or filter result. */
object PhoneContactTransactions {
    data class ImportPlan internal constructor(
        val expected:List<PhoneContactCandidate>,
        val selected:List<PhoneContactCandidate>,
        val added:Int,
        val retained:Int,
        val duplicate:Int
    )
    fun preview(existing:List<PhoneContactCandidate>,selected:List<PhoneContactCandidate>):ImportPlan{
        require(selected.isNotEmpty())
        require(existing.size<=PhoneContactImport.MAX_CONTACTS&&selected.size<=PhoneContactImport.MAX_CONTACTS)
        val old=existing.toList()
        val input=selected.map{requireNotNull(PhoneContactImport.normalize(it))}
        val next=PhoneContactImport.merge(old,input)
        val existingNumbers=old.mapTo(hashSetOf()){it.number}
        val seen=hashSetOf<String>()
        var retained=0
        var duplicate=0
        for(row in input){
            if(!seen.add(row.number))duplicate++
            else if(row.number in existingNumbers)retained++
        }
        return ImportPlan(old,input,next.size-old.size,retained,duplicate)
    }
    fun apply(live:List<PhoneContactCandidate>,plan:ImportPlan):List<PhoneContactCandidate>{
        require(live==plan.expected){"Phonebook changed"}
        require(preview(live,plan.selected)==plan){"Invalid import plan"}
        return PhoneContactImport.merge(live,plan.selected)
    }
    /** Freeze exactly the confirmed directory and selection, including local metadata. */
    data class ExportPlan internal constructor(
        val expected:List<PhoneContactCandidate>,
        val selected:List<PhoneContactCandidate>
    )
    fun previewExport(existing:List<PhoneContactCandidate>,selected:List<PhoneContactCandidate>):ExportPlan{
        require(existing.size<=PhoneContactImport.MAX_CONTACTS&&selected.isNotEmpty()&&selected.size<=existing.size)
        val old=existing.toList()
        val byNumber=old.associateBy{it.number}
        require(byNumber.size==old.size){"Duplicate directory number"}
        val seen=hashSetOf<String>()
        val rows=selected.map{row->
            require(seen.add(row.number)&&byNumber[row.number]==row){"Invalid export selection"}
            require(PhoneContactImport.normalize(row)?.number==row.number){"Invalid export number"}
            row
        }
        return ExportPlan(java.util.Collections.unmodifiableList(old),java.util.Collections.unmodifiableList(rows))
    }
    /** Do not expand a filtered export or substitute edited contacts after user confirmation. */
    fun validateExport(live:List<PhoneContactCandidate>,plan:ExportPlan):List<PhoneContactCandidate>{
        require(live==plan.expected){"Phonebook changed"}
        require(previewExport(live,plan.selected)==plan){"Invalid export plan"}
        return plan.selected
    }
    fun requireCurrent(live:List<PhoneContactCandidate>,expected:PhoneContactCandidate){
        require(live.singleOrNull{it.number==expected.number}==expected){"Contact changed"}
    }
    fun edit(live:List<PhoneContactCandidate>,expected:PhoneContactCandidate?,name:String,number:String):List<PhoneContactCandidate>{
        if(expected!=null)requireCurrent(live,expected)
        return PhoneContactImport.edit(live,expected?.number,name,number)
    }
    fun append(live:List<PhoneContactCandidate>,expected:PhoneContactCandidate,number:String):List<PhoneContactCandidate>{
        requireCurrent(live,expected)
        return PhoneContactImport.addNumber(live,expected.number,number)
    }
    fun remove(live:List<PhoneContactCandidate>,expected:PhoneContactCandidate):List<PhoneContactCandidate>{
        requireCurrent(live,expected)
        return PhoneContactImport.remove(live,expected.number)
    }
}
