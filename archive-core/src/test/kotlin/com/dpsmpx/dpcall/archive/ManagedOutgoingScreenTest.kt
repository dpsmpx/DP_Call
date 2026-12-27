// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class ManagedOutgoingScreenTest {
    private val screen = ManagedOutgoingScreen()
    private val call = ManagedCallSnapshot(UUID.randomUUID(), ManagedCallPhase.NEW,
        direction = ManagedCallDirection.OUTGOING)

    @Test fun setupOpensOnlyOnceEvenAfterChoosingSim() {
        assertEquals(call.id, screen.next(listOf(call)))
        for (phase in listOf(ManagedCallPhase.SELECT_ACCOUNT, ManagedCallPhase.CONNECTING,
                ManagedCallPhase.DIALING, ManagedCallPhase.ACTIVE)) {
            assertNull(screen.next(listOf(call.copy(phase = phase))))
        }
    }

    @Test fun legacyDirectionWaitsForOutboundPhase() {
        val legacy = call.copy(direction = ManagedCallDirection.UNKNOWN)
        assertNull(screen.next(listOf(legacy)))
        assertNull(screen.next(listOf(legacy.copy(phase = ManagedCallPhase.CONNECTING))))
        assertEquals(call.id, screen.next(listOf(legacy.copy(phase = ManagedCallPhase.SELECT_ACCOUNT))))
        screen.clear()
        assertEquals(call.id, screen.next(listOf(legacy.copy(phase = ManagedCallPhase.DIALING))))
    }

    @Test fun noLaunchOnIncomingOrExistingCall() {
        for (phase in ManagedCallPhase.entries) {
            assertNull(screen.next(listOf(call.copy(phase = phase, direction = ManagedCallDirection.INCOMING))))
        }
        assertNull(screen.next(listOf(call.copy(phase = ManagedCallPhase.ACTIVE))))
        assertNull(screen.next(listOf(call.copy(hasParent = true))))
        assertNull(screen.next(listOf(call.copy(phase = ManagedCallPhase.UNKNOWN))))
        assertNull(screen.next(listOf(call.copy(pendingCommand = ManagedCallAction.HANG_UP))))
    }

    @Test fun ringingTakesPriorityWithoutDeferredLaunch() {
        val incoming = ManagedCallSnapshot(UUID.randomUUID(), ManagedCallPhase.RINGING)
        assertNull(screen.next(listOf(incoming, call)))
        assertNull(screen.next(listOf(call)))
    }

    @Test fun secondCallGetsItsOwnScreen() {
        assertEquals(call.id, screen.next(listOf(call)))
        val second = call.copy(id = UUID.randomUUID(), phase = ManagedCallPhase.SELECT_ACCOUNT)
        assertEquals(second.id, screen.next(listOf(call.copy(phase = ManagedCallPhase.HOLDING), second)))
        assertNull(screen.next(listOf(second)))
    }
}
