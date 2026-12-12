// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class PhonePeerAssociationTest{
    private val id=PhonePeerLink("A".repeat(52),1)
    private val peer=DirectoryPeer(id,"Alice")
    private val row=PhoneContactCandidate("Алиса","9001",PhoneContactSource.MANUAL,favorite=true,speedSlot=2)
    private val linked=row.copy(peerLink=id)
    @Test fun noAutomaticNameMatch(){
        val p=PhonePeerAssociation.project(listOf(peer),listOf(row.copy(name="Alice")),"")
        assertTrue(p.combined.isEmpty());assertEquals(1,p.peers.size);assertEquals(1,p.phones.size)
    }
    @Test fun linkAndUnlinkPreserveEverythingElse(){
        val rows=PhonePeerAssociation.update(listOf(row),row,id,setOf(id))
        assertEquals(linked,rows.single())
        assertEquals(row,PhonePeerAssociation.update(rows,linked,null,emptySet()).single())
    }
    @Test fun unavailableAndInvalidTargetRejected(){
        assertThrows(IllegalArgumentException::class.java){PhonePeerAssociation.update(listOf(row),row,id,emptySet())}
        val bad=PhonePeerLink("x",1)
        assertThrows(IllegalArgumentException::class.java){PhonePeerAssociation.update(listOf(row),row,bad,setOf(bad))}
    }
    @Test fun staleRowAndSilentReassignmentRejected(){
        assertThrows(IllegalArgumentException::class.java){PhonePeerAssociation.update(listOf(linked),row,null,emptySet())}
        val other=PhonePeerLink("B".repeat(52),2)
        assertThrows(IllegalArgumentException::class.java){PhonePeerAssociation.update(listOf(linked),linked,other,setOf(other))}
    }
    @Test fun combinedSearchBothSidesNoDuplicates(){
        for(query in listOf("Alice","Алиса","9001",id.code)){
            val p=PhonePeerAssociation.project(listOf(peer),listOf(linked),query)
            assertEquals(listOf(linked),p.combined.single().rows)
            assertTrue(p.peers.isEmpty());assertTrue(p.phones.isEmpty())
        }
    }
    @Test fun multipleNumbersStaySeparateRows(){
        val other=linked.copy(number="9002")
        val p=PhonePeerAssociation.project(listOf(peer),listOf(linked,other),"9002")
        assertEquals(listOf(linked,other),p.combined.single().rows)
    }
    @Test fun deletedAndRecreatedPeerDoesNotReactivate(){
        val p=PhonePeerAssociation.project(listOf(peer.copy(identity=id.copy(createdAt=2))),listOf(linked),"")
        assertTrue(p.combined.isEmpty());assertEquals(linked,p.phones.single().rows.single())
    }
    @Test fun duplicatePeerIdentityFailsClosed(){
        val p=PhonePeerAssociation.project(listOf(peer,peer),listOf(linked),"")
        assertTrue(p.combined.isEmpty());assertEquals(1,p.phones.size)
    }
    @Test fun renameRetainsButNumberEditClears(){
        assertEquals(id,PhoneContactImport.edit(listOf(linked),row.number,"New",row.number).single().peerLink)
        assertNull(PhoneContactImport.edit(listOf(linked),row.number,row.name,"9002").single().peerLink)
    }
    @Test fun importAndAddedNumberNeverInheritLink(){
        assertNull(PhoneContactImport.merge(emptyList(),listOf(linked)).single().peerLink)
        assertEquals(id,PhoneContactImport.merge(listOf(linked),listOf(row)).single().peerLink)
        assertNull(PhoneContactImport.addNumber(listOf(linked),row.number,"9002").last().peerLink)
    }
}
