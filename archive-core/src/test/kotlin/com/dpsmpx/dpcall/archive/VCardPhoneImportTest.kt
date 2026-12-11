// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class VCardPhoneImportTest {
    private fun scan(s:String)=VCardPhoneImport.read(s.byteInputStream())
    private fun card(body:String,version:String="3.0")="BEGIN:VCARD\r\nVERSION:$version\r\n$body\r\nEND:VCARD\r\n"
    @Test fun multipleNumbersUtf8AndGroups(){
        val r=scan(card("FN:Иван Петров\r\nitem1.TEL;TYPE=CELL:+7 (999) 123-45-67\r\nTEL:123"))
        assertEquals(listOf("+79991234567","123"),r.rows.map{it.number})
        assertTrue(r.rows.all{it.name=="Иван Петров"&&it.source==PhoneContactSource.VCF})
    }
    @Test fun foldedLinesAndEscapedNames(){
        val r=scan(card("FN:Alice\\, Bob\r\n Jr\r\nTEL;VALUE=uri:tel:+123","4.0"))
        assertEquals("Alice, BobJr",r.rows.single().name)
        assertEquals("+123",r.rows.single().number)
    }
    @Test fun plainV21AndFallbackName(){
        val r=scan(card("N:Doe;Jane;;;\r\nTEL:123","2.1"))
        assertEquals("Doe Jane",r.rows.single().name)
    }
    @Test fun dedupAndSkipUnsafeNumbers(){
        val r=scan(card("FN:A\r\nTEL:123\r\nTEL:1-23\r\nTEL:*100#\r\nTEL;VALUE=uri:tel:123;ext=4"))
        assertEquals(1,r.rows.size);assertEquals(2,r.skippedNumbers)
    }
    @Test fun unknownFieldsNotExecuted(){
        val r=scan(card("FN:A\r\nPHOTO:https://example.invalid/a\r\nURL:https://example.invalid/b\r\nTEL:123"))
        assertEquals(1,r.rows.size)
    }
    @Test fun unsupportedEncodingAndTruncationFail(){
        assertThrows(IOException::class.java){scan(card("FN;ENCODING=QUOTED-PRINTABLE:=41\r\nTEL:123","2.1"))}
        assertThrows(IOException::class.java){scan("BEGIN:VCARD\nVERSION:3.0\nTEL:123")}
        assertThrows(IOException::class.java){scan(card("TEL:123","9.0"))}
    }
    @Test fun lineLengthAndCancellationBounded(){
        assertThrows(IOException::class.java){scan(card("PHOTO:"+"x".repeat(65536)))}
        assertThrows(java.util.concurrent.CancellationException::class.java){
            VCardPhoneImport.read(card("TEL:123").byteInputStream()){throw java.util.concurrent.CancellationException()}
        }
    }
    @Test fun manualCreateEditAndDelete(){
        val original=PhoneContactImport.edit(emptyList(),null,"A","1-23")
        assertEquals(PhoneContactSource.MANUAL,original.single().source)
        val edited=PhoneContactImport.edit(original,"123","B","456")
        assertEquals("456",edited.single().number)
        assertEquals("B",edited.single().name)
        assertTrue(PhoneContactImport.remove(edited,"456").isEmpty())
    }
    @Test fun editPreservesSourceAndRejectsDuplicate(){
        val rows=listOf(PhoneContactCandidate("A","123",PhoneContactSource.SIM,1),
            PhoneContactCandidate("B","456",PhoneContactSource.GOOGLE))
        assertThrows(IllegalArgumentException::class.java){PhoneContactImport.edit(rows,"123","C","456")}
        val edited=PhoneContactImport.edit(rows,"123","C","789")
        assertEquals(PhoneContactSource.SIM,edited.first().source)
        assertEquals(1,edited.first().simSlot)
        assertEquals(rows[1],edited[1])
    }
    @Test fun staleEditsAndInvalidNumbersRejected(){
        assertThrows(IllegalArgumentException::class.java){PhoneContactImport.edit(emptyList(),"123","A","456")}
        assertThrows(IllegalArgumentException::class.java){PhoneContactImport.edit(emptyList(),null,"A","*100#")}
        assertThrows(IllegalArgumentException::class.java){PhoneContactImport.remove(emptyList(),"123")}
    }
}
