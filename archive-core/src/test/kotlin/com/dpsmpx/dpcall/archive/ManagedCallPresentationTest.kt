// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ManagedCallPresentationTest{
    private fun call(n:Long,p:ManagedCallPhase)=ManagedCallSnapshot(UUID(0,n),p)
    @Test fun incomingTakesPriorityOverOngoing(){
        val active=call(1,ManagedCallPhase.ACTIVE);val ringing=call(2,ManagedCallPhase.RINGING)
        assertEquals(ringing,ManagedCallPresentation.target(listOf(active,ringing)))
    }
    @Test fun deterministicTargetAcrossReordering(){
        val a=call(1,ManagedCallPhase.RINGING);val b=call(2,ManagedCallPhase.RINGING)
        assertEquals(a,ManagedCallPresentation.target(listOf(b,a)))
        assertEquals(a,ManagedCallPresentation.target(listOf(a,b)))
    }
    @Test fun terminalAndUnknownNeverCreateNotification(){
        assertNull(ManagedCallPresentation.target(listOf(call(1,ManagedCallPhase.DISCONNECTED),call(2,ManagedCallPhase.UNKNOWN),call(3,ManagedCallPhase.DISCONNECTING))))
    }
    @Test fun staleNotificationCannotActOnDifferentCall(){
        val active=call(1,ManagedCallPhase.ACTIVE);val ringing=call(2,ManagedCallPhase.RINGING)
        val calls=listOf(active,ringing)
        assertFalse(ManagedCallPresentation.notificationActionAllowed(calls,active.id,ManagedCallAction.HANG_UP))
        assertTrue(ManagedCallPresentation.notificationActionAllowed(calls,ringing.id,ManagedCallAction.ANSWER))
        assertFalse(ManagedCallPresentation.notificationActionAllowed(listOf(active),ringing.id,ManagedCallAction.ANSWER))
    }
    @Test fun actionMustBeValidForCurrentPhase(){
        val active=call(1,ManagedCallPhase.ACTIVE)
        assertFalse(ManagedCallPresentation.notificationActionAllowed(listOf(active),active.id,ManagedCallAction.ANSWER))
        assertFalse(ManagedCallPresentation.notificationActionAllowed(listOf(active),active.id,ManagedCallAction.DTMF))
        assertTrue(ManagedCallPresentation.notificationActionAllowed(listOf(active),active.id,ManagedCallAction.HANG_UP))
    }
    @Test fun routeMustBeAvailableAndDifferent(){
        val s=ManagedAudioSnapshot("ear",listOf(ManagedAudioEndpoint("ear",ManagedAudioKind.EARPIECE),
            ManagedAudioEndpoint("speaker",ManagedAudioKind.SPEAKER)))
        assertTrue(s.permitsRoute("speaker"));assertFalse(s.permitsRoute("ear"));assertFalse(s.permitsRoute("missing"))
    }
    @Test fun ambiguousEndpointRejected(){
        val e=ManagedAudioEndpoint("bt",ManagedAudioKind.BLUETOOTH)
        assertFalse(ManagedAudioSnapshot(available=listOf(e,e)).permitsRoute("bt"))
    }
}
