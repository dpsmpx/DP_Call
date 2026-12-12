// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class ManagedAudioRouteTest{
    private val ear=ManagedAudioEndpoint("ear",ManagedAudioKind.EARPIECE)
    private val bt=ManagedAudioEndpoint("bt",ManagedAudioKind.BLUETOOTH)
    private val speaker=ManagedAudioEndpoint("speaker",ManagedAudioKind.SPEAKER)
    private val initial=ManagedAudioSnapshot("ear",listOf(ear,bt,speaker))
    @Test fun onePendingRequestAndNoOptimisticSelection(){
        val pending=initial.beginRoute("bt")!!
        assertEquals("ear",pending.currentId)
        assertEquals("bt",pending.pendingRouteId)
        assertNull(pending.beginRoute("speaker"))
    }
    @Test fun matchingObservationCompletes(){
        val result=initial.beginRoute("bt")!!.observedRoute("bt")
        assertEquals("bt",result.currentId);assertNull(result.pendingRouteId)
        assertFalse(result.routeFailed);assertTrue(result.permitsRoute("speaker"))
    }
    @Test fun unrelatedObservationDoesNotAcknowledge(){
        val result=initial.beginRoute("bt")!!.observedRoute("speaker")
        assertEquals("speaker",result.currentId);assertEquals("bt",result.pendingRouteId)
    }
    @Test fun removedEndpointFailsPending(){
        val result=initial.beginRoute("bt")!!.observedAvailable(listOf(ear,speaker))
        assertTrue(result.routeFailed);assertNull(result.pendingRouteId)
        assertFalse(result.permitsRoute("bt"));assertTrue(result.permitsRoute("speaker"))
    }
    @Test fun ambiguousAndBlankEndpointsAreNotSelectable(){
        val result=initial.beginRoute("bt")!!.observedAvailable(listOf(ear,bt,bt,ManagedAudioEndpoint("",ManagedAudioKind.UNKNOWN)))
        assertEquals(listOf(ear),result.available)
        assertTrue(result.routeFailed);assertNull(result.pendingRouteId)
    }
    @Test fun timeoutDoesNotChangeActualRouteAndAllowsRetry(){
        val result=initial.beginRoute("bt")!!.failPending()
        assertEquals("ear",result.currentId);assertTrue(result.routeFailed)
        val retry=result.beginRoute("bt")!!
        assertFalse(retry.routeFailed);assertEquals("bt",retry.pendingRouteId)
    }
    @Test fun muteWaitsForObservedStateAndBlocksConcurrentRoute(){
        val pending=initial.copy(muted=false).beginMute(true)!!
        assertEquals(false,pending.muted);assertEquals(true,pending.pendingMute)
        assertNull(pending.beginMute(true));assertNull(pending.beginRoute("bt"))
        val unrelated=pending.observedMute(false)
        assertEquals(true,unrelated.pendingMute)
        val confirmed=unrelated.observedMute(true)
        assertEquals(true,confirmed.muted);assertNull(confirmed.pendingMute)
        assertTrue(confirmed.permitsMute(false));assertFalse(confirmed.muteFailed)
    }
    @Test fun muteTimeoutKeepsObservedStateAndPermitsRetry(){
        val failed=initial.copy(muted=true).beginMute(false)!!.failMute()
        assertEquals(true,failed.muted);assertNull(failed.pendingMute);assertTrue(failed.muteFailed)
        assertFalse(failed.beginMute(false)!!.muteFailed)
        assertNull(initial.beginMute(true))
    }
    @Test fun pendingRouteBlocksMuteAndLateObservationIsNotAnAcknowledgement(){
        val pending=initial.copy(muted=false).beginRoute("bt")!!
        assertNull(pending.beginMute(true))
        val failed=pending.failPending()
        val late=failed.observedRoute("bt")
        assertEquals("bt",late.currentId);assertTrue(late.routeFailed)
        assertNull(late.pendingRouteId)
    }
    @Test fun falseMuteRequestIsPendingToo(){
        val s=initial.copy(muted=true).beginMute(false)!!
        assertEquals(false,s.pendingMute)
        assertNull(s.beginRoute("bt"));assertNull(s.beginMute(false))
        assertNull(s.observedMute(false).pendingMute)
    }
    @Test fun noPendingFailureDoesNotInventError(){
        assertEquals(initial,initial.failPending())
        assertNull(initial.beginRoute("ear"));assertNull(initial.beginRoute("missing"))
    }
}
