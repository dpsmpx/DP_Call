// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Only a terminal, pre-connection technical failure may suggest a different transport.
 * This policy never initiates a call and has no persistent retry state. */
object RouteFallbackPolicy {
    fun failedPeer(outgoing: Boolean, wasActive: Boolean, connectedAt: Long,
                   technicalFailure: Boolean, createdAt: Long?): Long? =
        createdAt?.takeIf { it > 0 && outgoing && wasActive && connectedAt == 0L && technicalFailure }

    fun simChoices(identity: PhonePeerLink, mode: ContactRoutePolicy.Mode,
                   rows: List<PhoneContactCandidate>, enabled: Boolean,
                   sameTerminalAttempt: Boolean, sessionFree: Boolean,
                   foreground: Boolean, roomActive: Boolean): List<ContactRoutePolicy.Choice> {
        if (!enabled || !sameTerminalAttempt || !sessionFree || !foreground || roomActive ||
            mode == ContactRoutePolicy.Mode.P2P_ONLY) return emptyList()
        return ContactRoutePolicy.choices(identity, ContactRoutePolicy.Mode.SIM_ONLY,
            rows, sessionFree = true, p2pEligible = false, signalOnline = false)
    }
}
