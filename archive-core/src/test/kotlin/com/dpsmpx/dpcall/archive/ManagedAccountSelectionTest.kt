// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class ManagedAccountSelectionTest{
    @Test fun consumedOfferCannotBeSubmittedAgain(){
        val choices=ManagedAccountChoices<String>()
        val token=choices.update(listOf("a","b")).first().token
        assertEquals("a",choices.consume(token,listOf("a","b")))
        assertTrue(choices.pending)
        assertTrue(choices.update(listOf("a","b")).isEmpty())
        assertNull(choices.consume(token,listOf("a","b")))
    }
    @Test fun retryRotatesTokens(){
        val choices=ManagedAccountChoices<String>()
        val token=choices.update(listOf("a")).single().token
        choices.consume(token,listOf("a"))
        assertTrue(choices.retry(token))
        assertFalse(choices.pending)
        val fresh=choices.update(listOf("a")).single().token
        assertNotEquals(token,fresh)
        assertNull(choices.consume(token,listOf("a")))
        assertEquals("a",choices.consume(fresh,listOf("a")))
    }
    @Test fun changedOfferClearsPending(){
        val choices=ManagedAccountChoices<String>()
        val token=choices.update(listOf("a")).single().token
        choices.consume(token,listOf("a"))
        val next=choices.update(listOf("b")).single()
        assertFalse(choices.pending)
        assertNull(choices.consume(token,listOf("b")))
        assertEquals("b",choices.consume(next.token,listOf("b")))
        choices.clear();assertFalse(choices.pending)
    }
    @Test fun oldTimeoutCannotUnlockNewSelection(){
        val choices=ManagedAccountChoices<String>()
        val first=choices.update(listOf("a")).single().token
        choices.consume(first,listOf("a"))
        val second=choices.update(listOf("b")).single().token
        choices.consume(second,listOf("b"))
        assertFalse(choices.retry(first))
        assertEquals(second,choices.pendingToken)
        assertTrue(choices.retry(second))
    }
    @Test fun oldTimeoutCannotUnlockSameAccountAfterRetry(){
        val choices=ManagedAccountChoices<String>()
        val first=choices.update(listOf("a")).single().token
        choices.consume(first,listOf("a"))
        assertTrue(choices.retry(first))
        val second=choices.update(listOf("a")).single().token
        choices.consume(second,listOf("a"))
        assertFalse(choices.retry(first))
        assertEquals(second,choices.pendingToken)
    }
    @Test fun clearedSelectionCannotBeRetried(){
        val choices=ManagedAccountChoices<String>()
        val token=choices.update(listOf("a")).single().token
        choices.consume(token,listOf("a"));choices.clear()
        assertFalse(choices.retry(token))
        assertFalse(choices.pending)
    }
    @Test fun labelFailureAndFormatCharactersAreSafe(){
        val choices=ManagedAccountChoices<String>()
        assertEquals("SIM 1",choices.update(listOf("a")){" SIM \u202E1 "}.single().label)
        assertNull(choices.update(listOf("a")){error("unavailable")}.single().label)
    }
}
