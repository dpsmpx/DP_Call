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
    @Test fun notificationScreenRequiresMatchingServiceAndLiveCall(){
        val owner=UUID(1,1);val active=call(1,ManagedCallPhase.ACTIVE)
        assertTrue(ManagedCallPresentation.screenAllowed(owner,listOf(active),owner,active.id))
        assertFalse(ManagedCallPresentation.screenAllowed(owner,listOf(active),UUID(1,2),active.id))
        assertFalse(ManagedCallPresentation.screenAllowed(owner,listOf(active),owner,UUID(0,2)))
        assertFalse(ManagedCallPresentation.screenAllowed(owner,listOf(active),owner,null))
        assertFalse(ManagedCallPresentation.screenAllowed(null,listOf(active),null,active.id))
    }
    @Test fun screenClosesWhenCallEndsEvenIfAnotherCallRemains(){
        val owner=UUID(1,1);val ended=call(1,ManagedCallPhase.DISCONNECTED)
        assertFalse(ManagedCallPresentation.screenAllowed(owner,listOf(ended,call(2,ManagedCallPhase.ACTIVE)),owner,ended.id))
        assertFalse(ManagedCallPresentation.screenAllowed(owner,emptyList(),owner,ended.id))
    }
    @Test fun onlyCurrentRingingTargetMayWakeScreen(){
        val owner=UUID(1,1);val a=call(1,ManagedCallPhase.RINGING);val b=call(2,ManagedCallPhase.RINGING)
        assertTrue(ManagedCallPresentation.mayWakeScreen(owner,listOf(b,a),owner,a.id))
        assertFalse(ManagedCallPresentation.mayWakeScreen(owner,listOf(b,a),owner,b.id))
        assertFalse(ManagedCallPresentation.mayWakeScreen(owner,listOf(a.copy(phase=ManagedCallPhase.ACTIVE)),owner,a.id))
        assertFalse(ManagedCallPresentation.mayWakeScreen(owner,listOf(a),UUID(1,2),a.id))
    }
    @Test fun ambiguousEndpointRejected(){
        val e=ManagedAudioEndpoint("bt",ManagedAudioKind.BLUETOOTH)
        assertFalse(ManagedAudioSnapshot(available=listOf(e,e)).permitsRoute("bt"))
    }
}
