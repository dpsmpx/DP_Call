// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.ContactRoutePolicy.Mode
import com.dpsmpx.dpcall.archive.ContactRoutePolicy.Transport
import org.junit.Assert.*
import org.junit.Test

class ContactRoutePolicyTest {
    private val peer = PhonePeerLink("A".repeat(52), 10)
    private val other = PhonePeerLink("B".repeat(52), 11)
    private fun row(n: String, link: PhonePeerLink? = peer) =
        PhoneContactCandidate("test", n, PhoneContactSource.MANUAL, peerLink = link)
    private fun choices(mode: Mode, rows: List<PhoneContactCandidate> = listOf(row("+123")),
                        free: Boolean = true, p2p: Boolean = true, online: Boolean = true,
                        id: PhonePeerLink = peer) = ContactRoutePolicy.choices(id, mode, rows, free, p2p, online)
    @Test fun p2pOnlyNeverOffersSim() {
        assertEquals(listOf(Transport.P2P), choices(Mode.P2P_ONLY).map { it.transport })
        assertTrue(choices(Mode.P2P_ONLY, p2p = false).isEmpty())
    }
    @Test fun simOnlyNeverOffersP2p() {
        assertEquals(listOf(Transport.SIM), choices(Mode.SIM_ONLY).map { it.transport })
        assertTrue(choices(Mode.SIM_ONLY, rows = emptyList()).isEmpty())
    }
    @Test fun preferencesOrderChoices() {
        assertEquals(listOf(Transport.P2P, Transport.SIM), choices(Mode.PREFER_P2P).map { it.transport })
        assertEquals(listOf(Transport.SIM, Transport.P2P), choices(Mode.PREFER_SIM).map { it.transport })
    }
    @Test fun automaticOrdersByObservedSignalOnly() {
        assertEquals(Transport.P2P, choices(Mode.AUTOMATIC).first().transport)
        assertEquals(Transport.SIM, choices(Mode.AUTOMATIC, online = false).first().transport)
        assertEquals(2, choices(Mode.AUTOMATIC, online = false).size)
    }
    @Test fun occupiedSessionOffersNothing() {
        for (mode in Mode.values()) assertTrue(choices(mode, free = false).isEmpty())
    }
    @Test fun invalidIdentityOffersNothing() {
        assertTrue(choices(Mode.PREFER_SIM, id = PhonePeerLink("invalid", 1)).isEmpty())
    }
    @Test fun staleOrUnapprovedLinksNeverOfferSim() {
        val rows = listOf(row("+123", null), row("+124", other), row("+125", peer.copy(createdAt = 9)))
        assertTrue(choices(Mode.SIM_ONLY, rows).isEmpty())
    }
    @Test fun serviceCodeAndNoncanonicalNumberRejected() {
        assertTrue(choices(Mode.SIM_ONLY, listOf(row("*100#"), row("+1 23"), row("tel:123"))).isEmpty())
    }
    @Test fun duplicateNumbersAreAmbiguousEvenAcrossIdentities() {
        assertTrue(choices(Mode.SIM_ONLY, listOf(row("+123"), row("+123", other))).isEmpty())
    }
    @Test fun multipleApprovedNumbersRemainExplicitChoices() {
        assertEquals(listOf("+123", "+456"), choices(Mode.SIM_ONLY, listOf(row("+123"), row("+456"))).map { it.number })
    }
    @Test fun unavailableP2pDoesNotRemoveExplicitSimAlternative() {
        assertEquals(listOf(Transport.SIM), choices(Mode.PREFER_P2P, p2p = false).map { it.transport })
    }
    @Test fun modeStorageParsingDoesNotInventValues() {
        for (mode in Mode.values()) assertEquals(mode, ContactRoutePolicy.parseMode(mode.name))
        assertNull(ContactRoutePolicy.parseMode("unknown"))
        assertNull(ContactRoutePolicy.parseMode(null))
        assertEquals(Mode.PREFER_P2P, ContactRoutePolicy.defaultMode)
    }
}
