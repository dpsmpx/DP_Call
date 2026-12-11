// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import org.junit.Assert.*
import org.junit.Test

class OutgoingCallConsentTest {
    private class PairState {
        var now=100L
        val toA=ArrayDeque<String>()
        val toB=ArrayDeque<String>()
        val a=IncomingCallConsent({now},{toB.addLast(it);true})
        val b=IncomingCallConsent({now},{toA.addLast(it);true})
        fun ready(){a.ready(true,true);b.ready(true,true)}
        fun flush(){while(toA.isNotEmpty()||toB.isNotEmpty()){
            while(toA.isNotEmpty())a.receive(toA.removeFirst())
            while(toB.isNotEmpty())b.receive(toB.removeFirst())
        }}
        fun approve(){assertTrue(a.requestOutgoing());flush();assertTrue(b.decide(b.snapshot().requestId!!,true));flush()}
    }
    @Test fun noRequestUntilConnectedAndExplicitPeerApproval(){
        val p=PairState();assertFalse(p.a.requestOutgoing());p.ready()
        assertTrue(p.a.requestOutgoing());p.flush()
        assertEquals(ConsentPhase.PENDING,p.a.outgoingPhase());assertNull(p.a.outgoingGrantAtMs())
        p.b.decide(p.b.snapshot().requestId!!,true);p.flush()
        assertEquals(100L,p.a.outgoingGrantAtMs())
    }
    @Test fun renewTimestampComesFromPeerNotLocalTick(){
        val p=PairState();p.ready();p.approve()
        p.now=2100;p.a.tick();assertEquals(100L,p.a.outgoingGrantAtMs())
        p.flush();assertEquals(2100L,p.a.outgoingGrantAtMs())
        p.now=10100;assertNull(p.a.outgoingGrantAtMs())
    }
    @Test fun interruptionSendsStopAndBlocksOldChannel(){
        val p=PairState();p.ready();p.approve();p.a.interrupt();p.flush()
        assertFalse(p.b.snapshot().granted);assertNull(p.a.outgoingGrantAtMs())
        p.a.ready(true,true);assertFalse(p.a.requestOutgoing())
    }
}
