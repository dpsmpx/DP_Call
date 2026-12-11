// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class RecordingConsentTest {
    private val aId="aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val bId="bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    private class PairState {
        var now=0L
        val toA=ArrayDeque<String>()
        val toB=ArrayDeque<String>()
        val a=RecordingConsent({now},{toB.addLast(it);true})
        val b=RecordingConsent({now},{toA.addLast(it);true})
        init {a.connect();b.connect()}
        fun flush() {
            while(toA.isNotEmpty() || toB.isNotEmpty()){
                while(toA.isNotEmpty())a.receive(toA.removeFirst())
                while(toB.isNotEmpty())b.receive(toB.removeFirst())
            }
        }
        fun approve() {assertTrue(a.request());flush();assertTrue(b.decide(b.incomingRequestId()!!,true));flush()}
    }
    @Test fun strictCodec() {
        for(action in ConsentAction.values()){
            val message=ConsentMessage(action,aId)
            assertEquals(message,ConsentMessage.decode(message.encode()))
        }
        for(raw in listOf("rec:v1:active","consent:v2:allow:$aId","consent:v1:ALLOW:$aId",
            "consent:v1:allow:$aId:extra","consent:v1:allow:bad","x".repeat(1025)))
            assertNull(ConsentMessage.decode(raw))
    }
    @Test fun requiresExplicitMatchingApproval() {
        val p=PairState()
        assertTrue(p.a.request());p.flush()
        assertFalse(p.a.mayCapture())
        assertFalse(p.b.decide(bId,true))
        assertTrue(p.b.decide(p.b.incomingRequestId()!!,true))
        assertFalse(p.a.mayCapture());p.flush()
        assertTrue(p.a.mayCapture());assertFalse(p.b.mayCapture())
    }
    @Test fun denialAndOldClientNeverGrant() {
        val p=PairState()
        p.a.request();p.flush()
        p.b.decide(p.b.incomingRequestId()!!,false);p.flush()
        assertFalse(p.a.mayCapture())
        p.a.request();p.toB.clear();p.now=30_000
        assertEquals(ConsentPhase.NONE,p.a.outgoingPhase())
        assertFalse(p.a.mayCapture())
    }
    @Test fun revokeAndStopAreIndependent() {
        val p=PairState();p.approve()
        p.b.request();p.flush();p.a.decide(p.a.incomingRequestId()!!,true);p.flush()
        assertTrue(p.a.mayCapture());assertTrue(p.b.mayCapture())
        p.b.revoke();p.flush()
        assertFalse(p.a.mayCapture());assertTrue(p.b.mayCapture())
        p.b.stop();p.flush()
        assertFalse(p.b.mayCapture());assertEquals(ConsentPhase.NONE,p.a.incomingPhase())
    }
    @Test fun renewalAndLostChannelFailClosed() {
        val p=PairState();p.approve()
        for(i in 1..10){p.now=i*2_000L;p.a.tick();p.flush();assertTrue(p.a.mayCapture())}
        p.now+=8_000
        assertFalse(p.a.mayCapture())
        assertEquals(ConsentPhase.NONE,p.b.incomingPhase())
        p.a.connect();assertFalse(p.a.mayCapture())
    }
    @Test fun unsolicitedRenewAndStaleAllowIgnored() {
        var now=0L
        val c=RecordingConsent({now},{true},{aId})
        c.connect();c.request();c.receive(ConsentMessage(ConsentAction.ALLOW,bId).encode())
        assertFalse(c.mayCapture())
        c.receive(ConsentMessage(ConsentAction.ALLOW,aId).encode())
        now=7_000;c.receive(ConsentMessage(ConsentAction.RENEW,aId).encode())
        now=8_000;assertFalse(c.mayCapture())
        c.receive(ConsentMessage(ConsentAction.ALLOW,aId).encode());assertFalse(c.mayCapture())
    }
    @Test fun replayedRequestCannotReopenPrompt() {
        val p=PairState();p.a.request()
        val request=p.toB.first();p.flush()
        p.b.decide(p.b.incomingRequestId()!!,false);p.flush()
        p.b.receive(request);assertNull(p.b.incomingRequestId())
    }
    @Test fun failedSendAndClockRollbackRevoke() {
        var now=100L
        var sendOk=true
        val c=RecordingConsent({now},{sendOk},{aId})
        c.connect();c.request();c.receive(ConsentMessage(ConsentAction.ALLOW,aId).encode())
        sendOk=false;c.tick();assertFalse(c.mayCapture())
        sendOk=true;c.connect();c.request();c.receive(ConsentMessage(ConsentAction.ALLOW,aId).encode())
        now=99L;assertFalse(c.mayCapture())
    }
    @Test fun reconnectRequiresFreshRequest() {
        val p=PairState();p.approve()
        p.a.disconnect();p.b.disconnect();p.a.connect();p.b.connect()
        assertFalse(p.a.mayCapture());assertFalse(p.b.mayCapture())
        p.approve();assertTrue(p.a.mayCapture())
    }
}
