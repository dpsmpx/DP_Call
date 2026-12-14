// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import com.dpsmpx.dpcall.archive.ManagedCallPhase.*
import com.dpsmpx.dpcall.archive.ContactRoutePolicy.Mode

class AutomaticReversePolicyTest{
    private val peer=PhonePeerLink("A".repeat(51)+"0",1L)
    private val number="+15550102030"
    private val tracker=SimFallbackTracker()
    private fun offer(auto:Boolean=true,cause:FallbackCause=FallbackCause.TECHNICAL):SimFallbackTracker.Offer{
        val token=UUID.randomUUID();val id=UUID.randomUUID()
        tracker.arm(number,peer,2,100L,token,FallbackReasons(true,true,false),auto)
        tracker.observe(id,token,number,DIALING,true,true,true,true,null,true,200L)
        tracker.observe(id,token,number,DISCONNECTED,true,true,true,true,cause,true,300L,FallbackReasons(true,true,false))
        return tracker.removed(id,true,400L)!!
    }
    private fun allowed(offer:SimFallbackTracker.Offer=offer(),now:Long=5400L,global:Boolean=true,
        technical:Boolean=true,mode:Mode?=Mode.PREFER_SIM,role:Boolean=true,free:Boolean=true,foreground:Boolean=true,
        epoch:Boolean=true,identity:Boolean=true,online:Boolean=true,mic:Boolean=true)=
        AutomaticReversePolicy.canContinue(offer,now,global,technical,mode,role,free,foreground,epoch,identity,online,mic)
    @Test fun noGlobalOptIn(){assertFalse(AutomaticReversePolicy.consentAvailable(false,true,peer,Mode.AUTOMATIC))}
    @Test fun noTechnicalOptIn(){assertFalse(AutomaticReversePolicy.consentAvailable(true,false,peer,Mode.AUTOMATIC))}
    @Test fun exactScopedPeerRequired(){assertFalse(AutomaticReversePolicy.consentAvailable(true,true,null,Mode.AUTOMATIC))}
    @Test fun singleTransportOrUnknownModeRejected(){for(mode in listOf(Mode.SIM_ONLY,Mode.P2P_ONLY,null))assertFalse(AutomaticReversePolicy.consentAvailable(true,true,peer,mode))}
    @Test fun noPerAttemptConsent(){val o=offer(false);assertFalse(tracker.beginAutomatic(o,400L));assertFalse(allowed(o))}
    @Test fun busyCannotAutomaticallyRetry(){val o=offer(cause=FallbackCause.BUSY);assertFalse(tracker.beginAutomatic(o,400L));assertFalse(allowed(o))}
    @Test fun technicalOneReservationOnly(){val o=offer();assertTrue(tracker.beginAutomatic(o,400L));assertFalse(tracker.beginAutomatic(o,401L));assertTrue(allowed(o))}
    @Test fun staleOfferCannotBegin(){val o=offer();assertFalse(tracker.beginAutomatic(o,8401L));assertFalse(tracker.beginAutomatic(o,399L))}
    @Test fun exactStartWindow(){val o=offer();assertTrue(tracker.beginAutomatic(o,8400L))}
    @Test fun consumeOnce(){val o=offer();assertTrue(tracker.beginAutomatic(o,400L));assertTrue(tracker.take(o,5400L));assertFalse(tracker.take(o,5401L));assertFalse(tracker.beginAutomatic(o,5401L))}
    @Test fun replacedOfferCannotReserve(){val old=offer();val fresh=offer();assertFalse(tracker.beginAutomatic(old,400L));assertTrue(tracker.beginAutomatic(fresh,400L))}
    @Test fun globalOrReasonRevocationRejected(){val o=offer();assertFalse(allowed(o,global=false));assertFalse(allowed(o,technical=false))}
    @Test fun roleSessionForegroundEpochGuards(){val o=offer();assertFalse(allowed(o,role=false));assertFalse(allowed(o,free=false));assertFalse(allowed(o,foreground=false));assertFalse(allowed(o,epoch=false))}
    @Test fun identityNetworkAndMicrophoneGuards(){val o=offer();assertFalse(allowed(o,identity=false));assertFalse(allowed(o,online=false));assertFalse(allowed(o,mic=false))}
    @Test fun deadlineAndModeRechecked(){val o=offer();assertFalse(allowed(o,now=o.expires));assertFalse(allowed(o,mode=Mode.SIM_ONLY));assertFalse(allowed(o,now=399L))}
}
