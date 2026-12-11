// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class SystemHistoryDirectoryTest{
    private val call=SystemCallEntry(1,1000,30,SystemCallKind.INCOMING,"+79991234567")
    private val contact=PhoneContactCandidate("Алёна Иванова","+7 (999) 123-45-67",PhoneContactSource.DEVICE)
    @Test fun exactNormalizedNumberOnly(){
        val d=SystemHistoryDirectory(listOf(contact))
        assertEquals("Алёна Иванова",d.name(call))
        assertNull(d.name(call.copy(number="89991234567")))
        assertNull(d.name(call.copy(number="9991234567")))
    }
    @Test fun privateCallerNeverGetsName(){
        val d=SystemHistoryDirectory(listOf(contact))
        val hidden=call.copy(number=null)
        assertNull(d.name(hidden))
        assertTrue(d.filter(listOf(hidden),"Алёна").isEmpty())
    }
    @Test fun ambiguousAndInvalidContactIgnored(){
        assertNull(SystemHistoryDirectory(listOf(contact,contact.copy(name="Other"))).name(call))
        assertNull(SystemHistoryDirectory(listOf(contact.copy(number="*100#"))).name(call))
    }
    @Test fun cyrillicNameAndNumberSearch(){
        val d=SystemHistoryDirectory(listOf(contact))
        assertEquals(listOf(call),d.filter(listOf(call),"ИВАНОВА алена"))
        assertEquals(listOf(call),d.filter(listOf(call),"+7 (999)"))
        assertTrue(d.filter(listOf(call),"неизвестный").isEmpty())
    }
    @Test fun filtersComposeWithoutReusedIdCollision(){
        val d=SystemHistoryDirectory(listOf(contact))
        val other=call.copy(startedAtMs=2000)
        val counts=SystemHistoryDirectory.linkCounts(listOf(
            CallRecordingAssociation(SystemCallHistory.key(call),UUID(0,1),3000),
            CallRecordingAssociation(SystemCallHistory.key(call),UUID(0,2),3000)))
        assertEquals(2,counts[SystemCallHistory.key(call)])
        assertEquals(listOf(call),d.filter(listOf(call,other),"алена",SystemCallKind.INCOMING,linkedOnly=true,links=counts))
        assertTrue(d.filter(listOf(call),"алена",privateOnly=true,linkedOnly=true,links=counts).isEmpty())
        assertTrue(d.filter(listOf(call),"алена",SystemCallKind.MISSED,linkedOnly=true,links=counts).isEmpty())
    }
    @Test fun unavailablePhonebookStillSupportsNumberSearch(){
        val d=SystemHistoryDirectory()
        assertEquals(listOf(call),d.filter(listOf(call),"999"))
        assertNull(d.name(call))
    }
}
