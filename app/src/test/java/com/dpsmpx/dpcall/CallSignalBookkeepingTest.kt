// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall

import com.dpsmpx.dpcall.call.CallSignalHistory
import com.dpsmpx.dpcall.call.RelayRetryBudget
import com.dpsmpx.dpcall.call.manualSignalKey
import org.junit.Assert.*
import org.junit.Test

class CallSignalBookkeepingTest {
    @Test fun finishedEvictsOldestAt201() {
        val history = CallSignalHistory()
        repeat(201) { history.finish("id-$it") }
        assertFalse(history.wasFinished("id-0"))
        assertTrue(history.wasFinished("id-1"))
        assertTrue(history.wasFinished("id-200"))
    }
    @Test fun duplicateFinishDoesNotRefreshOrder() {
        val history = CallSignalHistory()
        repeat(200) { history.finish("id-$it") }
        history.finish("id-0")
        history.finish("new")
        assertFalse(history.wasFinished("id-0"))
    }
    @Test fun rejectionClearThresholdUnchanged() {
        val history = CallSignalHistory()
        repeat(201) { history.reject("id-$it") }
        assertTrue(history.wasRejected("id-0"))
        assertTrue(history.wasRejected("id-200"))
        history.reject("new")
        assertFalse(history.wasRejected("id-0"))
        assertFalse(history.wasRejected("id-200"))
        assertTrue(history.wasRejected("new"))
    }
    @Test fun historiesRemainIndependent() {
        val history = CallSignalHistory()
        history.finish("finished")
        history.reject("rejected")
        history.markHandled(42)
        assertFalse(history.wasRejected("finished"))
        assertFalse(history.wasFinished("rejected"))
        assertTrue(history.wasHandled(42))
        assertFalse(history.wasHandled(43))
    }
    @Test fun hashMatchesLegacyForUtf16AndWhitespace() {
        val samples = listOf("", " ", "DPCALL1 abc\n\tdef", "Ёлка\u00a0🙂\u2003x", "\uD800a\uDC00", "Aa", "BB", "a".repeat(4096))
        for (sample in samples) assertEquals(sample.filterNot { it.isWhitespace() }.hashCode(), manualSignalKey(sample))
        val random = java.util.Random(19)
        repeat(200) {
            val text = CharArray(it * 3) { random.nextInt(65536).toChar() }.concatToString()
            assertEquals(text.filterNot { it.isWhitespace() }.hashCode(),manualSignalKey(text))
        }
    }
    @Test fun acceptedScheduleExact() {
        val budget=RelayRetryBudget(listOf(1500L,2500L,4000L),1000L)
        val actual=mutableListOf<Long>()
        while(budget.hasTime){val pause=budget.nextPause(true);actual.add(pause);budget.consume(pause)}
        assertEquals(listOf(1500L,2500L,4000L),actual)
    }
    @Test fun offlineDoesNotAdvanceAcceptedIndex() {
        val budget=RelayRetryBudget(listOf(1500L,2500L),1000L)
        val first=budget.nextPause(false);budget.consume(first)
        val second=budget.nextPause(true);budget.consume(second)
        val third=budget.nextPause(true);budget.consume(third)
        assertEquals(listOf(1000L,1500L,1500L),listOf(first,second,third))
        assertFalse(budget.hasTime)
    }
    @Test fun finalPauseClampedToRemaining() {
        val budget=RelayRetryBudget(listOf(1500L),1000L)
        val first=budget.nextPause(false);budget.consume(first)
        val second=budget.nextPause(false);budget.consume(second)
        assertEquals(500L,second)
        assertFalse(budget.hasTime)
    }
    @Test fun emptyScheduleHasNoTime() {
        assertFalse(RelayRetryBudget(emptyList(),1000L).hasTime)
    }
    @Test fun schedulesMatchLegacyMixedTransport() {
        val schedules=listOf(listOf(1500L,2500L,4000L)+List(7){5000L},listOf(1000L,1500L,2500L,3000L,3000L,3000L))
        for(delays in schedules) repeat(128){mask->
            val actual=RelayRetryBudget(delays,1000L)
            var remaining=delays.sum()
            var index=0
            var attempt=0
            while(remaining>0){
                val accepted=(mask and (1 shl (attempt++ % 7)))!=0
                val expected=(if(accepted)delays.getOrElse(index++){delays.last()}else 1000L).coerceAtMost(remaining)
                assertTrue(actual.hasTime)
                val pause=actual.nextPause(accepted)
                assertEquals(expected,pause)
                actual.consume(pause)
                remaining-=expected
            }
            assertFalse(actual.hasTime)
        }
    }
}
