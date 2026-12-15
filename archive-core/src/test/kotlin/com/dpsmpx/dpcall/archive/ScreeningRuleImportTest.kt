// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy.Action
import com.dpsmpx.dpcall.archive.LocalScreeningPolicy.Rules

class ScreeningRuleImportTest {
    private val n = "+15550102030"
    private val m = "+15550102031"
    private fun preview(text: String, rules: Rules = Rules()) = ScreeningRuleImport.preview(text.toByteArray(), rules)
    private fun invalid(text: String, rules: Rules = Rules()) =
        assertTrue(runCatching { preview(text, rules) }.isFailure)
    @Test fun importIsExplicitAndDoesNotEnable() {
        val p = preview("B:$n\nA:$m")
        assertEquals(2,p.added)
        assertFalse(p.proposed.enabled)
        assertEquals(mapOf(n to Action.BLOCK,m to Action.ALLOW),ScreeningRuleImport.apply(Rules(),p).entries)
    }
    @Test fun existingAllowWins() {
        val p = preview("B:$n",Rules(true,mapOf(n to Action.ALLOW)))
        assertEquals(Action.ALLOW,p.proposed.entries[n]); assertEquals(1,p.retained)
    }
    @Test fun existingBlockAlsoRetained() {
        val p = preview("A:$n",Rules(false,mapOf(n to Action.BLOCK)))
        assertEquals(Action.BLOCK,p.proposed.entries[n])
    }
    @Test fun duplicatesNormalizedAndCounted() {
        val p = preview("B:$n\nB:+1 (555) 010-2030")
        assertEquals(1,p.added); assertEquals(1,p.duplicates)
    }
    @Test fun conflictRejectedAtomically() { invalid("A:$n\nB:$n") }
    @Test fun rejectsShortServiceAndUnsupportedRows() {
        for (line in listOf("B:112","A:*100#","X:$n",n,"B:tel:$n","B:$n;1")) invalid(line)
    }
    @Test fun ignoresCommentsBlankLinesBomAndCrLf() {
        assertEquals(1,preview("\uFEFF# comment\r\n\r\nB:$n\r\n").added)
    }
    @Test fun emptyFileRejected() { invalid("# no rules\n") }
    @Test fun malformedUtf8Rejected() {
        assertTrue(runCatching { ScreeningRuleImport.preview(byteArrayOf(0xc3.toByte(),0x28),Rules()) }.isFailure)
    }
    @Test fun oversizedFileRejected() {
        assertTrue(runCatching { ScreeningRuleImport.preview(ByteArray(ScreeningRuleImport.MAX_BYTES+1),Rules()) }.isFailure)
    }
    @Test fun stalePreviewRejected() {
        val p=preview("B:$n")
        assertTrue(runCatching{ScreeningRuleImport.apply(Rules(true),p)}.isFailure)
        assertTrue(runCatching{ScreeningRuleImport.apply(Rules(entries=mapOf(m to Action.ALLOW)),p)}.isFailure)
    }
    @Test fun capacityRejectedWithoutEviction() {
        val full=Rules(entries=(0 until LocalScreeningPolicy.MAX_RULES).associate {
            "+1777"+it.toString().padStart(7,'0') to Action.ALLOW })
        invalid("B:$n",full)
        assertEquals(LocalScreeningPolicy.MAX_RULES,full.entries.size)
    }
    @Test fun activeStatePreserved() {
        val p=preview("B:$n",Rules(true))
        assertTrue(ScreeningRuleImport.apply(Rules(true),p).enabled)
    }
}
