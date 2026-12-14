// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import java.util.Collections

/** Local grouping is not contact identity, merging, dialing or a provider write. */
object PhoneContactGrouping {
    data class Plan internal constructor(
        val expected:List<PhoneContactCandidate>,
        val source:PhoneContactCandidate,
        val target:PhoneContactCandidate?
    )
    fun canMove(source:PhoneContactCandidate,target:PhoneContactCandidate):Boolean =
        source.number!=target.number&&(source.groupId==null||source.groupId!=target.groupId)

    fun preview(rows:List<PhoneContactCandidate>,source:PhoneContactCandidate,target:PhoneContactCandidate?):Plan{
        require(rows.size<=PhoneContactImport.MAX_CONTACTS)
        val byNumber=rows.associateBy{it.number}
        require(byNumber.size==rows.size){"Duplicate directory number"}
        require(byNumber[source.number]==source){"Source changed"}
        require(PhoneContactImport.normalize(source)==source){"Invalid source"}
        if(target==null){
            require(source.groupId!=null){"Already separate"}
        }else{
            require(byNumber[target.number]==target&&canMove(source,target)){"Invalid destination"}
            require(PhoneContactImport.normalize(target)==target){"Invalid destination"}
        }
        return Plan(Collections.unmodifiableList(rows.toList()),source,target)
    }

    /** The transaction rejects any changed directory; only groupId may be modified. */
    fun apply(live:List<PhoneContactCandidate>,plan:Plan):List<PhoneContactCandidate>{
        require(live==plan.expected){"Phonebook changed"}
        require(preview(live,plan.source,plan.target)==plan){"Invalid grouping plan"}
        val target=plan.target
        val group=if(target==null)null else target.groupId?:UUID.randomUUID().toString().also{newId->
            require(live.none{it.groupId==newId}){"Group collision"}
        }
        return live.map{row->
            when(row.number){
                plan.source.number->row.copy(groupId=group)
                target?.number->row.copy(groupId=group)
                else->row
            }
        }
    }
}
