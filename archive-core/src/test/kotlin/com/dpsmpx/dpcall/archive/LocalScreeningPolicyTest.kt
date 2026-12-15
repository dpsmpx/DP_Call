// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy.Action
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy.Rules

class LocalScreeningPolicyTest {
    private val number = "+15550102030"
    private val blocked = Rules(true, mapOf(number to Action.BLOCK))
    private fun block(rules: Rules? = blocked, role: Boolean = true, incoming: Boolean = true,
                      presented: Boolean = true, raw: String? = number, emergency: Boolean? = false) =
        LocalScreeningPolicy.shouldBlock(rules, role, incoming, presented, raw, emergency)

    @Test fun explicitExactBlock() { assertTrue(block()) }
    @Test fun defaultOff() { assertFalse(block(rules = blocked.copy(enabled = false))); assertFalse(block(rules = Rules())) }
    @Test fun requiresLiveRole() { assertFalse(block(role = false)) }
    @Test fun outgoingNeverBlocked() { assertFalse(block(incoming = false)) }
    @Test fun hiddenAndNullNeverBlocked() { assertFalse(block(presented = false)); assertFalse(block(raw = null)) }
    @Test fun emergencyAndUnknownNeverBlocked() { assertFalse(block(emergency = true)); assertFalse(block(emergency = null)) }
    @Test fun noCountryOrSuffixGuess() { assertFalse(block(raw = "15550102030")); assertFalse(block(raw = "50102030")) }
    @Test fun formattingOnlyNormalized() { assertTrue(block(raw = "+1 (555) 010-2030")) }
    @Test fun serviceAndShortCodesRejected() {
        for (raw in listOf("112", "911", "*100#", "tel:1234567", "1234567;8", "")) {
            assertNull(LocalScreeningPolicy.number(raw)); assertFalse(block(raw = raw))
        }
    }
    @Test fun explicitAllowReplacesBlock() {
        val next = LocalScreeningPolicy.edit(blocked, number, Action.ALLOW)
        assertFalse(block(rules = next)); assertEquals(Action.ALLOW, next.entries[number])
    }
    @Test fun removalUnblocks() { assertFalse(block(rules = LocalScreeningPolicy.edit(blocked, number, null))) }
    @Test fun unknownNumberAllowed() { assertFalse(block(raw = "+15550102031")) }
    @Test fun strictRoundTrip() {
        val next = LocalScreeningPolicy.edit(blocked, "+15550102031", Action.ALLOW)
        assertEquals(next, LocalScreeningPolicy.decode(true, LocalScreeningPolicy.encode(next)))
    }
    @Test fun corruptSnapshotNeverPartiallyBlocks() {
        for (rows in listOf(setOf("B:$number", "X:1234567"), setOf("B:$number", "A:$number"),
            setOf("B:112"), setOf("B:+1 5550102030"), setOf("B:"))) {
            assertNull(LocalScreeningPolicy.decode(true, rows))
            assertFalse(block(rules = LocalScreeningPolicy.decode(true, rows)))
        }
    }
    @Test fun capacityIsBoundedWithoutDroppingRules() {
        val rows = (0 until LocalScreeningPolicy.MAX_RULES).associate { "+1555" + it.toString().padStart(7,'0') to Action.BLOCK }
        val full = Rules(true, rows)
        assertEquals(full, LocalScreeningPolicy.decode(true, LocalScreeningPolicy.encode(full)))
        assertNull(LocalScreeningPolicy.decode(true, LocalScreeningPolicy.encode(full) + "B:$number"))
        assertTrue(runCatching { LocalScreeningPolicy.edit(full, number, Action.BLOCK) }.isFailure)
        assertEquals(LocalScreeningPolicy.MAX_RULES, full.entries.size)
    }
}
