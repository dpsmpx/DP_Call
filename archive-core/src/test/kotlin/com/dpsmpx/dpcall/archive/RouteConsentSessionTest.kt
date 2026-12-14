// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import com.dpsmpx.dpcall.archive.ManagedCallPhase.*

class RouteConsentSessionTest{
    @Test fun staleRenderCannotApprove(){val s=RouteConsentSession<String>();val old=s.revision;s.change(old);assertFalse(s.approve(old,"A"))}
    @Test fun approvalBoundToExactTarget(){val s=RouteConsentSession<String>();s.approve(0,"A");assertFalse(s.claim(s.revision,"B"));assertTrue(s.claim(s.revision,"A"))}
    @Test fun approvalConsumedOnce(){val s=RouteConsentSession<String>();s.approve(0,"A");assertTrue(s.claim(s.revision,"A"));assertFalse(s.claim(s.revision,"A"))}
    @Test fun changeAndReturnCannotReviveApproval(){val s=RouteConsentSession<String>();s.approve(0,"A");val old=s.revision;s.change(old);s.change(s.revision);assertFalse(s.claim(old,"A"));assertFalse(s.claim(s.revision,"A"))}
    @Test fun cancellationRevokes(){val s=RouteConsentSession<String>();s.approve(0,"A");s.approve(s.revision,null);assertFalse(s.claim(s.revision,"A"))}
    @Test fun gateMutualExclusion(){val g=RouteChoiceGate();val a=g.begin()!!;assertNull(g.begin());g.end(a);assertNotNull(g.begin())}
    @Test fun staleCompletionCannotUnlockNewOwner(){val g=RouteChoiceGate();val a=g.begin()!!;g.invalidate();val b=g.begin()!!;g.end(a);assertTrue(g.owns(b));assertNull(g.begin())}
    @Test fun disposalInvalidatesGate(){val g=RouteChoiceGate();val a=g.begin()!!;g.invalidate();assertFalse(g.owns(a))}
    private val peer=PhonePeerLink("A".repeat(51)+"0",1L)
    private val number="+15550102030"
    private val row=PhoneContactCandidate("A",number,PhoneContactSource.MANUAL,peerLink=peer)
    private fun forward(t:AutomaticForwardTracker<String>):AutomaticForwardTracker.Offer<String>{
        assertTrue(t.arm(row,"sim","25001",1,"call",100L))
        val p=t.terminal(1,"call",peer,true,true,0L,true,200L)!!
        return t.publish(p,2,200L)!!
    }
    @Test fun terminalPermitCannotRepublish(){val t=AutomaticForwardTracker<String>();val o=forward(t);assertNull(t.publish(o.permit,2,201L));assertSame(o,t.offer)}
    @Test fun consumedPermitCannotRepublish(){val t=AutomaticForwardTracker<String>();val o=forward(t);assertTrue(t.reserve(o,200L));assertTrue(t.take(o,5200L));assertNull(t.publish(o.permit,2,5201L))}
    @Test fun forwardMustWaitFullCountdown(){val t=AutomaticForwardTracker<String>();val o=forward(t);assertTrue(t.reserve(o,200L));assertFalse(t.take(o,5199L));assertTrue(t.take(o,5200L))}
    @Test fun invalidGenerationCannotBeRetriedWithSamePermit(){val t=AutomaticForwardTracker<String>();t.arm(row,"sim","25001",1,"call",100L);val p=t.terminal(1,"call",peer,true,true,0L,true,200L)!!;assertNull(t.publish(p,3,200L));assertNull(t.publish(p,2,201L))}
    private fun reverse(t:SimFallbackTracker):SimFallbackTracker.Offer{
        val token=UUID.randomUUID();val id=UUID.randomUUID()
        t.arm(number,peer,1,100L,token,automatic=true)
        t.observe(id,token,number,DIALING,true,true,true,true,null,true,200L)
        t.observe(id,token,number,DISCONNECTED,true,true,true,true,FallbackCause.TECHNICAL,true,300L)
        return t.removed(id,true,400L)!!
    }
    @Test fun reverseRequiresReservation(){val t=SimFallbackTracker();val o=reverse(t);assertFalse(t.takeAutomatic(o,5400L))}
    @Test fun reverseMustWaitFullCountdown(){val t=SimFallbackTracker();val o=reverse(t);assertTrue(t.beginAutomatic(o,400L));assertFalse(t.takeAutomatic(o,5399L));assertTrue(t.takeAutomatic(o,5400L));assertFalse(t.takeAutomatic(o,5401L))}
    @Test fun reverseManualCancelPreventsAutomatic(){val t=SimFallbackTracker();val o=reverse(t);assertTrue(t.beginAutomatic(o,400L));assertTrue(t.take(o,401L));assertFalse(t.takeAutomatic(o,5400L))}
}
