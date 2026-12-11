// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ManagedConferencePolicyTest{
    private fun c(n:Long,p:ManagedCallPhase)=ManagedCallSnapshot(UUID(0,n),p)
    @Test fun activeAndHeldAdvertisedPair(){
        val a=c(1,ManagedCallPhase.ACTIVE);val b=c(2,ManagedCallPhase.HOLDING)
        assertTrue(ManagedConferencePolicy.permits(a,b,setOf(b.id)))
    }
    @Test fun neverMergeUnadvertisedOrSelf(){
        val a=c(1,ManagedCallPhase.ACTIVE);val b=c(2,ManagedCallPhase.HOLDING)
        assertFalse(ManagedConferencePolicy.permits(a,b,emptySet()))
        assertFalse(ManagedConferencePolicy.permits(a,a,setOf(a.id)))
    }
    @Test fun staleTargetStateRejected(){
        val a=c(1,ManagedCallPhase.ACTIVE);val b=c(2,ManagedCallPhase.DISCONNECTED)
        assertFalse(ManagedConferencePolicy.permits(a,b,setOf(b.id)))
    }
    @Test fun ringingNotMergeable(){
        val a=c(1,ManagedCallPhase.RINGING);val b=c(2,ManagedCallPhase.ACTIVE)
        assertFalse(ManagedConferencePolicy.permits(a,b,setOf(b.id)))
        assertFalse(ManagedConferencePolicy.permits(b,a,setOf(a.id)))
    }
}
