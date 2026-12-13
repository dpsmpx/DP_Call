// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Primary action of an explicitly associated directory card. No calls, network or retries here. */
object ContactRoutePolicy {
    enum class Mode { P2P_ONLY, SIM_ONLY, PREFER_P2P, PREFER_SIM, AUTOMATIC }
    enum class Transport { P2P, SIM }
    data class Choice(val transport: Transport, val number: String? = null)
    val defaultMode = Mode.PREFER_P2P
    fun parseMode(value: String?): Mode? = Mode.values().firstOrNull { it.name == value }

    /** Readiness is an eligibility hint, never a promise that a call will connect.
     * SIM choices are exact, unique and linked to this live identity; no inferred numbers.
     * Order expresses preference only; the foreground user must select one choice. */
    fun choices(identity: PhonePeerLink, mode: Mode, rows: List<PhoneContactCandidate>,
                sessionFree: Boolean, p2pEligible: Boolean, signalOnline: Boolean): List<Choice> {
        if (!sessionFree || !identity.valid()) return emptyList()
        val p2p = if (p2pEligible && mode != Mode.SIM_ONLY) listOf(Choice(Transport.P2P)) else emptyList()
        val sim = if (mode == Mode.P2P_ONLY) emptyList() else {
            val counts = rows.groupingBy { it.number }.eachCount()
            rows.filter { row ->
                row.peerLink == identity && counts[row.number] == 1 &&
                    DialInput.parse(row.number)?.let { it.kind == DialInput.Kind.NUMBER && it.value == row.number } == true
            }.map { Choice(Transport.SIM, it.number) }
        }
        val simFirst = mode == Mode.PREFER_SIM || mode == Mode.SIM_ONLY ||
            (mode == Mode.AUTOMATIC && !signalOnline)
        return if (simFirst) sim + p2p else p2p + sim
    }
}
