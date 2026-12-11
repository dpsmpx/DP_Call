// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class AsrConditionGateTest{
    @Test fun ordinaryChecksSampleAtMostOncePerSecond(){
        var now=0L;var samples=0
        val gate=AsrConditionGate({now}){samples++;true}
        repeat(1000){assertTrue(gate.allowed())}
        now=999;assertTrue(gate.allowed());assertEquals(1,samples)
        now=1000;assertTrue(gate.allowed());assertEquals(2,samples)
    }
    @Test fun forcedCheckDetectsDenialAndCannotRecover(){
        var ok=true
        val gate=AsrConditionGate({0L}){ok}
        assertTrue(gate.allowed());ok=false
        assertTrue(gate.allowed())
        assertFalse(gate.allowed(force=true));ok=true
        assertFalse(gate.allowed(force=true))
    }
    @Test fun explicitRevokeDoesNotSampleAgain(){
        var samples=0
        val gate=AsrConditionGate({0L}){samples++;true}
        gate.revoke()
        assertFalse(gate.allowed(force=true));assertEquals(0,samples)
    }
    @Test fun failureAndClockRollbackFailClosed(){
        assertFalse(AsrConditionGate({0L}){throw IllegalStateException()}.allowed())
        var now=100L
        val gate=AsrConditionGate({now}){true}
        assertTrue(gate.allowed());now=99
        assertFalse(gate.allowed());now=200
        assertFalse(gate.allowed())
    }
    @Test fun revokeDuringSampleCannotAuthorize(){
        lateinit var gate:AsrConditionGate
        gate=AsrConditionGate({0L}){gate.revoke();true}
        assertFalse(gate.allowed())
    }
    @Test fun coarseProgressMonotonicAndBounded(){
        val values=(0..20000).map{AsrProgressBucket.of(it,20000)}
        assertEquals((0..10).map{it*10},values.distinct())
        assertEquals(values.sorted(),values)
        assertEquals(30,AsrProgressBucket.of(1,3))
    }
    @Test fun invalidProgressRejected(){
        assertThrows(IllegalArgumentException::class.java){AsrProgressBucket.of(0,0)}
        assertThrows(IllegalArgumentException::class.java){AsrProgressBucket.of(3,2)}
        assertThrows(IllegalArgumentException::class.java){AsrProgressBucket.of(-1,2)}
    }
}
