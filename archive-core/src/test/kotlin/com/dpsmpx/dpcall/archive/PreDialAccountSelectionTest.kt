// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class PreDialAccountSelectionTest {
    private val session = PreDialAccountSelection<String>()
    private val live = listOf("a","b")
    private fun offer(raw:String="+123", allowed:Boolean=true, accounts:List<String> = live) = session.offer(raw,allowed,accounts)
    @Test fun explicitChoiceResolvesExactAccount() {
        val rows=offer()
        assertEquals("b",session.consume("+123",rows[1].token,true,live))
    }
    @Test fun tokenIsOneUse() {
        val token=offer()[0].token
        assertEquals("a",session.consume("+123",token,true,live))
        assertNull(session.consume("+123",token,true,live))
    }
    @Test fun changedNumberRejected() {
        val token=offer()[0].token
        assertNull(session.consume("+124",token,true,live))
    }
    @Test fun formattedInputChangeRejected() {
        val token=offer()[0].token
        assertNull(session.consume("+1 23",token,true,live))
    }
    @Test fun removedSimRejected() {
        val token=offer()[0].token
        assertNull(session.consume("+123",token,true,listOf("b")))
    }
    @Test fun changedAccountOrderingRejected() {
        val token=offer()[0].token
        assertNull(session.consume("+123",token,true,live.reversed()))
    }
    @Test fun newlyAddedAccountRejected() {
        val token=offer()[0].token
        assertNull(session.consume("+123",token,true,live+"c"))
    }
    @Test fun roleOrEmergencyClassificationChangeRejected() {
        val token=offer()[0].token
        assertNull(session.consume("+123",token,false,live))
    }
    @Test fun serviceCodeAndInvalidInputNeverOfferAccounts() {
        for(raw in listOf("*100#","tel:123","","1".repeat(81))) assertTrue(offer(raw).isEmpty())
    }
    @Test fun unavailableOrEmergencyNeverOffersAccounts() {
        assertTrue(offer("112",false).isEmpty())
        assertTrue(offer(allowed=false).isEmpty())
    }
    @Test fun refreshInvalidatesOldToken() {
        val token=offer()[0].token
        offer()
        assertNull(session.consume("+123",token,true,live))
    }
    @Test fun pauseOrDismissClearsToken() {
        val token=offer()[0].token
        session.clear()
        assertNull(session.consume("+123",token,true,live))
    }
    @Test fun duplicateAndOversizedOffersRemainBounded() {
        assertEquals(2,offer(accounts=listOf("a","a","b")).size)
        assertTrue(offer(accounts=List(33){it.toString()}).isEmpty())
    }
    @Test fun unknownTokenDoesNotSelectDefault() {
        offer()
        assertNull(session.consume("+123",UUID.randomUUID(),true,live))
    }
}
