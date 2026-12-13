// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class RouteFallbackPolicyTest {
    private val id = PhonePeerLink("A".repeat(52), 7L)
    private fun row(n: String, peer: PhonePeerLink? = id) =
        PhoneContactCandidate("test", n, PhoneContactSource.MANUAL, peerLink = peer)
    private fun choices(mode: ContactRoutePolicy.Mode = ContactRoutePolicy.Mode.PREFER_P2P,
                        rows: List<PhoneContactCandidate> = listOf(row("+123")),
                        enabled: Boolean = true, same: Boolean = true, free: Boolean = true,
                        foreground: Boolean = true, room: Boolean = false) =
        RouteFallbackPolicy.simChoices(id, mode, rows, enabled, same, free, foreground, room)

    @Test fun onlyTypedPreConnectionFailureRetainsIdentity() {
        assertEquals(7L, RouteFallbackPolicy.failedPeer(true,true,0L,true,7L))
        assertNull(RouteFallbackPolicy.failedPeer(true,true,0L,false,7L))
        assertNull(RouteFallbackPolicy.failedPeer(false,true,0L,true,7L))
        assertNull(RouteFallbackPolicy.failedPeer(true,false,0L,true,7L))
        assertNull(RouteFallbackPolicy.failedPeer(true,true,1L,true,7L))
    }
    @Test fun missingOrInvalidIdentityFailsClosed() {
        assertNull(RouteFallbackPolicy.failedPeer(true,true,0L,true,null))
        assertNull(RouteFallbackPolicy.failedPeer(true,true,0L,true,0L))
    }
    @Test fun defaultOffersOneSimChoiceOnly() {
        assertEquals(listOf(ContactRoutePolicy.Choice(ContactRoutePolicy.Transport.SIM,"+123")),choices())
    }
    @Test fun strictP2pModeSuppressesFallback() {
        assertTrue(choices(mode=ContactRoutePolicy.Mode.P2P_ONLY).isEmpty())
    }
    @Test fun disabledPreferenceSuppressesFallback() { assertTrue(choices(enabled=false).isEmpty()) }
    @Test fun staleAttemptSuppressesFallback() { assertTrue(choices(same=false).isEmpty()) }
    @Test fun occupiedSessionSuppressesFallback() { assertTrue(choices(free=false).isEmpty()) }
    @Test fun backgroundSuppressesFallback() { assertTrue(choices(foreground=false).isEmpty()) }
    @Test fun privateRoomSuppressesFallback() { assertTrue(choices(room=true).isEmpty()) }
    @Test fun removedOrRecreatedContactLinkCannotFallback() {
        assertTrue(choices(rows=listOf(row("+123",null),row("+456",id.copy(createdAt=8L)))).isEmpty())
    }
    @Test fun invalidAndAmbiguousNumbersCannotFallback() {
        assertTrue(choices(rows=listOf(row("*100#"),row("+123"),row("+123",null))).isEmpty())
    }
    @Test fun multipleNumbersRequireSeparateExplicitChoices() {
        assertEquals(listOf("+123","+456"),choices(rows=listOf(row("+123"),row("+456"))).map{it.number})
    }
}
