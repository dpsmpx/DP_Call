// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class SystemHistoryImportPlanTest{
    private val a=SystemCallEntry(1,100,10,SystemCallKind.INCOMING,"9001")
    private val b=SystemCallEntry(2,200,0,SystemCallKind.MISSED,null)
    private val c=SystemCallEntry(3,300,30,SystemCallKind.OUTGOING,"9003")
    private val preview=listOf(c,b,a)
    private fun plan()=SystemHistoryImportPlan.create(listOf(a),preview,listOf(a,b))
    @Test fun exactCounts(){val p=plan();assertEquals(1,p.added);assertEquals(1,p.existingCount)}
    @Test fun canonicalOrderAndSubset(){assertEquals(listOf(b,a),plan().selected)}
    @Test fun emptySelectionRejected(){assertNull(SystemHistoryImportPlan.createOrNull(emptyList(),preview,emptyList()))}
    @Test fun unknownSelectionRejected(){assertNull(SystemHistoryImportPlan.createOrNull(emptyList(),preview,listOf(c.copy(providerId=4))))}
    @Test fun sameKeyDifferentPayloadRejected(){assertNull(SystemHistoryImportPlan.createOrNull(emptyList(),preview,listOf(a.copy(durationSec=99))))}
    @Test fun duplicateSelectionRejected(){assertNull(SystemHistoryImportPlan.createOrNull(emptyList(),preview,listOf(a,a)))}
    @Test fun duplicatePreviewRejected(){assertNull(SystemHistoryImportPlan.createOrNull(emptyList(),listOf(a,a),listOf(a)))}
    @Test fun duplicateArchiveRejected(){assertNull(SystemHistoryImportPlan.createOrNull(listOf(a,a),preview,listOf(a)))}
    @Test fun frozenPreviewAndArchive(){val p=plan();assertTrue(p.matchesPreview(preview));assertFalse(p.matchesPreview(preview.reversed()));p.validateArchive(listOf(a));assertThrows(IllegalArgumentException::class.java){p.validateArchive(listOf(a,c))}}
    @Test fun freshNewRowsDoNotExpandSelection(){val p=plan();p.validateSource(listOf(c.copy(providerId=4))+preview);assertEquals(listOf(b,a),p.selected)}
    @Test fun missingOrChangedSourceRejected(){
        val p=plan()
        assertThrows(IllegalArgumentException::class.java){p.validateSource(listOf(c,a))}
        assertThrows(IllegalArgumentException::class.java){p.validateSource(listOf(c,b,a.copy(number="9002")))}
    }
    @Test fun privateNumberNeverSubstituted(){assertThrows(IllegalArgumentException::class.java){plan().validateSource(listOf(c,b.copy(number="9002"),a))}}
    @Test fun copiesInputs(){val old=mutableListOf(a);val scan=preview.toMutableList();val selected=mutableListOf(a,b);val p=SystemHistoryImportPlan.create(old,scan,selected);old.clear();scan.clear();selected.clear();assertEquals(listOf(a),p.expected);assertEquals(listOf(b,a),p.selected);assertTrue(p.matchesPreview(preview))}
    @Test fun fullCapacityOnlyExistingAllowed(){
        val full=List(SystemCallHistory.MAX_ENTRIES){i->a.copy(providerId=i.toLong()+1)}
        assertEquals(0,SystemHistoryImportPlan.create(full,listOf(a),listOf(a)).added)
        val new=a.copy(providerId=SystemCallHistory.MAX_ENTRIES.toLong()+1)
        assertNull(SystemHistoryImportPlan.createOrNull(full,listOf(new),listOf(new)))
    }
}
