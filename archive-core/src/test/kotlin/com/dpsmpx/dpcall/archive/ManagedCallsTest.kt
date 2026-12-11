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
        override fun read(id:UUID)=ManagedCallSnapshot(id,phase,canHold=hold)
        override fun perform(action:ManagedCallAction,digit:Char?){if(fail)error("system rejected");actions.add(action to digit)}
        override fun stopTone(){stops++}
    }
    @Test fun incomingRequiresRinging() {
        val p=Fake(ManagedCallPhase.RINGING);val r=ManagedCallRegistry();val id=r.attach(p)
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.ANSWER))
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.REJECT))
        p.phase=ManagedCallPhase.ACTIVE
        assertEquals(ManagedDispatch.UNAVAILABLE,r.dispatch(id,ManagedCallAction.ANSWER))
        assertEquals(ManagedDispatch.SENT,r.dispatch(id,ManagedCallAction.HANG_UP))
        assertEquals(3,p.actions.size)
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
