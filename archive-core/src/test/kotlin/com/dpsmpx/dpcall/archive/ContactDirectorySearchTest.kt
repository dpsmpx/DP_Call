// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class ContactDirectorySearchTest {
    private fun row(name:String,number:String)=PhoneContactCandidate(name,number,PhoneContactSource.MANUAL)
    @Test fun emptyAndWhitespaceMatch(){
        assertTrue(ContactDirectorySearch.matchesPeer("A","abc","  "))
        assertTrue(ContactDirectorySearch.matchesPhone(row("A","123"),""))
    }
    @Test fun peerCodeAndNameCaseInsensitive(){
        assertTrue(ContactDirectorySearch.matchesPeer("Пётр Иванов","AbCd12","петр ABCD"))
        assertFalse(ContactDirectorySearch.matchesPeer("Пётр","AbCd12","ABC unknown"))
    }
    @Test fun formattedNumberMatchesWithoutChangingDialValue(){
        val r=row("A","+79991234567")
        assertTrue(ContactDirectorySearch.matchesPhone(r,"+7 (999) 123"))
        assertTrue(ContactDirectorySearch.matchesPhone(r,"123-45"))
        assertEquals("+79991234567",r.number)
    }
    @Test fun phoneNameAndNumberTokens(){
        assertTrue(ContactDirectorySearch.matchesPhone(row("Ёлкин Иван","123"),"елкин 123"))
        assertFalse(ContactDirectorySearch.matchesPhone(row("Ёлкин Иван","123"),"елкин 456"))
    }
    @Test fun serviceCodeNotTreatedAsNumberSearch(){
        assertFalse(ContactDirectorySearch.matchesPhone(row("A","123"),"*123#"))
    }
    @Test fun groupSearchKeepsAllNumbers(){
        val rows=PhoneContactImport.addNumber(listOf(row("A","123")),"123","456")
        val result=ContactDirectorySearch.phoneGroups(rows,"456")
        assertEquals(1,result.size)
        assertEquals(setOf("123","456"),result.single().rows.map{it.number}.toSet())
    }
    @Test fun sameNameDoesNotJoinIndependentContacts(){
        assertEquals(2,ContactDirectorySearch.phoneGroups(listOf(row("A","123"),row("A","456")),"a").size)
    }
    @Test fun groupSortStable(){
        val result=ContactDirectorySearch.phoneGroups(listOf(row("Z","123"),row("A","456")),"")
        assertEquals(listOf("A","Z"),result.map{it.rows.first().name})
    }
}
