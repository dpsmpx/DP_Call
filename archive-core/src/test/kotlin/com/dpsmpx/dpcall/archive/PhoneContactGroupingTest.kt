// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class PhoneContactGroupingTest{
    private val group="11111111-1111-4111-8111-111111111111"
    private val other="22222222-2222-4222-8222-222222222222"
    private val a=PhoneContactCandidate("A","123",PhoneContactSource.DEVICE)
    private val b=PhoneContactCandidate("B","456",PhoneContactSource.GOOGLE)
    private val c=PhoneContactCandidate("C","789",PhoneContactSource.SIM,1,group)
    private val d=PhoneContactCandidate("D","987",PhoneContactSource.MANUAL,groupId=group)
    private fun move(rows:List<PhoneContactCandidate>,source:PhoneContactCandidate,target:PhoneContactCandidate?)=
        PhoneContactGrouping.apply(rows,PhoneContactGrouping.preview(rows,source,target))
    private fun reject(block:()->Unit){assertThrows(IllegalArgumentException::class.java){block()}}
    @Test fun createNewGroup(){
        val result=move(listOf(a,b),a,b)
        assertNotNull(result.first().groupId)
        assertEquals(result.first().groupId,result.last().groupId)
        assertEquals(listOf(a,b),result.map{it.copy(groupId=null)})
    }
    @Test fun moveIntoExistingGroup(){
        val result=move(listOf(a,c,d),a,c)
        assertEquals(listOf(a.copy(groupId=group),c,d),result)
    }
    @Test fun detachOnlyOneNumber(){
        assertEquals(listOf(c.copy(groupId=null),d),move(listOf(c,d),c,null))
    }
    @Test fun moveFromGroupLeavesOtherMembers(){
        val dest=b.copy(groupId=other)
        assertEquals(listOf(c.copy(groupId=other),d,dest),move(listOf(c,d,dest),c,dest))
    }
    @Test fun moveToStandaloneCreatesGroupOnlyForTwoRows(){
        val result=move(listOf(c,d,b),c,b)
        assertEquals(d,result[1])
        assertNotNull(result[0].groupId)
        assertNotEquals(group,result[0].groupId)
        assertEquals(result[0].groupId,result[2].groupId)
    }
    @Test fun metadataPreserved(){
        val source=a.copy(favorite=true,speedSlot=2,peerLink=PhonePeerLink("A".repeat(51)+"0",1L))
        val result=move(listOf(source,c),source,c)
        assertEquals(source.copy(groupId=group),result.first())
        assertEquals(c,result.last())
    }
    @Test fun noImplicitGroupingByName(){
        val same=b.copy(name=a.name)
        assertTrue(PhoneContactGrouping.canMove(a,same))
        assertEquals(2,PhoneContactImport.groups(listOf(a,same)).size)
    }
    @Test fun rejectSameNumberOrSameGroup(){
        reject{PhoneContactGrouping.preview(listOf(a,b),a,a)}
        reject{PhoneContactGrouping.preview(listOf(c,d),c,d)}
    }
    @Test fun rejectDetachStandalone(){reject{PhoneContactGrouping.preview(listOf(a),a,null)}}
    @Test fun rejectMissingOrChangedRows(){
        reject{PhoneContactGrouping.preview(listOf(a,b),a.copy(name="Changed"),b)}
        reject{PhoneContactGrouping.preview(listOf(a,b),a,c)}
    }
    @Test fun rejectDuplicateDirectory(){reject{PhoneContactGrouping.preview(listOf(a,a,b),a,b)}}
    @Test fun rejectStaleDirectory(){
        val plan=PhoneContactGrouping.preview(listOf(a,b),a,b)
        reject{PhoneContactGrouping.apply(listOf(a,b,c),plan)}
        reject{PhoneContactGrouping.apply(listOf(a,b.copy(favorite=true)),plan)}
    }
    @Test fun snapshotCopiesInput(){
        val rows=mutableListOf(a,b)
        val plan=PhoneContactGrouping.preview(rows,a,b)
        rows.clear()
        assertEquals(2,PhoneContactGrouping.apply(listOf(a,b),plan).size)
    }
    @Test fun rejectInvalidGroupAndNumber(){
        val invalid=a.copy(groupId="bad")
        reject{PhoneContactGrouping.preview(listOf(invalid,b),invalid,b)}
        val service=b.copy(number="*100#")
        reject{PhoneContactGrouping.preview(listOf(a,service),a,service)}
    }
}
