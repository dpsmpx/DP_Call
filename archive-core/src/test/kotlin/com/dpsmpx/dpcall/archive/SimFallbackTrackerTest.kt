// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import com.dpsmpx.dpcall.archive.ManagedCallPhase.*

class SimFallbackTrackerTest{
    private val tracker=SimFallbackTracker()
    private val number="+15550102030"
    private val peer=PhonePeerLink("A".repeat(51)+"0",1L)
    private val token=UUID.randomUUID()
    private val id=UUID.randomUUID()
    private fun arm()=tracker.arm(number,peer,7,100L,token)
    private fun observe(phase:ManagedCallPhase=DIALING,call:UUID=id,tag:UUID?=token,
                        raw:String?=number,outgoing:Boolean=true,sim:Boolean=true,never:Boolean=true,
                        ordinary:Boolean=true,error:Boolean=false,alone:Boolean=true,now:Long=200L)=
        tracker.observe(call,tag,raw,phase,outgoing,sim,never,ordinary,if(error)FallbackCause.TECHNICAL else null,alone,now)
    private fun end(){observe(DISCONNECTED,error=true);tracker.removed(id,true,300L)}
    @Test fun terminalTechnicalFailureAfterRemovalOffersOnce(){
        arm();observe();observe(DISCONNECTED,error=true);assertNull(tracker.offer)
        val offer=tracker.removed(id,true,300L)!!
        assertEquals(peer,offer.attempt.peer);assertEquals(7,offer.attempt.generation)
        assertTrue(tracker.take(offer,301L));assertFalse(tracker.take(offer,302L))
    }
    @Test fun missingTokenNeverCorrelates(){arm();observe(tag=null);end();assertNull(tracker.offer)}
    @Test fun differentTokenRejected(){arm();observe(tag=UUID.randomUUID());end();assertNull(tracker.offer)}
    @Test fun differentNumberRejected(){arm();observe(raw="+15550102031");end();assertNull(tracker.offer)}
    @Test fun connectedCallRejected(){arm();observe();observe(ACTIVE,never=false);end();assertNull(tracker.offer)}
    @Test fun platformConnectedEvidenceRejected(){arm();observe();observe(DISCONNECTED,never=false,error=true);tracker.removed(id,true,300L);assertNull(tracker.offer)}
    @Test fun terminalWithoutObservedSetupRejected(){arm();end();assertNull(tracker.offer)}
    @Test fun nonTechnicalTerminalRejected(){arm();observe();observe(DISCONNECTED);tracker.removed(id,true,300L);assertNull(tracker.offer)}
    @Test fun nonSimOrIncomingOrUnsafeRejected(){
        for(which in 0..2){arm();observe(outgoing=which!=0,sim=which!=1,ordinary=which!=2);end();assertNull(tracker.offer)}
    }
    @Test fun anotherCallInvalidates(){arm();observe();observe(call=UUID.randomUUID());end();assertNull(tracker.offer)}
    @Test fun simultaneousCallsRejected(){arm();observe(alone=false);end();assertNull(tracker.offer)}
    @Test fun removalBeforeTerminalRejected(){arm();observe();tracker.removed(id,true,300L);assertNull(tracker.offer)}
    @Test fun timeoutAndExpiredOffer(){
        arm();observe(now=120_101L);end();assertNull(tracker.offer)
        arm();observe();end();val offer=tracker.offer!!;assertFalse(tracker.take(offer,60_300L))
    }
    @Test fun cancellationAndUnknownStateInvalidate(){for(p in listOf(DISCONNECTING,UNKNOWN)){arm();observe();observe(p);end();assertNull(tracker.offer)}}
    @Test fun newAttemptAndExplicitClearInvalidate(){arm();observe();end();assertNotNull(tracker.offer);arm();assertNull(tracker.offer);observe();tracker.clear();end();assertNull(tracker.offer)}
    @Test fun exactUniqueLinkAndModes(){
        val row=PhoneContactCandidate("A",number,PhoneContactSource.MANUAL,peerLink=peer)
        assertEquals(peer,SimFallbackTracker.linkedPeer(number,listOf(row)))
        assertNull(SimFallbackTracker.linkedPeer(number,listOf(row,row)))
        assertNull(SimFallbackTracker.linkedPeer(number.removePrefix("+"),listOf(row)))
        assertFalse(SimFallbackTracker.permits(ContactRoutePolicy.Mode.SIM_ONLY))
        assertFalse(SimFallbackTracker.permits(ContactRoutePolicy.Mode.P2P_ONLY))
        assertTrue(SimFallbackTracker.permits(ContactRoutePolicy.Mode.AUTOMATIC))
    }
}
