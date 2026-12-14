// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class PhoneContactTransactionsTest{
    private val a=PhoneContactCandidate("A","+15550102030",PhoneContactSource.DEVICE)
    private val b=PhoneContactCandidate("B","+15550102031",PhoneContactSource.GOOGLE)
    private val c=PhoneContactCandidate("C","+15550102032",PhoneContactSource.SIM,1)
    private fun reject(block:()->Unit){assertTrue(runCatching(block).isFailure)}
    @Test fun exactImportCounts(){
        val plan=PhoneContactTransactions.preview(listOf(a),listOf(a,b,b,c))
        assertEquals(2,plan.added);assertEquals(1,plan.retained);assertEquals(1,plan.duplicate)
        assertEquals(listOf(a,b,c),PhoneContactTransactions.apply(listOf(a),plan))
    }
    @Test fun sourceOfFirstSelectedNumberWins(){
        val plan=PhoneContactTransactions.preview(emptyList(),listOf(b,b.copy(source=PhoneContactSource.SIM,simSlot=0)))
        assertEquals(listOf(b),PhoneContactTransactions.apply(emptyList(),plan))
    }
    @Test fun existingNameLinkAndShortcutPreserved(){
        val existing=a.copy(name="Local",favorite=true,speedSlot=2,peerLink=PhonePeerLink("A".repeat(51)+"0",1L))
        val plan=PhoneContactTransactions.preview(listOf(existing),listOf(a,b))
        assertEquals(listOf(existing,b),PhoneContactTransactions.apply(listOf(existing),plan))
    }
    @Test fun importedPrivateAssociationNeverInherited(){
        val row=b.copy(favorite=true,speedSlot=3,peerLink=PhonePeerLink("A".repeat(51)+"0",1L))
        assertEquals(listOf(b),PhoneContactTransactions.apply(emptyList(),PhoneContactTransactions.preview(emptyList(),listOf(row))))
    }
    @Test fun staleImportRejected(){val plan=PhoneContactTransactions.preview(listOf(a),listOf(b));reject{PhoneContactTransactions.apply(listOf(a,c),plan)}}
    @Test fun staleRenameRejected(){val plan=PhoneContactTransactions.preview(listOf(a),listOf(b));reject{PhoneContactTransactions.apply(listOf(a.copy(name="Changed")),plan)}}
    @Test fun changedCountsRejected(){val plan=PhoneContactTransactions.preview(listOf(a),listOf(b));reject{PhoneContactTransactions.apply(listOf(a),plan.copy(added=2))}}
    @Test fun previewCopiesMutableInput(){val input=mutableListOf(b);val plan=PhoneContactTransactions.preview(listOf(a),input);input.clear();assertEquals(listOf(a,b),PhoneContactTransactions.apply(listOf(a),plan))}
    @Test fun invalidAndEmptySelectionRejected(){reject{PhoneContactTransactions.preview(emptyList(),emptyList())};reject{PhoneContactTransactions.preview(emptyList(),listOf(a.copy(number="*100#")))}}
    @Test fun exportAllExact(){
        val all=listOf(a,b,c)
        assertEquals(all,PhoneContactTransactions.validateExport(all,PhoneContactTransactions.previewExport(all,all)))
    }
    @Test fun exportSelectionDoesNotExpand(){
        val all=listOf(a,b,c)
        assertEquals(listOf(c,a),PhoneContactTransactions.validateExport(all,PhoneContactTransactions.previewExport(all,listOf(c,a))))
    }
    @Test fun exportSelectionRoundTripsOnlySelectedNumbers(){
        val all=listOf(a,b,c)
        val plan=PhoneContactTransactions.previewExport(all,listOf(b))
        val encoded=VCardPhoneExport.encode(PhoneContactTransactions.validateExport(all,plan))
        assertEquals(listOf(b.number),VCardPhoneImport.read(encoded.inputStream()).rows.map{it.number})
    }
    @Test fun exportRejectsUnknownSelection(){
        reject{PhoneContactTransactions.previewExport(listOf(a),listOf(b))}
    }
    @Test fun exportRejectsDuplicateSelectionAndDirectory(){
        reject{PhoneContactTransactions.previewExport(listOf(a,b),listOf(a,a))}
        reject{PhoneContactTransactions.previewExport(listOf(a,a),listOf(a))}
    }
    @Test fun exportRejectsEmptyOrUnsafeSelection(){
        reject{PhoneContactTransactions.previewExport(listOf(a),emptyList())}
        val unsafe=a.copy(number="*100#")
        reject{PhoneContactTransactions.previewExport(listOf(unsafe),listOf(unsafe))}
    }
    @Test fun exportRejectsNewOrDeletedDirectoryRows(){
        val plan=PhoneContactTransactions.previewExport(listOf(a,b),listOf(a))
        reject{PhoneContactTransactions.validateExport(listOf(a,b,c),plan)}
        reject{PhoneContactTransactions.validateExport(listOf(a),plan)}
    }
    @Test fun exportRejectsRenamedOrRelinkedRows(){
        val plan=PhoneContactTransactions.previewExport(listOf(a,b),listOf(a))
        reject{PhoneContactTransactions.validateExport(listOf(a.copy(name="Changed"),b),plan)}
        reject{PhoneContactTransactions.validateExport(listOf(a.copy(peerLink=PhonePeerLink("A".repeat(51)+"0",1L)),b),plan)}
    }
    @Test fun exportRejectsStaleSelectedRow(){
        reject{PhoneContactTransactions.previewExport(listOf(a.copy(favorite=true)),listOf(a))}
    }
    @Test fun exportRejectsReorderedDirectory(){
        val plan=PhoneContactTransactions.previewExport(listOf(a,b),listOf(a))
        reject{PhoneContactTransactions.validateExport(listOf(b,a),plan)}
    }
    @Test fun exportPlanDefensivelyCopiesInput(){
        val all=mutableListOf(a,b)
        val selected=mutableListOf(b)
        val plan=PhoneContactTransactions.previewExport(all,selected)
        all.clear();selected.clear()
        assertEquals(listOf(b),PhoneContactTransactions.validateExport(listOf(a,b),plan))
    }
    @Test fun exportRejectsTamperedSelection(){
        val plan=PhoneContactTransactions.previewExport(listOf(a,b),listOf(a))
        reject{PhoneContactTransactions.validateExport(listOf(a,b),plan.copy(selected=listOf(c)))}
    }
    @Test fun editExactRowOnly(){assertEquals("New",PhoneContactTransactions.edit(listOf(a),a,"New",a.number).single().name);reject{PhoneContactTransactions.edit(listOf(a.copy(favorite=true)),a,"New",a.number)}}
    @Test fun staleDeletionRejected(){reject{PhoneContactTransactions.remove(listOf(a.copy(name="Changed")),a)};assertTrue(PhoneContactTransactions.remove(listOf(a),a).isEmpty())}
    @Test fun duplicateExpectedRowRejected(){reject{PhoneContactTransactions.remove(listOf(a,a),a)}}
    @Test fun staleAppendRejected(){reject{PhoneContactTransactions.append(listOf(a.copy(name="Changed")),a,b.number)};val next=PhoneContactTransactions.append(listOf(a),a,b.number);assertEquals(2,next.size);assertNotNull(next.first().groupId);assertEquals(next.first().groupId,next.last().groupId)}
    @Test fun localNewNumberRejectsDuplicate(){reject{PhoneContactTransactions.edit(listOf(a),null,"Other",a.number)}}
    @Test fun capacityPreserved(){val full=List(PhoneContactImport.MAX_CONTACTS){i->a.copy(number="+1555"+i.toString().padStart(7,'0'))};reject{PhoneContactTransactions.preview(full,listOf(b))}}
}
