// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class ManagedCallTimingTest{
    @Test fun noConnectionInventedForUnansweredCall(){
        val t=ManagedCallTiming().observe(ManagedCallPhase.RINGING,1000)
            .observe(ManagedCallPhase.DISCONNECTED,5000)
        assertNull(t.elapsedSeconds(6000))
    }
    @Test fun holdAndRepeatedCallbacksPreserveStart(){
        val t=ManagedCallTiming().observe(ManagedCallPhase.ACTIVE,1000)
            .observe(ManagedCallPhase.HOLDING,2000).observe(ManagedCallPhase.ACTIVE,5000)
        assertEquals(1_000L,t.startedAtMs)
        assertEquals(6L,t.elapsedSeconds(7000))
    }
    @Test fun firstObservedHeldCallStartsAtObservation(){
        val t=ManagedCallTiming().observe(ManagedCallPhase.HOLDING,10000)
        assertEquals(0L,t.elapsedSeconds(10000))
    }
    @Test fun disconnectFreezesAndRepeatedCallbacksDoNotExtend(){
        val t=ManagedCallTiming().observe(ManagedCallPhase.ACTIVE,1000)
            .observe(ManagedCallPhase.DISCONNECTING,9000).observe(ManagedCallPhase.DISCONNECTED,15000)
        assertEquals(8L,t.elapsedSeconds(20000))
    }
    @Test fun backwardClockClampsAndNegativeObservationIgnored(){
        val t=ManagedCallTiming().observe(ManagedCallPhase.ACTIVE,5000)
        assertEquals(0L,t.elapsedSeconds(1000))
        assertEquals(0L,t.observe(ManagedCallPhase.DISCONNECTED,1000).elapsedSeconds(10000))
        assertNull(ManagedCallTiming().observe(ManagedCallPhase.ACTIVE,-1).startedAtMs)
    }
    @Test fun formatsMinutesAndHours(){
        assertEquals("00:00",ManagedCallTiming.format(0))
        assertEquals("01:05",ManagedCallTiming.format(65))
        assertEquals("1:01:01",ManagedCallTiming.format(3661))
    }
}
