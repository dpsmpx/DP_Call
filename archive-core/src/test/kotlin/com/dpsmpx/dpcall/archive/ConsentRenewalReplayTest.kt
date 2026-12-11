// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class ConsentRenewalReplayTest {
    private val id="aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private fun msg(a:ConsentAction,n:Long?=null)=ConsentMessage(a,id,n).encode()
    private class Clock(var now:Long=0)
    @Test fun codecAcceptsOnlyCanonicalPositiveRenewalOnHeartbeat(){
        for(action in listOf(ConsentAction.PING,ConsentAction.RENEW)){
            val message=ConsentMessage(action,id,Long.MAX_VALUE)
            assertEquals(message,ConsentMessage.decode(message.encode()))
        }
        for(n in listOf("0","-1","01","+1","9223372036854775808","1:2",""))
            assertNull(ConsentMessage.decode("consent:v1:ping:$id:$n"))
        assertNull(ConsentMessage.decode("consent:v1:allow:$id:1"))
    }
    @Test fun oldRenewalCannotExtendLaterOutstandingChallenge(){
        val clock=Clock();val sent=mutableListOf<String>()
        val c=RecordingConsent({clock.now},{sent.add(it)},{id})
        c.connect();c.request();c.receive(msg(ConsentAction.ALLOW))
        clock.now=2000;c.tick()
        assertEquals(msg(ConsentAction.PING,1),sent.last())
        c.receive(msg(ConsentAction.RENEW,1))
        clock.now=4000;c.tick()
        assertEquals(msg(ConsentAction.PING,2),sent.last())
        clock.now=7000;c.receive(msg(ConsentAction.RENEW,1))
        assertEquals(2000L,c.outgoingGrantAtMs())
        clock.now=10000;assertFalse(c.mayCapture())
    }
    @Test fun legacyRenewAndFutureSequenceAreIgnored(){
        val clock=Clock();val c=RecordingConsent({clock.now},{true},{id})
        c.connect();c.request();c.receive(msg(ConsentAction.ALLOW))
        clock.now=2000;c.tick()
        clock.now=6000;c.receive(msg(ConsentAction.RENEW));c.receive(msg(ConsentAction.RENEW,2))
        assertEquals(0L,c.outgoingGrantAtMs())
        clock.now=8000;assertFalse(c.mayCapture())
    }
    @Test fun delayedValidRenewalUsesSendTimeNotReceiptTime(){
        val clock=Clock();val c=RecordingConsent({clock.now},{true},{id})
        c.connect();c.request();c.receive(msg(ConsentAction.ALLOW))
        clock.now=2000;c.tick();clock.now=7000;c.receive(msg(ConsentAction.RENEW,1))
        assertEquals(2000L,c.outgoingGrantAtMs())
        clock.now=10000;assertFalse(c.mayCapture())
    }
    @Test fun replayedPingAndLegacyPingCannotExtendIncomingGrant(){
        val clock=Clock();val sent=mutableListOf<String>()
        val c=RecordingConsent({clock.now},{sent.add(it)})
        c.connect();c.receive(msg(ConsentAction.REQUEST));c.decide(id,true)
        clock.now=2000;c.receive(msg(ConsentAction.PING,1))
        assertEquals(msg(ConsentAction.RENEW,1),sent.last())
        val size=sent.size
        clock.now=7000;c.receive(msg(ConsentAction.PING,1));c.receive(msg(ConsentAction.PING))
        assertEquals(size,sent.size)
        clock.now=10000;assertEquals(ConsentPhase.NONE,c.incomingPhase())
    }
    @Test fun simultaneousDirectionsHaveIndependentSequences(){
        val clock=Clock();val sent=mutableListOf<String>()
        val c=RecordingConsent({clock.now},{sent.add(it)},{id})
        val peer="bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
        c.connect();c.request();c.receive(msg(ConsentAction.ALLOW))
        c.receive(ConsentMessage(ConsentAction.REQUEST,peer).encode());c.decide(peer,true)
        clock.now=2000;c.tick()
        c.receive(ConsentMessage(ConsentAction.PING,peer,1).encode())
        assertEquals(ConsentMessage(ConsentAction.RENEW,peer,1).encode(),sent.last())
        c.receive(msg(ConsentAction.RENEW,1))
        assertEquals(2000L,c.outgoingGrantAtMs())
        assertEquals(ConsentPhase.GRANTED,c.incomingPhase())
    }
}
