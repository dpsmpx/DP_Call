// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import org.junit.Assert.*
import org.junit.Test

class ManagedAccountChoicesTest{
    @Test fun stableOfferKeepsOpaqueTokens(){
        val choices=ManagedAccountChoices<String>()
        val first=choices.update(listOf("a","b")){it.uppercase()}
        assertEquals(first,choices.update(listOf("a","b")){it.uppercase()})
        assertEquals("b",choices.resolve(first[1].token,listOf("a","b")))
    }
    @Test fun changedOfferRejectsOldToken(){
        val choices=ManagedAccountChoices<String>()
        val old=choices.update(listOf("a","b")).first().token
        assertNull(choices.resolve(old,listOf("b")))
        assertNull(choices.resolve(old,listOf("a","b")))
    }
    @Test fun newOfferAndClearInvalidatePreviousTokens(){
        val choices=ManagedAccountChoices<String>()
        val old=choices.update(listOf("a")).single().token
        choices.clear()
        val current=choices.update(listOf("a")).single().token
        assertNotEquals(old,current)
        assertNull(choices.resolve(old,listOf("a")))
        assertEquals("a",choices.resolve(current,listOf("a")))
    }
    @Test fun dedupAndBound(){
        val choices=ManagedAccountChoices<Int>()
        assertEquals(2,choices.update(listOf(1,1,2)).size)
        assertTrue(choices.update((0..32).toList()).isEmpty())
    }
    @Test fun labelsSanitizedAndOptional(){
        val choices=ManagedAccountChoices<String>()
        val label=choices.update(listOf("a")){" \u0000Test\n "}.single().label
        assertEquals("Test",label)
        assertNull(choices.update(listOf("a")){" "}.single().label)
    }
    @Test fun noDataOpensEmptyDialPad(){
        assertEquals("",DialEntryInput.initial(false,null,null,false))
    }
    @Test fun telDataNormalizedWithoutExecution(){
        assertEquals("+79991234567",DialEntryInput.initial(true,"tel","+7 (999) 123-45-67",false))
        assertEquals("*100#",DialEntryInput.initial(true,"tel","*100#",false))
        assertEquals("112",DialEntryInput.initial(true,"tel","112",false))
    }
    @Test fun invalidExternalDataRejected(){
        assertNull(DialEntryInput.initial(true,"https","123",false))
        assertNull(DialEntryInput.initial(true,"tel","123",true))
        assertNull(DialEntryInput.initial(true,"tel","123;ext=4",false))
        assertNull(DialEntryInput.initial(true,"tel",null,false))
    }
    @Test fun hierarchicalTelUriRejectedEvenWithOtherwiseValidPart(){
        assertNull(DialEntryInput.initial(true,"tel","123",false,opaque=false))
        assertEquals("123",DialEntryInput.initial(true,"tel","123",false,opaque=true))
    }
    @Test fun inconsistentEmptyIntentRejected(){
        assertNull(DialEntryInput.initial(false,"tel",null,false))
        assertNull(DialEntryInput.initial(false,null,"123",false))
        assertNull(DialEntryInput.initial(false,null,null,true))
    }
    @Test fun malformedAndOverlongPrefillsNeverTruncatedToValidNumber(){
        for(value in listOf("","123\n","123?4","1".repeat(81),"123%23","//123")){
            assertNull(DialEntryInput.initial(true,"tel",value,false))
        }
    }
}
