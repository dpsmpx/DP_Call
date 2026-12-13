// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall

import com.dpsmpx.dpcall.call.RecentConcealment
import org.junit.Assert.*
import org.junit.Test

class RecentConcealmentTest {
    @Test fun emptyAndReset() {
        val window = RecentConcealment()
        assertNull(window.averageOrNull())
        window.add(9.0)
        window.clear()
        assertNull(window.averageOrNull())
        window.add(6.0)
        assertEquals(6.0, window.averageOrNull()!!, 0.0)
    }

    @Test fun defaultWindowEvictsOldest() {
        val window = RecentConcealment()
        for (sample in listOf(3.0, 6.0, 9.0)) window.add(sample)
        assertEquals(6.0, window.averageOrNull()!!, 0.0)
        window.add(12.0)
        assertEquals(9.0, window.averageOrNull()!!, 0.0)
    }

    @Test fun singleSampleCapacity() {
        val window = RecentConcealment(1)
        window.add(5.0)
        window.add(2.0)
        assertEquals(2.0, window.averageOrNull()!!, 0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidCapacity() { RecentConcealment(0) }

    @Test fun referenceDequeBitwiseEquivalence() {
        val samples = listOf(0.0, -0.0, 0.1, 0.2, 1e300, -1e300, 2.0, Double.NaN,
            Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 6.0, 12.0, 18.0)
        for (capacity in 1..8) {
            val window = RecentConcealment(capacity)
            val reference = java.util.ArrayDeque<Double>()
            repeat(30) { cycle ->
                if (cycle % 3 == 0) {
                    window.clear()
                    reference.clear()
                    assertNull(window.averageOrNull())
                }
                for (value in samples) {
                    window.add(value)
                    reference.addLast(value)
                    if (reference.size > capacity) reference.removeFirst()
                    assertEquals(reference.average().toBits(), window.averageOrNull()!!.toBits())
                }
            }
        }
    }
}
