// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class PeerBlockRulesTest {
    private val a = "A".repeat(51) + "0"
    private val b = "B".repeat(51) + "G"
    @Test fun exactCodeMatches() { assertTrue(PeerBlockRules.contains(setOf(a),a)) }
    @Test fun caseInsensitiveAscii() { assertTrue(PeerBlockRules.contains(setOf(a),a.lowercase())) }
    @Test fun outerWhitespaceAllowed() { assertTrue(PeerBlockRules.contains(setOf(a),"  "+a+"\n")) }
    @Test fun prefixAndDifferentKeyDoNotMatch() {
        assertFalse(PeerBlockRules.contains(setOf(a),a.take(51)))
        assertFalse(PeerBlockRules.contains(setOf(a),b))
    }
    @Test fun rejectsPhoneNumbersAndNames() {
        for(value in listOf("+79991234567","Alice","")) assertNull(PeerBlockRules.canonical(value))
    }
    @Test fun rejectsInternalWhitespaceAndUnicode() {
        assertNull(PeerBlockRules.canonical(a.take(20)+" "+a.drop(20)))
        assertNull(PeerBlockRules.canonical("А"+a.drop(1)))
    }
    @Test fun rejectsAmbiguousBase32Symbols() {
        for(ch in "OILU")assertNull(PeerBlockRules.canonical(ch+a.drop(1)))
    }
    @Test fun rejectsNoncanonicalPaddingBits() { assertNull(PeerBlockRules.canonical(a.dropLast(1)+"1")) }
    @Test fun addAndRemoveIndependentKeys() {
        val blocked=PeerBlockRules.update(setOf(a),b,true)!!
        assertEquals(setOf(a,b),blocked)
        assertEquals(setOf(b),PeerBlockRules.update(blocked,a,false))
    }
    @Test fun idempotentRules() {
        assertEquals(setOf(a),PeerBlockRules.update(setOf(a),a,true))
        assertEquals(setOf(a),PeerBlockRules.update(setOf(a),b,false))
    }
    @Test fun capDoesNotEvictExistingRule() {
        val full=(0 until PeerBlockRules.MAX_RULES).map { it.toString() }.toSet()
        assertNull(PeerBlockRules.update(full,a,true))
        assertEquals(PeerBlockRules.MAX_RULES,full.size)
    }
    @Test fun invalidChangesDoNotAlterExistingRules() { assertNull(PeerBlockRules.update(setOf(a),"bad",true)) }
    @Test fun decodeFiltersMalformedAndDeduplicates() {
        assertEquals(setOf(a,b),PeerBlockRules.decode(setOf(a,a.lowercase(),b,"bad")))
    }
    @Test fun oversizedInputRejected() { assertNull(PeerBlockRules.canonical(" ".repeat(201)+a)) }
}
