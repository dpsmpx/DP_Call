// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import org.junit.Assert.*
import org.junit.Test

class IncomingCallConsentTest {
    private val id="aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val other="bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    private fun msg(action:ConsentAction,id:String=this.id)=ConsentMessage(action,id).encode()
    @Test fun requiresAuthenticatedConnectedCallAndOpenChannel(){
        val g=IncomingCallConsent({0L},{true})
        g.ready(false,true);g.receive(msg(ConsentAction.REQUEST));assertNull(g.snapshot().requestId)
        g.ready(true,false);g.receive(msg(ConsentAction.REQUEST));assertNull(g.snapshot().requestId)
        g.ready(true,true);g.receive(msg(ConsentAction.REQUEST));assertEquals(id,g.snapshot().requestId)
    }
    @Test fun approvalIsExplicitAndBoundToDisplayedId(){
        val sent=mutableListOf<String>();val g=IncomingCallConsent({0L},{sent.add(it)})
        g.ready(true,true);g.receive(msg(ConsentAction.REQUEST))
        assertTrue(sent.isEmpty());assertFalse(g.decide(other,true))
        assertTrue(g.decide(id,true));assertEquals(listOf(msg(ConsentAction.ALLOW)),sent)
        assertTrue(g.snapshot().granted);assertNull(g.snapshot().requestId)
    }
    @Test fun interruptionRevokesAndBlocksDelayedMessages(){
        val sent=mutableListOf<String>();val g=IncomingCallConsent({0L},{sent.add(it)})
        g.ready(true,true);g.receive(msg(ConsentAction.REQUEST));g.decide(id,true)
        g.interrupt();assertEquals(msg(ConsentAction.REVOKE),sent.last())
        g.ready(true,true);g.receive(msg(ConsentAction.REQUEST,other))
        assertEquals(IncomingConsentState(),g.snapshot());assertFalse(g.decide(other,true))
        g.newCall();g.ready(true,true);g.receive(msg(ConsentAction.REQUEST,other))
        assertEquals(other,g.snapshot().requestId)
    }
    @Test fun lostChannelClearsPendingAndGrant(){
        val g=IncomingCallConsent({0L},{true})
        g.ready(true,true);g.receive(msg(ConsentAction.REQUEST))
        g.ready(true,false);assertFalse(g.decide(id,true))
        g.ready(true,true);g.receive(msg(ConsentAction.REQUEST,other));assertNull(g.snapshot().requestId)
    }
    @Test fun expirationAndRemoteStopUpdateState(){
        var now=0L;val g=IncomingCallConsent({now},{true})
        g.ready(true,true);g.receive(msg(ConsentAction.REQUEST));g.decide(id,true)
        now=8000L;assertFalse(g.snapshot().granted)
        g.receive(msg(ConsentAction.REQUEST,other));g.decide(other,true)
        g.receive(msg(ConsentAction.STOP,other));assertFalse(g.snapshot().granted)
    }
    @Test fun deniedOrFailedDeliveryCannotGrant(){
        val g=IncomingCallConsent({0L},{false})
        g.ready(true,true);g.receive(msg(ConsentAction.REQUEST));assertFalse(g.decide(id,true))
        assertFalse(g.snapshot().granted)
        assertFalse(g.receive("rec:v1:active"))
        assertTrue(g.receive("consent:v1:garbage"))
    }
    @Test fun userMayRevokeAndDuplicateCannotReopen(){
        val sent=mutableListOf<String>();val g=IncomingCallConsent({0L},{sent.add(it)})
        g.ready(true,true);g.receive(msg(ConsentAction.REQUEST));g.decide(id,true)
        assertTrue(g.revoke());assertFalse(g.snapshot().granted)
        g.receive(msg(ConsentAction.REQUEST));assertNull(g.snapshot().requestId)
    }
}
