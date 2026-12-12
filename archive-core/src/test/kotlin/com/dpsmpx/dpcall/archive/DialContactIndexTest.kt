// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class DialContactIndexTest{
    private fun row(name:String,number:String)=PhoneContactCandidate(name,number,PhoneContactSource.MANUAL)
    @Test fun englishWordPrefix(){
        val index=DialContactIndex(listOf(row("Alice Smith","9001")))
        assertEquals("9001",index.search("254").single().number)
        assertEquals("9001",index.search("764").single().number)
    }
    @Test fun russianAndYo(){
        val index=DialContactIndex(listOf(row("Алёна Ёлкина","1001")))
        assertEquals("1001",index.search("243").single().number)
        assertEquals("1001",index.search("34").single().number)
    }
    @Test fun joinedNamePrefix(){
        val index=DialContactIndex(listOf(row("Al Bo","9001")))
        assertEquals("9001",index.search("2526").single().number)
    }
    @Test fun exactNumberRanksBeforePrefixAndName(){
        val index=DialContactIndex(listOf(row("Alice","9001"),row("Z","254"),row("B","2540")))
        assertEquals(listOf("254","2540","9001"),index.search("254").map{it.number})
    }
    @Test fun formattedAndInternationalNumberOnly(){
        val index=DialContactIndex(listOf(row("Alice","9001"),row("Z","+2540"),row("B","2541")))
        assertEquals(listOf("+2540"),index.search("+25").map{it.number})
        assertEquals(setOf("+2540","2541"),index.search("2 5").map{it.number}.toSet())
    }
    @Test fun serviceInvalidAndShortQueriesIgnored(){
        val index=DialContactIndex(listOf(row("Alice","254")))
        for(q in listOf("","2","*100#","254;4","1".repeat(81),"abc","+"))assertTrue(index.search(q).isEmpty())
    }
    @Test fun boundedAndDeterministic(){
        val rows=(9 downTo 0).map{row("Same","900${it}")}
        val index=DialContactIndex(rows)
        assertEquals((0..5).map{"900${it}"},index.search("90").map{it.number})
        assertEquals(2,index.search("90",2).size)
    }
    @Test fun duplicateAndInvalidContactsNotSuggested(){
        val index=DialContactIndex(listOf(row("First","90-01"),row("Second","9001"),row("Invalid","*900#")))
        assertEquals(listOf("First"),index.search("90").map{it.name})
    }
    @Test fun noCountryPrefixGuess(){
        val index=DialContactIndex(listOf(row("Name","89001"),row("Name","+79001")))
        assertEquals(listOf("+79001"),index.search("+79").map{it.number})
    }
    @Test fun supportsBothKeyAlphabets(){
        assertEquals("ABC",DialContactIndex.keyLetters('2',false))
        assertEquals("ДЕЁЖЗ",DialContactIndex.keyLetters('3',true))
        assertEquals("",DialContactIndex.keyLetters('0',true))
    }
}
