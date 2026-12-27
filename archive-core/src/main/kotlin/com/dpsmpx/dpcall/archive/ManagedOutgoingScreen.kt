// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

/** Per InCallService binding. Only bring up the UI once during outbound setup.
 * The user can then minimize it without every Telecom callback reopening it. */
class ManagedOutgoingScreen {
    private val seen = mutableSetOf<UUID>()

    fun next(calls: List<ManagedCallSnapshot>): UUID? {
        seen.retainAll(calls.map { it.id }.toSet())
        val starting = calls.filter { call ->
            !call.hasParent && call.direction != ManagedCallDirection.INCOMING &&
                when (call.phase) {
                    ManagedCallPhase.SELECT_ACCOUNT, ManagedCallPhase.DIALING -> true
                    ManagedCallPhase.CONNECTING, ManagedCallPhase.NEW ->
                        call.direction == ManagedCallDirection.OUTGOING
                    else -> false
                }
        }.filter { seen.add(it.id) }
        // Never displace an incoming alert or guess between concurrent new calls.
        if (calls.any { it.phase == ManagedCallPhase.RINGING }) return null
        return starting.singleOrNull()?.takeIf { it.pendingCommand == null }?.id
    }

    fun clear() = seen.clear()
}
