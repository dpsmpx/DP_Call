// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class PhoneImportSelectionTest{
    private val a=PhoneContactCandidate("A","123",PhoneContactSource.DEVICE)
    private val b=PhoneContactCandidate("B","456",PhoneContactSource.GOOGLE)
    private val c=PhoneContactCandidate("C","123",PhoneContactSource.SIM,1)
    private val rows=listOf(a,b,c)
    private fun session()=PhoneImportSelection.create(rows)
    @Test fun initialSelectionIncludesAll(){assertEquals(rows,session().selectedRows(rows))}
    @Test fun individualDeselectionDoesNotAffectOtherSources(){
        val s=session().setVisible(listOf(a),false)
        assertFalse(s.isSelected(a));assertTrue(s.isSelected(c))
        assertEquals(listOf(b,c),s.selectedRows(rows))
    }
    @Test fun filterDoesNotImportHiddenRows(){
        assertEquals(listOf(c),session().selectedRows(listOf(c)))
    }
    @Test fun filterChangesRetainExclusion(){
        val s=session().setVisible(listOf(b),false)
        assertEquals(listOf(a),s.selectedRows(listOf(a,b)))
        assertEquals(listOf(c),s.selectedRows(listOf(c,b)))
    }
    @Test fun clearShownLeavesHiddenChoices(){
        val s=session().setVisible(listOf(a,c),false)
        assertEquals(listOf(b),s.selectedRows(rows))
    }
    @Test fun selectShownDoesNotSelectHidden(){
        val s=session().setVisible(rows,false).setVisible(listOf(c),true)
        assertEquals(listOf(c),s.selectedRows(rows))
    }
    @Test fun visibleOrderPreserved(){
        assertEquals(listOf(c,a),session().selectedRows(listOf(c,a)))
    }
    @Test fun freshScanResetsSelection(){
        assertFalse(session().setVisible(rows,false).isSelected(a))
        assertTrue(session().isSelected(a))
    }
    @Test fun selectionSnapshotsIndependent(){
        val first=session()
        val second=first.setVisible(listOf(a),false)
        assertTrue(first.isSelected(a));assertFalse(second.isSelected(a))
    }
    @Test fun foreignOrChangedRowRejected(){
        val foreign=a.copy(name="Changed")
        assertFalse(session().isSelected(foreign))
        assertFalse(session().containsExact(listOf(foreign)))
        assertThrows(IllegalArgumentException::class.java){session().setVisible(listOf(foreign),true)}
        assertThrows(IllegalArgumentException::class.java){session().selectedRows(listOf(foreign))}
    }
    @Test fun duplicateRowsRejected(){
        assertThrows(IllegalArgumentException::class.java){PhoneImportSelection.create(listOf(a,a))}
        assertThrows(IllegalArgumentException::class.java){session().selectedRows(listOf(a,a))}
    }
    @Test fun emptyFilterIsNoOp(){
        val s=session()
        assertTrue(s.selectedRows(emptyList()).isEmpty())
        assertSame(s,s.setVisible(emptyList(),false))
    }
    @Test fun exactSelectionFlowsIntoConfirmedImport(){
        val s=session().setVisible(listOf(a),false)
        val selected=s.selectedRows(listOf(c,a))
        val plan=PhoneContactTransactions.preview(emptyList(),selected)
        assertEquals(listOf(c),PhoneContactTransactions.apply(emptyList(),plan))
    }
    @Test fun scanCapacityGuard(){
        val oversized=List(PhoneContactImport.MAX_CONTACTS+1){a.copy(number=it.toString())}
        assertThrows(IllegalArgumentException::class.java){PhoneImportSelection.create(oversized)}
    }
}
