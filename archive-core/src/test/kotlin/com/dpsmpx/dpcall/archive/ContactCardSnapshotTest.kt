// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class ContactCardSnapshotTest{
    private val id=PhonePeerLink("A".repeat(52),1)
    private val peer=DirectoryPeer(id,"Alex")
    private val group="123e4567-e89b-12d3-a456-426614174000"
    private val a=PhoneContactCandidate("Alex","9001",PhoneContactSource.SIM,simSlot=0,groupId=group,peerLink=id)
    private val b=PhoneContactCandidate("Alex","9002",PhoneContactSource.MANUAL,groupId=group,favorite=true,speedSlot=2)
    private val c=PhoneContactCandidate("Alex","9003",PhoneContactSource.DEVICE,peerLink=id)
    private val directory=listOf(a,b,c)
    private fun peerCard()=ContactCardSnapshot.forPeer(peer,listOf(peer),directory)!!
    private fun groupCard()=ContactCardSnapshot.forGroup("g:$group",directory)!!
    @Test fun exactPeerLinksOnly(){assertEquals(listOf(a,c),peerCard().rows)}
    @Test fun completeExplicitGroup(){assertEquals(listOf(a,b),groupCard().rows)}
    @Test fun peerWithoutLinks(){assertTrue(ContactCardSnapshot.forPeer(peer,listOf(peer),listOf(b))!!.rows.isEmpty())}
    @Test fun sameNameDoesNotAssociate(){assertFalse(b in peerCard().rows);assertFalse(c in groupCard().rows)}
    @Test fun missingOrRecreatedPeerRejected(){
        assertNull(ContactCardSnapshot.forPeer(peer,emptyList(),directory))
        assertNull(ContactCardSnapshot.forPeer(peer,listOf(peer.copy(identity=id.copy(createdAt=2))),directory))
    }
    @Test fun ambiguousPeerRejected(){assertNull(ContactCardSnapshot.forPeer(peer,listOf(peer,peer),directory))}
    @Test fun changedPeerNameInvalidates(){assertFalse(peerCard().matches(listOf(peer.copy(name="Changed")),directory))}
    @Test fun linkOrMembershipChangeInvalidates(){
        assertFalse(peerCard().matches(listOf(peer),directory.map{if(it==a)it.copy(peerLink=null)else it}))
        assertFalse(groupCard().matches(listOf(peer),directory.map{if(it==b)it.copy(groupId=null)else it}))
    }
    @Test fun changedFavoriteOrSpeedInvalidates(){
        assertFalse(groupCard().matches(listOf(peer),directory.map{if(it==b)it.copy(favorite=false)else it}))
        assertFalse(groupCard().matches(listOf(peer),directory.map{if(it==b)it.copy(speedSlot=3)else it}))
    }
    @Test fun irrelevantChangeAndOrderDoNotInvalidate(){
        assertTrue(peerCard().matches(listOf(peer),directory.reversed().map{if(it==b)it.copy(name="Other")else it}))
        assertTrue(groupCard().matches(listOf(peer),directory.reversed().map{if(it==c)it.copy(name="Other")else it}))
    }
    @Test fun duplicateDirectoryRejected(){
        assertNull(ContactCardSnapshot.forPeer(peer,listOf(peer),listOf(a,a)))
        assertNull(ContactCardSnapshot.forGroup("g:$group",listOf(a,a)))
    }
    @Test fun malformedNumberCannotEnterCard(){assertNull(ContactCardSnapshot.forGroup("g:$group",listOf(a.copy(number="*100#"))))}
    @Test fun unknownGroupRejected(){assertNull(ContactCardSnapshot.forGroup("missing",directory))}
    @Test fun inputSnapshotFrozen(){
        val rows=directory.toMutableList()
        val card=ContactCardSnapshot.forPeer(peer,listOf(peer),rows)!!
        rows.clear();assertEquals(listOf(a,c),card.rows)
        assertFalse(card.matches(listOf(peer),rows))
    }
}
