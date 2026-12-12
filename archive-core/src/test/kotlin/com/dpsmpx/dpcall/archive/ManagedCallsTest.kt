// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class ManagedCallsTest {
    private class Fake(var phase:ManagedCallPhase=ManagedCallPhase.NEW,var hold:Boolean=false):ManagedCallPort {
        val actions=mutableListOf<Pair<ManagedCallAction,Char?>>()
        var stops=0
        var fail=false
        var unreadable=false
        var wrongId=false
        var stopFails=false
        override fun read(id:UUID):ManagedCallSnapshot{
            if(unreadable)error("read failed")
            return ManagedCallSnapshot(if(wrongId)UUID(0,0)else id,phase,number="123",canHold=hold)
        }
        override fun perform(action:ManagedCallAction,digit:Char?){if(fail)error("system rejected");actions.add(action to digit)}
        override fun stopTone(){stops++;if(stopFails)error("stop failed")}
    }
    @Test fun incomingRequiresRinging() {
        val p=Fake(ManagedCallPhase.RINGING);val r=ManagedCallRegistry();val id=r.attach(p)
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.ANSWER))
        assertEquals(ManagedDispatch.UNAVAILABLE,r.dispatch(id,ManagedCallAction.REJECT))
        p.phase=ManagedCallPhase.ACTIVE
        assertEquals(ManagedDispatch.UNAVAILABLE,r.dispatch(id,ManagedCallAction.ANSWER))
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.HANG_UP))
        assertEquals(2,p.actions.size)
    }
    @Test fun liveCapabilitiesAndStateAreRechecked() {
        val p=Fake(ManagedCallPhase.ACTIVE,true);val r=ManagedCallRegistry();val id=r.attach(p)
        assertTrue(r.snapshots().single().canHold)
        p.hold=false
        assertEquals(ManagedDispatch.UNAVAILABLE,r.dispatch(id,ManagedCallAction.HOLD))
        p.hold=true
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.HOLD))
        p.phase=ManagedCallPhase.HOLDING
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.RESUME))
    }
    @Test fun dtmfOnlyActiveAndValid() {
        val p=Fake(ManagedCallPhase.ACTIVE);val r=ManagedCallRegistry();val id=r.attach(p)
        assertEquals(ManagedDispatch.INVALID,r.dispatch(id,ManagedCallAction.DTMF,'A'))
        assertEquals(ManagedDispatch.INVALID,r.dispatch(id,ManagedCallAction.DTMF))
        assertEquals(ManagedDispatch.INVALID,r.dispatch(id,ManagedCallAction.HANG_UP,'1'))
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.DTMF,'#'))
        p.phase=ManagedCallPhase.HOLDING
        r.refresh(id);assertEquals(1,p.stops)
        assertEquals(ManagedDispatch.UNAVAILABLE,r.dispatch(id,ManagedCallAction.DTMF,'1'))
    }
    @Test fun removalAndClearDoNotHangUp() {
        val r=ManagedCallRegistry();val a=Fake();val b=Fake();val id=r.attach(a);r.attach(b)
        r.detach(id)
        assertEquals(ManagedDispatch.STALE,r.dispatch(id,ManagedCallAction.HANG_UP))
        assertEquals(1,r.snapshots().size)
        r.clear();assertTrue(r.snapshots().isEmpty())
        assertEquals(1,a.stops);assertEquals(1,b.stops)
        assertTrue(a.actions.isEmpty()&&b.actions.isEmpty())
    }
    @Test fun multipleCallsKeepIndependentIdentity() {
        val r=ManagedCallRegistry();val a=Fake(ManagedCallPhase.RINGING);val b=Fake(ManagedCallPhase.ACTIVE)
        val x=r.attach(a);val y=r.attach(b)
        assertNotEquals(x,y)
        assertEquals(ManagedDispatch.SENT,r.dispatch(y,ManagedCallAction.HANG_UP))
        assertTrue(a.actions.isEmpty());assertEquals(1,b.actions.size)
        assertThrows(IllegalArgumentException::class.java){r.attach(a)}
    }
    @Test fun restrictedCallerPresentationAndInvalidInput() {
        assertNull(ManagedCallPrivacy.visibleNumber("+79991234567",false))
        assertNull(ManagedCallPrivacy.visibleNumber("*100#",true))
        assertNull(ManagedCallPrivacy.visibleNumber("sip:someone",true))
        assertEquals("+79991234567",ManagedCallPrivacy.visibleNumber("+7 (999) 123-45-67",true))
    }
    @Test fun unreadableCallRemainsOccupiedWithoutStaleIdentity(){
        val p=Fake(ManagedCallPhase.ACTIVE,true);val r=ManagedCallRegistry();val id=r.attach(p)
        assertEquals("123",r.snapshots().single().number)
        p.unreadable=true
        assertEquals(ManagedCallSnapshot(id,ManagedCallPhase.UNKNOWN),r.snapshots().single())
        assertEquals(ManagedDispatch.FAILED,r.dispatch(id,ManagedCallAction.HANG_UP))
        assertTrue(p.actions.isEmpty())
        p.unreadable=false
        assertEquals(ManagedCallPhase.ACTIVE,r.snapshots().single().phase)
    }
    @Test fun unreadableBindingDoesNotHideHealthyPeer(){
        val r=ManagedCallRegistry();val broken=Fake();val good=Fake(ManagedCallPhase.RINGING)
        val a=r.attach(broken);val b=r.attach(good);broken.unreadable=true;broken.stopFails=true
        assertEquals(listOf(a,b),r.snapshots().map{it.id})
        assertEquals(ManagedDispatch.SENT,r.dispatch(b,ManagedCallAction.ANSWER))
        r.clear();assertTrue(r.snapshots().isEmpty())
    }
    @Test fun wrongIdentityNeverExposesCapabilitiesAndStopsTone(){
        val r=ManagedCallRegistry();val p=Fake(ManagedCallPhase.ACTIVE,true);val id=r.attach(p)
        p.wrongId=true
        r.refresh(id);assertEquals(1,p.stops)
        assertEquals(ManagedCallSnapshot(id,ManagedCallPhase.UNKNOWN),r.snapshots().single())
        assertEquals(ManagedDispatch.UNAVAILABLE,r.dispatch(id,ManagedCallAction.HOLD))
        assertTrue(p.actions.isEmpty())
    }
    @Test fun notificationTargetIsReadLiveBeforeDispatch(){
        val r=ManagedCallRegistry();val first=Fake(ManagedCallPhase.ACTIVE);val second=Fake(ManagedCallPhase.HOLDING)
        val a=r.attach(first);val b=r.attach(second)
        assertEquals(a,ManagedCallPresentation.target(r.snapshots())!!.id)
        second.phase=ManagedCallPhase.RINGING
        assertEquals(ManagedDispatch.UNAVAILABLE,r.notificationDispatch(a,ManagedCallAction.HANG_UP))
        assertEquals(ManagedDispatch.SENT,r.notificationDispatch(b,ManagedCallAction.ANSWER))
        assertTrue(first.actions.isEmpty())
    }
    @Test fun failedReadAndDetachTryToStopToneWithoutDisconnect(){
        val r=ManagedCallRegistry();val p=Fake(ManagedCallPhase.ACTIVE);val id=r.attach(p)
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.DTMF,'1'))
        p.unreadable=true;p.stopFails=true
        assertEquals(ManagedDispatch.FAILED,r.dispatch(id,ManagedCallAction.HOLD))
        assertEquals(1,p.stops)
        r.detach(id);assertEquals(2,p.stops);assertEquals(1,p.actions.size)
    }
    @Test fun secondIncomingIdentifiedWithoutChangingFirstCall(){
        val r=ManagedCallRegistry();val a=Fake(ManagedCallPhase.ACTIVE,true);val b=Fake(ManagedCallPhase.RINGING)
        val first=r.attach(a);val second=r.attach(b)
        val rows=r.snapshots()
        assertTrue(ManagedCallPresentation.waiting(rows.single{it.id==second},rows))
        assertFalse(ManagedCallPresentation.waiting(rows.single{it.id==first},rows))
        assertEquals(ManagedDispatch.SENT,r.dispatch(second,ManagedCallAction.ANSWER))
        assertTrue(a.actions.isEmpty())
    }
    @Test fun resumeRequiresObservedHoldOfOtherRoot(){
        val r=ManagedCallRegistry();val a=Fake(ManagedCallPhase.ACTIVE,true);val b=Fake(ManagedCallPhase.HOLDING,true)
        val first=r.attach(a);val second=r.attach(b)
        assertEquals(ManagedDispatch.UNAVAILABLE,r.dispatch(second,ManagedCallAction.RESUME))
        assertEquals(ManagedDispatch.SENT,r.dispatch(first,ManagedCallAction.HOLD))
        assertEquals(ManagedDispatch.UNAVAILABLE,r.dispatch(second,ManagedCallAction.RESUME))
        a.phase=ManagedCallPhase.HOLDING
        assertEquals(ManagedDispatch.SENT,r.dispatch(second,ManagedCallAction.RESUME))
        assertEquals(listOf(ManagedCallAction.HOLD to null),a.actions)
        assertEquals(listOf(ManagedCallAction.RESUME to null),b.actions)
    }
    @Test fun resumeFailsClosedWhilePeerUnknownOrRinging(){
        val r=ManagedCallRegistry();val a=Fake(ManagedCallPhase.UNKNOWN);val b=Fake(ManagedCallPhase.HOLDING,true)
        r.attach(a);val second=r.attach(b)
        assertEquals(ManagedDispatch.UNAVAILABLE,r.dispatch(second,ManagedCallAction.RESUME))
        a.phase=ManagedCallPhase.RINGING
        assertEquals(ManagedDispatch.UNAVAILABLE,r.dispatch(second,ManagedCallAction.RESUME))
        assertTrue(b.actions.isEmpty())
        a.phase=ManagedCallPhase.DISCONNECTED
        assertEquals(ManagedDispatch.SENT,r.dispatch(second,ManagedCallAction.RESUME))
    }
    @Test fun audioTargetChangesOnlyWithObservedRootState(){
        val r=ManagedCallRegistry();val a=Fake(ManagedCallPhase.ACTIVE,true);val b=Fake(ManagedCallPhase.HOLDING,true)
        val first=r.attach(a);val second=r.attach(b)
        assertEquals(first,ManagedCallPresentation.audioTarget(r.snapshots(),true))
        a.phase=ManagedCallPhase.HOLDING
        assertNull(ManagedCallPresentation.audioTarget(r.snapshots(),true))
        b.phase=ManagedCallPhase.ACTIVE
        assertEquals(second,ManagedCallPresentation.audioTarget(r.snapshots(),true))
        assertNull(ManagedCallPresentation.audioTarget(r.snapshots(),false))
    }
    @Test fun duplicateAnswerAndRejectBlockedAcrossNotificationAndUi(){
        val p=Fake(ManagedCallPhase.RINGING);val r=ManagedCallRegistry();val id=r.attach(p)
        assertEquals(ManagedDispatch.SENT,r.notificationDispatch(id,ManagedCallAction.ANSWER))
        assertEquals(ManagedCallAction.ANSWER,r.snapshots().single().pendingCommand)
        assertEquals(ManagedDispatch.UNAVAILABLE,r.dispatch(id,ManagedCallAction.ANSWER))
        assertEquals(ManagedDispatch.UNAVAILABLE,r.notificationDispatch(id,ManagedCallAction.REJECT))
        assertEquals(1,p.actions.size)
        p.phase=ManagedCallPhase.ACTIVE
        assertNull(r.snapshots().single().pendingCommand)
    }
    @Test fun pendingHoldDoesNotOptimisticallyChangeState(){
        val p=Fake(ManagedCallPhase.ACTIVE,true);val r=ManagedCallRegistry();val id=r.attach(p)
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.HOLD))
        val row=r.snapshots().single()
        assertEquals(ManagedCallPhase.ACTIVE,row.phase)
        assertFalse(row.commandAllowed(ManagedCallAction.DTMF))
        assertEquals(ManagedDispatch.UNAVAILABLE,r.dispatch(id,ManagedCallAction.HOLD))
        p.phase=ManagedCallPhase.HOLDING
        assertNull(r.snapshots().single().pendingCommand)
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.RESUME))
    }
    @Test fun explicitHangupCanSupersedeHoldButNotRepeat(){
        val p=Fake(ManagedCallPhase.ACTIVE,true);val r=ManagedCallRegistry();val id=r.attach(p)
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.HOLD))
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.HANG_UP))
        assertEquals(ManagedDispatch.UNAVAILABLE,r.dispatch(id,ManagedCallAction.HANG_UP))
        assertEquals(ManagedCallAction.HANG_UP,r.snapshots().single().pendingCommand)
        p.phase=ManagedCallPhase.DISCONNECTING
        assertNull(r.snapshots().single().pendingCommand)
    }
    @Test fun timeoutDoesNotInventSuccessOrAutoRetry(){
        var now=100L
        val p=Fake(ManagedCallPhase.ACTIVE,true);val r=ManagedCallRegistry(elapsedMs={now});val id=r.attach(p)
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.HOLD))
        assertEquals(5000L,r.nextCommandTimeoutMs())
        now+=4999
        assertEquals(ManagedCallAction.HOLD,r.snapshots().single().pendingCommand)
        now++
        val row=r.snapshots().single()
        assertNull(row.pendingCommand);assertTrue(row.commandUnconfirmed)
        assertEquals(ManagedCallPhase.ACTIVE,row.phase);assertEquals(1,p.actions.size)
        assertNull(r.nextCommandTimeoutMs())
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.HOLD))
        assertFalse(r.snapshots().single().commandUnconfirmed)
    }
    @Test fun failedSupersedingHangupPreservesPendingHold(){
        val p=Fake(ManagedCallPhase.ACTIVE,true);val r=ManagedCallRegistry();val id=r.attach(p)
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.HOLD))
        p.fail=true
        assertEquals(ManagedDispatch.FAILED,r.dispatch(id,ManagedCallAction.HANG_UP))
        assertEquals(ManagedCallAction.HOLD,r.snapshots().single().pendingCommand)
        p.phase=ManagedCallPhase.HOLDING
        assertNull(r.snapshots().single().pendingCommand)
    }
    @Test fun rollbackClockAndUnknownStateCannotKeepCommandForever(){
        var now=100L
        val p=Fake(ManagedCallPhase.ACTIVE,true);val r=ManagedCallRegistry(elapsedMs={now});val id=r.attach(p)
        r.dispatch(id,ManagedCallAction.HOLD)
        p.unreadable=true;now=99
        val row=r.snapshots().single()
        assertEquals(ManagedCallPhase.UNKNOWN,row.phase);assertTrue(row.commandUnconfirmed)
        assertNull(row.pendingCommand);assertNull(row.number)
    }
    @Test fun teardownClearsAllPendingWithoutAdditionalCommands(){
        val p=Fake(ManagedCallPhase.RINGING);val r=ManagedCallRegistry();val id=r.attach(p)
        r.dispatch(id,ManagedCallAction.REJECT)
        r.clear()
        assertNull(r.nextCommandTimeoutMs())
        assertEquals(ManagedDispatch.STALE,r.dispatch(id,ManagedCallAction.REJECT))
        assertEquals(1,p.actions.size)
    }
    @Test fun terminalObservationDoesNotPretendAnswerSucceeded(){
        val p=Fake(ManagedCallPhase.RINGING);val r=ManagedCallRegistry();val id=r.attach(p)
        r.dispatch(id,ManagedCallAction.ANSWER)
        p.phase=ManagedCallPhase.DISCONNECTED
        assertEquals(ManagedCallPhase.DISCONNECTED,r.snapshots().single().phase)
        assertNull(r.nextCommandTimeoutMs())
        assertEquals(1,p.actions.size)
    }
    @Test fun unknownTerminalAndSystemErrorsFailClosed() {
        val r=ManagedCallRegistry();val p=Fake(ManagedCallPhase.UNKNOWN);val id=r.attach(p)
        for(action in ManagedCallAction.entries)
            assertNotEquals(ManagedDispatch.SENT,r.dispatch(id,action,if(action==ManagedCallAction.DTMF)'1' else null))
        p.phase=ManagedCallPhase.DISCONNECTED
        assertEquals(ManagedDispatch.UNAVAILABLE,r.dispatch(id,ManagedCallAction.HANG_UP))
        p.phase=ManagedCallPhase.ACTIVE;p.fail=true
        assertEquals(ManagedDispatch.FAILED,r.dispatch(id,ManagedCallAction.HANG_UP))
    }
}
