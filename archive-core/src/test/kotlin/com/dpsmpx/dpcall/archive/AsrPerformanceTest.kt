// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class AsrPerformanceTest{
    @Test fun decodedDurationAndFactor(){
        val p=AsrPerformance(160000,2500000000L)
        assertEquals(10.0,p.audioSeconds,0.0)
        assertEquals(2.5,p.processingSeconds,0.0)
        assertEquals(0.25,p.realTimeFactor!!,0.0)
    }
    @Test fun zeroMeasurementIsUnavailable(){
        assertNull(AsrPerformance(0,1000).realTimeFactor)
        assertNull(AsrPerformance(16000,0).realTimeFactor)
    }
    @Test fun invalidCountersRejected(){
        assertThrows(IllegalArgumentException::class.java){AsrPerformance(-1,0)}
        assertThrows(IllegalArgumentException::class.java){AsrPerformance(1,-1)}
    }
    @Test fun longRecordingDoesNotOverflow(){
        val p=AsrPerformance(Long.MAX_VALUE,Long.MAX_VALUE)
        assertTrue(p.realTimeFactor!!.isFinite())
    }
}
