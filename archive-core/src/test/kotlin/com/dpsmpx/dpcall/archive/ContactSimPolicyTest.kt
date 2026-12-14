// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import com.dpsmpx.dpcall.archive.ContactRoutePolicy.Mode

class ContactSimPolicyTest {
    private val peer=PhonePeerLink("A".repeat(51)+"0",1L)
    private val row=PhoneContactCandidate("A","+15550102030",PhoneContactSource.MANUAL,peerLink=peer)
    private fun allowed(expected:PhoneContactCandidate=row,rows:List<PhoneContactCandidate> = listOf(row),
        peers:List<PhonePeerLink> = listOf(peer),mode:Mode?=Mode.PREFER_SIM,free:Boolean=true,foreground:Boolean=true)=
        ContactSimPolicy.allowed(expected,rows,peers,mode,free,foreground)
    @Test fun exactLinkedRowAllowed(){assertTrue(allowed())}
    @Test fun allSimPermittedModes(){for(mode in Mode.values().filter{it!=Mode.P2P_ONLY})assertTrue(allowed(mode=mode))}
    @Test fun p2pOnlyAndUnknownModeRejected(){assertFalse(allowed(mode=Mode.P2P_ONLY));assertFalse(allowed(mode=null))}
    @Test fun unlinkedContactIndependentOfPeerMode(){val unlinked=row.copy(peerLink=null);assertTrue(allowed(unlinked,listOf(unlinked),emptyList(),Mode.P2P_ONLY))}
    @Test fun changedOrDeletedRowRejected(){assertFalse(allowed(rows=emptyList()));assertFalse(allowed(rows=listOf(row.copy(name="B"))));assertFalse(allowed(rows=listOf(row.copy(peerLink=null))))}
    @Test fun duplicateNumberRejected(){assertFalse(allowed(rows=listOf(row,row.copy(name="B"))))}
    @Test fun recreatedMissingOrDuplicatePeerRejected(){assertFalse(allowed(peers=emptyList()));assertFalse(allowed(peers=listOf(peer.copy(createdAt=2L))));assertFalse(allowed(peers=listOf(peer,peer.copy(code=peer.code.lowercase()))))}
    @Test fun busyOrBackgroundRejected(){assertFalse(allowed(free=false));assertFalse(allowed(foreground=false))}
    @Test fun noncanonicalAndServiceCodeRejected(){for(n in listOf("*100#","+1 5550102030","")){val invalid=row.copy(number=n);assertFalse(allowed(invalid,listOf(invalid)))}}
    @Test fun tokenOneUse(){val h=ContactSimHandoff({100L});val token=h.issue(row)!!;assertEquals(row,h.take(token,row.number));assertNull(h.take(token,row.number))}
    @Test fun wrongTokenDoesNotConsumeCorrectToken(){val h=ContactSimHandoff({100L});val token=h.issue(row)!!;assertNull(h.take(UUID.randomUUID(),row.number));assertEquals(row,h.take(token,row.number))}
    @Test fun wrongNumberConsumesToken(){val h=ContactSimHandoff({100L});val token=h.issue(row)!!;assertNull(h.take(token,"1234567"));assertNull(h.take(token,row.number))}
    @Test fun expiryAndClockRollback(){var now=100L;val h=ContactSimHandoff({now});val token=h.issue(row)!!;now=30_100L;assertNull(h.take(token,row.number));val next=h.issue(row)!!;now--;assertNull(h.take(next,row.number))}
    @Test fun replacementAndRevoke(){val h=ContactSimHandoff({100L});val first=h.issue(row)!!;val second=h.issue(row)!!;assertNull(h.take(first,row.number));h.revoke(second);assertNull(h.take(second,row.number))}
    @Test fun invalidNumberCannotIssue(){assertNull(ContactSimHandoff({100L}).issue(row.copy(number="*100#")))}
}
