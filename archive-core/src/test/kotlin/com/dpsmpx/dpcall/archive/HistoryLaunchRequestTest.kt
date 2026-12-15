// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class HistoryLaunchRequestTest{
    private val code="A".repeat(52)
    private val request=HistoryLaunchRequest.all(HistorySource.SYSTEM)
    @Test fun allSourcesArePresentationOnly(){
        for(source in HistorySource.entries){
            val value=HistoryLaunchRequest.all(source)
            assertEquals(source,value.source);assertNull(value.scope)
        }
    }
    @Test fun contactUsesExactScope(){
        val value=HistoryLaunchRequest.contact(code,listOf("9001"))!!
        assertEquals(HistorySource.ALL,value.source)
        val system=UnifiedHistoryRow.System(SystemCallEntry(1,100,1,SystemCallKind.INCOMING,"9001"),null,0)
        assertTrue(value.scope!!.matches(system))
        assertFalse(value.scope!!.matches(system.copy(entry=system.entry.copy(number="9002"))))
    }
    @Test fun invalidContactNeverExpandsToAll(){
        assertNull(HistoryLaunchRequest.contact(null,emptyList()))
        assertNull(HistoryLaunchRequest.contact("bad",listOf("9001")))
        assertNull(HistoryLaunchRequest.contact(null,listOf("*100#")))
    }
    @Test fun requiresEveryGate(){
        for(mask in 0..31){
            val allowed=request.canOpen(mask and 1!=0,mask and 2!=0,mask and 4!=0,mask and 8!=0,mask and 16!=0)
            assertEquals(mask==23,allowed)
        }
    }
    @Test fun lockedRequestCannotOpen(){assertFalse(request.canOpen(false,false,true,false,true))}
    @Test fun validTokenPreservesSourceAndConsumedOnce(){
        val h=HistoryTokenHandoff<HistoryLaunchRequest>{100}
        val token=h.issue(request)
        assertSame(request,h.take(token));assertNull(h.take(token))
    }
    @Test fun wrongTokenDoesNotExpandOrConsume(){
        val h=HistoryTokenHandoff<HistoryLaunchRequest>{100}
        val token=h.issue(request)
        assertNull(h.take(null));assertNull(h.take("wrong"))
        assertSame(request,h.take(token))
    }
    @Test fun expiresAfterThirtySeconds(){
        var now=100L
        val h=HistoryTokenHandoff<HistoryLaunchRequest>{now}
        val token=h.issue(request);now+=30_001
        assertNull(h.take(token))
    }
    @Test fun clockRollbackRejected(){
        var now=100L
        val h=HistoryTokenHandoff<HistoryLaunchRequest>{now}
        val token=h.issue(request);now--
        assertNull(h.take(token))
    }
    @Test fun newerRequestInvalidatesPreviousScope(){
        val h=HistoryTokenHandoff<HistoryLaunchRequest>{100}
        val first=h.issue(HistoryLaunchRequest.contact(code,emptyList())!!)
        val next=h.issue(request)
        assertNull(h.take(first));assertSame(request,h.take(next))
    }
    @Test fun revokeOnlyMatchingToken(){
        val h=HistoryTokenHandoff<HistoryLaunchRequest>{100}
        val token=h.issue(request)
        h.revoke("wrong");assertSame(request,h.take(token))
        val next=h.issue(request);h.revoke(next);assertNull(h.take(next))
    }
    @Test fun recreatedMailboxCannotRecoverToken(){
        val h=HistoryTokenHandoff<HistoryLaunchRequest>{100}
        val token=h.issue(request)
        assertNull(HistoryTokenHandoff<HistoryLaunchRequest>{100}.take(token))
    }
}
