// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import com.dpsmpx.dpcall.archive.FallbackCause.*
import com.dpsmpx.dpcall.archive.ManagedCallPhase.*

class FallbackCausePolicyTest {
    private val defaults=FallbackReasons()
    private val all=FallbackReasons(true,true,true)
    @Test fun defaultsTechnicalOnly(){assertTrue(defaults.permits(TECHNICAL));assertFalse(defaults.permits(BUSY));assertFalse(defaults.permits(REJECTED))}
    @Test fun independentReasons(){assertTrue(FallbackReasons(false,true,false).permits(BUSY));assertFalse(FallbackReasons(false,true,false).permits(TECHNICAL))}
    @Test fun unknownNeverPermitted(){assertFalse(all.permits(null))}
    @Test fun intersectionCannotExpandPermission(){assertEquals(FallbackReasons(false,true,false),all.intersect(FallbackReasons(false,true,false)));assertFalse(defaults.intersect(all).permits(BUSY))}
    @Test fun exactSimCauses(){assertEquals(TECHNICAL,FallbackCausePolicy.sim(true,false));assertEquals(BUSY,FallbackCausePolicy.sim(false,true));assertNull(FallbackCausePolicy.sim(false,false));assertNull(FallbackCausePolicy.sim(true,true))}
    @Test fun peerBusyAndRejectRequireOptIn(){for(cause in listOf(BUSY,REJECTED)){assertNull(FallbackCausePolicy.peerTerminal(true,true,0L,7L,cause,defaults));assertEquals(7L,FallbackCausePolicy.peerTerminal(true,true,0L,7L,cause,all))}}
    @Test fun connectedIncomingInactiveOrMissingIdentityRejected(){assertNull(FallbackCausePolicy.peerTerminal(true,true,1L,7L,BUSY,all));assertNull(FallbackCausePolicy.peerTerminal(false,true,0L,7L,BUSY,all));assertNull(FallbackCausePolicy.peerTerminal(true,false,0L,7L,BUSY,all));assertNull(FallbackCausePolicy.peerTerminal(true,true,0L,null,BUSY,all))}
    private fun trial(initial:FallbackReasons,live:FallbackReasons,cause:FallbackCause,change:FallbackCause?=null):SimFallbackTracker.Offer?{
        val tracker=SimFallbackTracker()
        val token=UUID.randomUUID();val id=UUID.randomUUID();val n="+15550102030"
        tracker.arm(n,PhonePeerLink("A".repeat(51)+"0",1L),3,0L,token,initial)
        tracker.observe(id,token,n,DIALING,true,true,true,true,null,true,10L,live)
        tracker.observe(id,token,n,DISCONNECTED,true,true,true,true,cause,true,20L,live)
        if(change!=null)tracker.observe(id,token,n,DISCONNECTED,true,true,true,true,change,true,21L,live)
        return tracker.removed(id,true,30L)
    }
    @Test fun simBusyExplicitOnly(){assertNull(trial(defaults,all,BUSY));assertEquals(BUSY,trial(all,all,BUSY)?.cause)}
    @Test fun revokedReasonRejectsOffer(){assertNull(trial(all,defaults,BUSY))}
    @Test fun laterOptInCannotAuthorizeOldAttempt(){assertNull(trial(defaults,all,BUSY))}
    @Test fun contradictoryTerminalCauseRejected(){assertNull(trial(all,all,BUSY,TECHNICAL))}
    @Test fun technicalStillWorks(){assertEquals(TECHNICAL,trial(defaults,defaults,TECHNICAL)?.cause)}
    @Test fun disabledAttemptNotArmed(){assertNull(SimFallbackTracker().arm("+15550102030",PhonePeerLink("A".repeat(51)+"0",1L),1,0L,UUID.randomUUID(),FallbackReasons(false,false,false)))}
}
