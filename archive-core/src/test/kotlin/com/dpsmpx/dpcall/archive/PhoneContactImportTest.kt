// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import org.junit.Assert.*
import org.junit.Test

class PhoneContactImportTest {
    private fun row(name:String,number:String,source:PhoneContactSource=PhoneContactSource.DEVICE)=PhoneContactCandidate(name,number,source)
    @Test fun normalizationAndEmptyName(){
        assertEquals("+79991234567",PhoneContactImport.normalize(row("A","+7 (999) 123-45-67"))?.number)
        assertEquals("123",PhoneContactImport.normalize(row(" ","123"))?.name)
    }
    @Test fun serviceCodesAndExtensionsNotImported(){
        for(number in listOf("*100#","123;456","123,456","tel:123","abc"))assertNull(PhoneContactImport.normalize(row("A",number)))
    }
    @Test fun existingNameAndSourceWin(){
        val a=row("My name","123")
        assertEquals(listOf(a),PhoneContactImport.merge(listOf(a),listOf(row("Google","1-23",PhoneContactSource.GOOGLE))))
    }
    @Test fun sameNameDifferentNumbersPreserved(){
        assertEquals(2,PhoneContactImport.merge(emptyList(),listOf(row("A","123"),row("A","456"))).size)
    }
    @Test fun countryPrefixNeverGuessed(){
        assertEquals(2,PhoneContactImport.merge(emptyList(),listOf(row("A","+7123"),row("A","8123"))).size)
    }
    @Test fun sourceClassification(){
        assertEquals(PhoneContactSource.DEVICE,PhoneContactImport.source(null))
        assertEquals(PhoneContactSource.GOOGLE,PhoneContactImport.source("com.google"))
        assertEquals(PhoneContactSource.OTHER_ACCOUNT,PhoneContactImport.source("com.example.sync"))
    }
    @Test fun simSlotPreservedOnlyForSim(){
        assertEquals(1,PhoneContactImport.normalize(row("A","123",PhoneContactSource.SIM).copy(simSlot=1))?.simSlot)
        assertNull(PhoneContactImport.normalize(row("A","123").copy(simSlot=1))?.simSlot)
    }
    @Test fun oversizedImportRejected(){
        assertThrows(IllegalArgumentException::class.java){
            PhoneContactImport.merge(emptyList(),List(PhoneContactImport.MAX_CONTACTS+1){row("A","123")})
        }
    }
}
