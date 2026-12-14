// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import com.dpsmpx.dpcall.archive.ContactRoutePolicy.Mode

class AutomaticForwardPolicyTest {
    private val peer=PhonePeerLink("A".repeat(51)+"0",1L)
    private val row=PhoneContactCandidate("A","+15550102030",PhoneContactSource.MANUAL,peerLink=peer)
    private val tracker=AutomaticForwardTracker<String>()
    private fun arm()=tracker.arm(row,"sim1","25001",5,"call",100L)
    private fun terminal(gen:Int=5,id:String="call",link:PhonePeerLink?=peer,out:Boolean=true,
        active:Boolean=true,connected:Long=0L,technical:Boolean=true,now:Long=200L)=
        tracker.terminal(gen,id,link,out,active,connected,technical,now)
    private fun offer():AutomaticForwardTracker.Offer<String>{arm();return tracker.publish(terminal()!!,6,200L)!!}
    private fun allowed(global:Boolean=true,technical:Boolean=true,consent:Boolean=true,mode:Mode?=Mode.AUTOMATIC,
        role:Boolean=true,permission:Boolean=true,foreground:Boolean=true,free:Boolean=true,network:Boolean=true)=
        AutomaticForwardPolicy.eligible(global,technical,consent,mode,role,permission,foreground,free,network)
    @Test fun exactHomeNetwork(){assertEquals("25001",AutomaticForwardPolicy.homeNetwork("25001","25001",false,true))}
    @Test fun unknownRoamingOrServiceRejected(){assertNull(AutomaticForwardPolicy.homeNetwork("25001","25001",null,true));assertNull(AutomaticForwardPolicy.homeNetwork("25001","25001",false,null));assertNull(AutomaticForwardPolicy.homeNetwork("25001","25001",false,false))}
    @Test fun roamingDifferentNetworkOrInvalidCodeRejected(){assertNull(AutomaticForwardPolicy.homeNetwork("25001","25001",true,true));assertNull(AutomaticForwardPolicy.homeNetwork("25002","25001",false,true));assertNull(AutomaticForwardPolicy.homeNetwork("x","x",false,true))}
    @Test fun globalTechnicalAndCostConsentRequired(){assertTrue(allowed());assertFalse(allowed(global=false));assertFalse(allowed(technical=false));assertFalse(allowed(consent=false))}
    @Test fun modesAndSessionGuards(){for(mode in listOf(Mode.SIM_ONLY,Mode.P2P_ONLY,null))assertFalse(allowed(mode=mode));assertFalse(allowed(role=false));assertFalse(allowed(permission=false));assertFalse(allowed(foreground=false));assertFalse(allowed(free=false));assertFalse(allowed(network=false))}
    @Test fun invalidOrUnlinkedCannotArm(){assertFalse(tracker.arm(row.copy(peerLink=null),"sim1","25001",5,"call",100L));assertFalse(tracker.arm(row.copy(number="*100#"),"sim1","25001",5,"call",100L))}
    @Test fun terminalExactAttemptOnly(){arm();assertNull(terminal(gen=6));arm();assertNull(terminal(id="other"));arm();assertNull(terminal(link=peer.copy(createdAt=2L)))}
    @Test fun noIncomingInactiveConnectedOrNontechnical(){arm();assertNull(terminal(out=false));arm();assertNull(terminal(active=false));arm();assertNull(terminal(connected=1L));arm();assertNull(terminal(technical=false))}
    @Test fun terminalCannotBeConsumedTwice(){arm();assertNotNull(terminal());assertNull(terminal())}
    @Test fun timeoutAndRollbackRejected(){arm();assertNull(terminal(now=120_101L));arm();assertNull(terminal(now=99L))}
    @Test fun releaseGenerationMustAdvanceExactlyOnce(){arm();val permit=terminal()!!;assertNull(tracker.publish(permit,7,200L))}
    @Test fun reserveAndTakeOnlyOnce(){val o=offer();assertFalse(tracker.take(o,200L));assertTrue(tracker.reserve(o,200L));assertFalse(tracker.reserve(o,201L));assertTrue(tracker.take(o,5200L));assertFalse(tracker.take(o,5201L))}
    @Test fun lateReservationAndExpiredTakeRejected(){val o=offer();assertFalse(tracker.reserve(o,15200L));assertTrue(tracker.reserve(o,200L));assertFalse(tracker.take(o,20200L))}
    @Test fun clearedOrReplacedOfferRejected(){val old=offer();val fresh=offer();assertFalse(tracker.reserve(old,200L));assertTrue(tracker.reserve(fresh,200L));tracker.clear();assertFalse(tracker.take(fresh,5200L))}
    @Test fun exactAccountNumberAndNetworkPreserved(){val o=offer();assertEquals(row,o.permit.row);assertEquals("sim1",o.permit.account);assertEquals("25001",o.permit.network)}
}
