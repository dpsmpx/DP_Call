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
    @Test fun participantsCannotBePairedAsIndependentCalls(){
        val a=c(1,ManagedCallPhase.ACTIVE).copy(hasParent=true)
        val b=c(2,ManagedCallPhase.HOLDING)
        assertFalse(ManagedConferencePolicy.permits(a,b,setOf(b.id)))
        assertFalse(ManagedConferencePolicy.permits(b,a,setOf(a.id)))
    }
    @Test fun conferenceCommandsRequireActualCapabilities(){
        val root=c(1,ManagedCallPhase.ACTIVE).copy(conference=true)
        assertFalse(root.permits(ManagedCallAction.MERGE_CONFERENCE))
        assertFalse(root.permits(ManagedCallAction.SWAP_CONFERENCE))
        assertTrue(root.copy(canMergeConference=true).permits(ManagedCallAction.MERGE_CONFERENCE))
        assertTrue(root.copy(canSwapConference=true).permits(ManagedCallAction.SWAP_CONFERENCE))
        assertFalse(root.copy(hasParent=true,canSwapConference=true).permits(ManagedCallAction.SWAP_CONFERENCE))
        assertFalse(root.copy(phase=ManagedCallPhase.DISCONNECTED,canMergeConference=true).permits(ManagedCallAction.MERGE_CONFERENCE))
    }
    @Test fun separationRequiresParentAndConnectedPhase(){
        val child=c(1,ManagedCallPhase.HOLDING).copy(hasParent=true,canSeparateConference=true)
        assertTrue(child.permits(ManagedCallAction.SEPARATE_CONFERENCE))
        assertFalse(child.copy(hasParent=false).permits(ManagedCallAction.SEPARATE_CONFERENCE))
        assertFalse(child.copy(canSeparateConference=false).permits(ManagedCallAction.SEPARATE_CONFERENCE))
        assertFalse(child.copy(phase=ManagedCallPhase.RINGING).permits(ManagedCallAction.SEPARATE_CONFERENCE))
    }
    @Test fun notificationPrefersParentButStillPrioritizesRinging(){
        val child=c(1,ManagedCallPhase.ACTIVE).copy(hasParent=true)
        val root=c(2,ManagedCallPhase.ACTIVE).copy(conference=true)
        val ringing=c(3,ManagedCallPhase.RINGING)
        assertEquals(root,ManagedCallPresentation.target(listOf(child,root)))
        assertEquals(ringing,ManagedCallPresentation.target(listOf(child,root,ringing)))
        assertFalse(ManagedCallPresentation.notificationActionAllowed(listOf(child,root),child.id,ManagedCallAction.HANG_UP))
        assertFalse(ManagedCallPresentation.notificationActionAllowed(listOf(root),root.id,ManagedCallAction.SWAP_CONFERENCE))
    }
    @Test fun ringingNotMergeable(){
        val a=c(1,ManagedCallPhase.RINGING);val b=c(2,ManagedCallPhase.ACTIVE)
        assertFalse(ManagedConferencePolicy.permits(a,b,setOf(b.id)))
        assertFalse(ManagedConferencePolicy.permits(b,a,setOf(a.id)))
    }
}
