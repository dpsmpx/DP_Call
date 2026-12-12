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
    @Test fun activeScreenOrdersIncomingBeforeOtherCalls(){
        val ringing=call(5,ManagedCallPhase.RINGING)
        val active=call(4,ManagedCallPhase.ACTIVE)
        val held=call(1,ManagedCallPhase.HOLDING)
        val outgoing=call(3,ManagedCallPhase.DIALING)
        val ended=call(2,ManagedCallPhase.DISCONNECTED)
        assertEquals(listOf(ringing,active,outgoing,held,ended),
            ManagedCallPresentation.ordered(listOf(ended,held,outgoing,active,ringing)))
    }
    @Test fun audioRequiresEligiblePhaseAndIdlePeer(){
        for(phase in ManagedCallPhase.entries){
            val calls=listOf(call(1,phase))
            assertEquals(phase in setOf(ManagedCallPhase.ACTIVE,ManagedCallPhase.DIALING,ManagedCallPhase.CONNECTING),
                ManagedCallPresentation.audioAllowed(calls,true))
            assertFalse(ManagedCallPresentation.audioAllowed(calls,false))
        }
        assertFalse(ManagedCallPresentation.audioAllowed(emptyList(),true))
    }
    @Test fun globalAudioDisabledForUnreadableOrAmbiguousCalls(){
        val active=call(1,ManagedCallPhase.ACTIVE)
        assertFalse(ManagedCallPresentation.audioAllowed(listOf(active,call(2,ManagedCallPhase.UNKNOWN)),true))
        assertFalse(ManagedCallPresentation.audioAllowed(listOf(active,call(2,ManagedCallPhase.CONNECTING)),true))
        assertTrue(ManagedCallPresentation.audioAllowed(listOf(active,call(2,ManagedCallPhase.HOLDING)),true))
        assertTrue(ManagedCallPresentation.audioAllowed(listOf(active,call(2,ManagedCallPhase.ACTIVE).copy(hasParent=true)),true))
        assertFalse(ManagedCallPresentation.audioAllowed(listOf(active.copy(hasParent=true)),true))
    }
    @Test fun setupHiddenWhileCallPresentOrLocked(){
        assertTrue(ManagedCallPresentation.setupVisible(emptyList(),false))
        assertFalse(ManagedCallPresentation.setupVisible(emptyList(),true))
        assertFalse(ManagedCallPresentation.setupVisible(listOf(call(1,ManagedCallPhase.RINGING)),false))
    }
    @Test fun contactLabelsRequireVisibleNumberAndStripControlCharacters(){
        assertNull(ManagedCallPrivacy.contactLabel(null,"Alice"))
        assertNull(ManagedCallPrivacy.contactLabel("123","123"))
        assertNull(ManagedCallPrivacy.contactLabel("123","   "))
        assertEquals("Alice",ManagedCallPrivacy.contactLabel("123"," A\u202Eli\nce "))
        assertEquals(128,ManagedCallPrivacy.contactLabel("123","a".repeat(1000))?.length)
    }
    @Test fun directionAndContactDoNotAlterCommandPermissions(){
        val original=call(1,ManagedCallPhase.RINGING)
        val enriched=original.copy(direction=ManagedCallDirection.INCOMING,contactName="Alice")
        for(action in ManagedCallAction.entries)assertEquals(original.permits(action),enriched.permits(action))
    }
    @Test fun notificationNeverTargetsConferenceChild(){
        val child=call(1,ManagedCallPhase.ACTIVE).copy(hasParent=true)
        val root=call(2,ManagedCallPhase.HOLDING).copy(conference=true,participantCount=1)
        assertEquals(root,ManagedCallPresentation.target(listOf(child,root)))
        assertNull(ManagedCallPresentation.target(listOf(child)))
        assertFalse(ManagedCallPresentation.notificationActionAllowed(listOf(child,root),child.id,ManagedCallAction.HANG_UP))
        assertFalse(ManagedCallPresentation.screenAllowed(UUID(1,1),listOf(child,root),UUID(1,1),child.id))
    }
    @Test fun pendingIncomingScreenMayRemainVisibleButCannotWakeAgain(){
        val owner=UUID(1,1)
        for(action in listOf(ManagedCallAction.ANSWER,ManagedCallAction.REJECT)){
            val incoming=call(1,ManagedCallPhase.RINGING).copy(pendingCommand=action)
            assertTrue(ManagedCallPresentation.mayShowLocked(owner,listOf(incoming),owner,incoming.id))
            assertFalse(ManagedCallPresentation.mayWakeScreen(owner,listOf(incoming),owner,incoming.id))
        }
    }
    @Test fun staleOrTerminalScreenNeverShowsOverKeyguard(){
        val owner=UUID(1,1);val incoming=call(1,ManagedCallPhase.RINGING)
        assertFalse(ManagedCallPresentation.mayShowLocked(owner,listOf(incoming),UUID(1,2),incoming.id))
        assertFalse(ManagedCallPresentation.mayShowLocked(owner,listOf(incoming.copy(phase=ManagedCallPhase.ACTIVE)),owner,incoming.id))
        assertFalse(ManagedCallPresentation.mayShowLocked(owner,listOf(incoming.copy(hasParent=true)),owner,incoming.id))
    }
    @Test fun bindingWithEmptySnapshotDoesNotExposeSetup(){
        assertFalse(ManagedCallPresentation.setupVisible(emptyList(),false,UUID(1,1)))
        assertTrue(ManagedCallPresentation.setupVisible(emptyList(),false,null))
    }
    @Test fun audioDisabledDuringPendingLifecycleTransition(){
        val a=call(1,ManagedCallPhase.ACTIVE)
        val b=call(2,ManagedCallPhase.RINGING)
        assertTrue(ManagedCallPresentation.audioAllowed(listOf(a,b),true))
        assertFalse(ManagedCallPresentation.audioAllowed(listOf(a.copy(pendingCommand=ManagedCallAction.HOLD),b),true))
        assertFalse(ManagedCallPresentation.audioAllowed(listOf(a,b.copy(pendingCommand=ManagedCallAction.ANSWER)),true))
    }
    @Test fun pendingRootNotificationCannotOperateOnChild(){
        val root=call(1,ManagedCallPhase.ACTIVE).copy(pendingCommand=ManagedCallAction.HANG_UP)
        val child=call(2,ManagedCallPhase.ACTIVE).copy(hasParent=true)
        assertFalse(ManagedCallPresentation.notificationActionAllowed(listOf(root,child),root.id,ManagedCallAction.HANG_UP))
        assertFalse(ManagedCallPresentation.notificationActionAllowed(listOf(root,child),child.id,ManagedCallAction.HANG_UP))
    }
    @Test fun ambiguousEndpointRejected(){
        val e=ManagedAudioEndpoint("bt",ManagedAudioKind.BLUETOOTH)
        assertFalse(ManagedAudioSnapshot(available=listOf(e,e)).permitsRoute("bt"))
    }
}
