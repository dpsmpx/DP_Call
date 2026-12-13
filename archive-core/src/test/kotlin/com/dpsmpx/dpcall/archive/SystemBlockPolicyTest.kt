// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import com.dpsmpx.dpcall.archive.SystemBlockPolicy.Action
import com.dpsmpx.dpcall.archive.SystemBlockPolicy.Status

class SystemBlockPolicyTest {
    private val n = "+15550102030"
    private fun action(raw:String=n, confirmed:String?=n, role:Boolean=true, user:Boolean=true,
                       foreground:Boolean=true, emergency:Boolean?=false, status:Status=Status.NOT_BLOCKED) =
        SystemBlockPolicy.action(raw,confirmed,role,user,foreground,emergency,status)
    @Test fun explicitOrdinaryNumberCanBeAdded() { assertEquals(Action.ADD,action()) }
    @Test fun existingBlockNeverReinserted() { assertEquals(Action.ALREADY_BLOCKED,action(status=Status.BLOCKED)) }
    @Test fun unknownProviderStatusNeverWrites() { assertEquals(Action.UNAVAILABLE,action(status=Status.UNKNOWN)) }
    @Test fun roleLossNeverWrites() { assertEquals(Action.UNAVAILABLE,action(role=false)) }
    @Test fun unsupportedUserNeverWrites() { assertEquals(Action.UNAVAILABLE,action(user=false)) }
    @Test fun backgroundNeverWrites() { assertEquals(Action.UNAVAILABLE,action(foreground=false)) }
    @Test fun emergencyNeverWrites() { assertEquals(Action.UNAVAILABLE,action(emergency=true)) }
    @Test fun unknownEmergencyNeverWrites() { assertEquals(Action.UNAVAILABLE,action(emergency=null)) }
    @Test fun missingConfirmationNeverWrites() { assertEquals(Action.UNAVAILABLE,action(confirmed=null)) }
    @Test fun changedNumberNeverWrites() { assertEquals(Action.UNAVAILABLE,action(raw="+15550102031")) }
    @Test fun noCountryPrefixInference() { assertEquals(Action.UNAVAILABLE,action(raw=n.removePrefix("+"))) }
    @Test fun onlyFormattingNormalized() { assertEquals(Action.ADD,action(raw="+1 (555) 010-2030")) }
    @Test fun shortServiceAndInvalidNumbersRejected() {
        for (raw in listOf("112","*100#","tel:$n","$n;1","","1".repeat(81)))
            assertEquals(Action.UNAVAILABLE,action(raw=raw,confirmed=raw))
    }
}
