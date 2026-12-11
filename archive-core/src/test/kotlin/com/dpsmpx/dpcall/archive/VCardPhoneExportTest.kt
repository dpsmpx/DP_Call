// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import org.junit.Assert.*
import org.junit.Test

class VCardPhoneExportTest {
    private fun row(name:String,number:String,group:String?=null)=
        PhoneContactCandidate(name,number,PhoneContactSource.MANUAL,groupId=group)
    @Test fun roundTripCyrillicAndSpecialCharacters(){
        val rows=listOf(row("Иван, Петров; \\","123"))
        val result=VCardPhoneImport.read(VCardPhoneExport.encode(rows).inputStream())
        assertEquals(rows[0].name,result.rows.single().name)
        assertEquals("123",result.rows.single().number)
    }
    @Test fun utf8FoldingPreservesLongName(){
        val name="Я".repeat(200)
        val data=VCardPhoneExport.encode(listOf(row(name,"123")))
        assertTrue(data.toString(Charsets.UTF_8).split("\r\n").all{it.toByteArray().size<=75})
        assertEquals(name,VCardPhoneImport.read(data.inputStream()).rows.single().name)
    }
    @Test fun explicitGroupRoundTripsAsOneCard(){
        val first=listOf(row("A","123"))
        val rows=PhoneContactImport.addNumber(first,"123","456")
        val restored=VCardPhoneImport.read(VCardPhoneExport.encode(rows).inputStream()).rows
        assertEquals(1,PhoneContactImport.groups(restored).size)
        assertEquals(listOf("123","456"),restored.map{it.number})
    }
    @Test fun sameNameIsNotIdentity(){
        assertEquals(2,PhoneContactImport.groups(listOf(row("A","123"),row("A","456"))).size)
        val result=VCardPhoneImport.read(VCardPhoneExport.encode(listOf(row("A","123"),row("A","456"))).inputStream())
        assertEquals(2,PhoneContactImport.groups(result.rows).size)
    }
    @Test fun perNumberRenamesArePreserved(){
        val rows=PhoneContactImport.addNumber(listOf(row("A","123")),"123","456")
        val edited=PhoneContactImport.edit(rows,"456","B","456")
        val result=VCardPhoneImport.read(VCardPhoneExport.encode(edited).inputStream())
        assertEquals(listOf("A","B"),result.rows.map{it.name})
    }
    @Test fun noDuplicateOrServiceCodeExport(){
        assertThrows(java.io.IOException::class.java){VCardPhoneExport.encode(listOf(row("A","123"),row("B","123")))}
        assertThrows(java.io.IOException::class.java){VCardPhoneExport.encode(listOf(row("A","*100#")))}
    }
    @Test fun cancelExport(){
        assertThrows(java.util.concurrent.CancellationException::class.java){
            VCardPhoneExport.encode(listOf(row("A","123"))){throw java.util.concurrent.CancellationException()}
        }
    }
    @Test fun groupIdValidatedAndManualAddCannotOverwrite(){
        assertNull(PhoneContactImport.normalize(row("A","123","not-a-uuid"))?.groupId)
        val rows=listOf(row("A","123"),row("B","456"))
        assertThrows(IllegalArgumentException::class.java){PhoneContactImport.addNumber(rows,"123","456")}
        assertThrows(IllegalArgumentException::class.java){PhoneContactImport.addNumber(rows,"789","111")}
    }
}
