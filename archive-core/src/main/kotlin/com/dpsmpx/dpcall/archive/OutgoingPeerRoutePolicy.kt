// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Invalidate a user-confirmed action even if foreground/session later looks identical. */
class RouteActionEpoch {
    private var generation = 0L
    fun capture(): Long = generation
    fun invalidate() { generation++ }
    fun valid(expected: Long): Boolean = expected == generation
}

object OutgoingPeerRoutePolicy {
    /** Unknown-peer actions may not bypass routing if the peer is now in the directory.
     * Known-peer actions require the same unique live identity and permitted P2P mode. */
    fun allowed(code: String, expected: PhonePeerLink?, live: List<PhonePeerLink>,
                mode: ContactRoutePolicy.Mode?, sessionFree: Boolean,
                foreground: Boolean, epochValid: Boolean, carrierEligible: Boolean): Boolean {
        if (!sessionFree || !foreground || !epochValid || !carrierEligible || code.isBlank()) return false
        val matching = live.filter { it.code.equals(code,ignoreCase=true) }
        return if (expected == null) matching.isEmpty()
        else expected.valid() && expected.code.equals(code,ignoreCase=true) &&
            matching.size == 1 && matching.single() == expected &&
            mode != null && mode != ContactRoutePolicy.Mode.SIM_ONLY
    }
}
